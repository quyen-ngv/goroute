package com.ds.goroute.service.trip;

import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripMember;
import com.ds.goroute.repository.TripMemberRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.service.TrackService;
import com.ds.goroute.service.TripChatService;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.notification.NotificationHelper;
import com.ds.goroute.type.MemberRole;
import com.ds.goroute.type.MemberStatus;
import com.ds.goroute.type.NotificationType;
import com.ds.goroute.type.TripRealtimeEventType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Gives a shared trip to another member when its owner's account is deleted (E02, E01 erasure),
 * so somebody can still do what only an owner may: roles, removing members, deleting the trip.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TripOwnershipService {

    /** Named as the actor: the previous owner's name must not outlive their account. */
    private static final String SYSTEM_ACTOR = "OnDetour";

    private final TripRepository tripRepository;
    private final TripMemberRepository tripMemberRepository;
    private final TripChatService tripChatService;
    private final TrackService trackService;
    private final PublicTripRankingCache rankingCache;
    private final NotificationHelper notificationHelper;
    private final TripRealtimePublisher realtimePublisher;

    /**
     * The new owner is the accepted member with a live account who joined first. The previous
     * owner's member row stays as LEFT, because expenses and splits point at it. A public trip
     * becomes private: it was the previous owner who published it, not the new one.
     *
     * <p>Call it after the previous owner's row is anonymised: the chat announces a departure by
     * name.
     *
     * @return false when nobody can take the trip, which is then left as it was
     */
    @Transactional
    public boolean handOver(UUID tripId) {
        Trip trip = tripRepository.findById(tripId).orElse(null);
        if (trip == null) return false;
        UUID previousOwnerId = trip.getOwnerId();
        TripMember heir = tripMemberRepository.findNextOwner(tripId, previousOwnerId).orElse(null);
        if (heir == null) return false;

        tripRepository.changeOwner(tripId, heir.getUserId());
        heir.setRole(MemberRole.OWNER);
        tripMemberRepository.updateById(heir);
        tripMemberRepository.findByTripIdAndUserId(tripId, previousOwnerId).ifPresent(previous -> {
            previous.setRole(MemberRole.EDITOR);
            previous.setStatus(MemberStatus.LEFT);
            tripMemberRepository.updateById(previous);
        });

        tripChatService.onMembershipChanged(tripId);
        trackService.onMemberLeft(tripId, previousOwnerId);
        rankingCache.invalidateAllAfterCommit();

        notificationHelper.emitGeneric(tripId, previousOwnerId, NotificationType.MEMBER_ROLE_UPDATED,
                Map.of(
                        "actorName", SYSTEM_ACTOR,
                        "memberName", notificationHelper.actorName(heir.getUserId()),
                        "role", MemberRole.OWNER.name(),
                        "tripName", trip.getName(),
                        "deepLink", "/trip/" + tripId + "/members"
                ), List.of(heir.getUserId()), null);
        realtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_ROLE_UPDATED, tripId, heir.getId(), previousOwnerId);
        realtimePublisher.publishAfterCommit(
                TripRealtimeEventType.TRIP_UPDATED, tripId, tripId, previousOwnerId);
        log.info("Trip {} handed over from deleted owner {} to {}", tripId, previousOwnerId, heir.getUserId());
        return true;
    }
}
