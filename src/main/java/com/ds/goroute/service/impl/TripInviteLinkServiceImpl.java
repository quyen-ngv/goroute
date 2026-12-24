package com.ds.goroute.service.impl;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.response.TripInviteAcceptedResponse;
import com.ds.goroute.dto.response.TripInviteLinkResponse;
import com.ds.goroute.dto.response.TripInvitePreviewResponse;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripInviteLink;
import com.ds.goroute.entity.TripMember;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.TripInviteLinkRepository;
import com.ds.goroute.repository.TripMemberRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.ContentModerationService;
import com.ds.goroute.service.LocationImageService;
import com.ds.goroute.service.StarService;
import com.ds.goroute.service.TripChatService;
import com.ds.goroute.service.TripInviteLinkService;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.notification.NotificationHelper;
import com.ds.goroute.type.MemberRole;
import com.ds.goroute.type.MemberStatus;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.TripRealtimeEventType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
public class TripInviteLinkServiceImpl implements TripInviteLinkService {

    /** The page and app link of an invite, below the public base URL. */
    static final String INVITE_PATH = "/j/";

    private static final int TOKEN_BYTES = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TripInviteLinkRepository links;
    private final TripRepository trips;
    private final TripMemberRepository members;
    private final ActivityRepository activities;
    private final UserRepository users;
    private final ContentModerationService contentModeration;
    private final LocationImageService locationImages;
    private final TripChatService tripChat;
    private final StarService stars;
    private final NotificationHelper notifications;
    private final TripRealtimePublisher realtime;
    private final String publicBaseUrl;

    public TripInviteLinkServiceImpl(TripInviteLinkRepository links,
                                     TripRepository trips,
                                     TripMemberRepository members,
                                     ActivityRepository activities,
                                     UserRepository users,
                                     ContentModerationService contentModeration,
                                     LocationImageService locationImages,
                                     TripChatService tripChat,
                                     StarService stars,
                                     NotificationHelper notifications,
                                     TripRealtimePublisher realtime,
                                     @Value("${goroute.public-base-url:http://localhost:8080}") String publicBaseUrl) {
        this.links = links;
        this.trips = trips;
        this.members = members;
        this.activities = activities;
        this.users = users;
        this.contentModeration = contentModeration;
        this.locationImages = locationImages;
        this.tripChat = tripChat;
        this.stars = stars;
        this.notifications = notifications;
        this.realtime = realtime;
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.replaceAll("/+$", "");
    }

    @Override
    @Transactional
    public TripInviteLinkResponse getOrCreate(UUID tripId, UUID userId) {
        requireOwner(tripId, userId);
        TripInviteLink link = links.findByTripId(tripId).orElseGet(() -> {
            links.insertIfAbsent(TripInviteLink.builder()
                    .tripId(tripId)
                    .token(newToken())
                    .createdBy(userId)
                    .build());
            log.info("Trip invite link created: {}", tripId);
            return links.findByTripId(tripId).orElseThrow();
        });
        return new TripInviteLinkResponse(link.getToken(), publicBaseUrl + INVITE_PATH + link.getToken());
    }

    @Override
    @Transactional
    public void revoke(UUID tripId, UUID userId) {
        requireOwner(tripId, userId);
        links.deleteByTripId(tripId);
        log.info("Trip invite link revoked: {}", tripId);
    }

    @Override
    @Transactional
    public void onMemberRemoved(UUID tripId) {
        links.deleteByTripId(tripId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TripInvitePreviewResponse> preview(String token, UUID viewerId) {
        return invitedTrip(token).map(trip -> {
            User owner = users.findById(trip.getOwnerId()).orElse(null);
            boolean joined = viewerId != null && isIn(trip, viewerId);
            String cover = trip.getCoverImageUrl() == null || trip.getCoverImageUrl().isBlank()
                    ? locationImages.getImageForDestination(trip.getDestination())
                    : trip.getCoverImageUrl();
            return TripInvitePreviewResponse.builder()
                    .tripName(trip.getName())
                    .coverImageUrl(cover)
                    .destination(trip.getDestination())
                    .startDate(trip.getStartDate())
                    .endDate(trip.getEndDate())
                    .stopsCount(activities.countByTripId(trip.getId()))
                    .membersCount(members.countAcceptedByTripIds(List.of(trip.getId())).getOrDefault(trip.getId(), 0))
                    .ownerName(owner == null ? null : nameOf(owner))
                    .ownerAvatarUrl(owner == null ? null : owner.getAvatarUrl())
                    .joined(joined)
                    .tripId(joined ? trip.getId() : null)
                    .build();
        });
    }

    @Override
    @Transactional
    public TripInviteAcceptedResponse accept(String token, UUID userId) {
        Trip trip = invitedTrip(token)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "This invite link is no longer valid"));
        UUID tripId = trip.getId();
        if (isIn(trip, userId)) {
            return new TripInviteAcceptedResponse(tripId);
        }

        TripMember member = members.findByTripIdAndUserId(tripId, userId).orElse(null);
        if (member == null) {
            member = TripMember.builder()
                    .id(UUID.randomUUID())
                    .tripId(tripId)
                    .userId(userId)
                    .role(MemberRole.VIEWER)
                    .status(MemberStatus.ACCEPTED)
                    .invitedBy(trip.getOwnerId())
                    .isGuest(false)
                    .joinedAt(LocalDateTime.now())
                    .build();
            members.insert(member);
        } else {
            // trip_members is unique per (trip, user), so the old row is used again. A pending
            // invitation keeps the role the owner chose; one that was declined or left starts over.
            if (member.getStatus() != MemberStatus.PENDING) {
                member.setRole(MemberRole.VIEWER);
            }
            member.setStatus(MemberStatus.ACCEPTED);
            member.setInvitedBy(trip.getOwnerId());
            member.setJoinedAt(LocalDateTime.now());
            members.updateById(member);
        }
        tripChat.onMembershipChanged(tripId);
        log.info("Joined trip by invite link: {} - {}", tripId, userId);
        // The same reward, under the same key, as an accepted invitation (TripServiceImpl.acceptInvite).
        stars.grant(trip.getOwnerId(), 1, "INVITE_ACCEPTED",
                "invite:" + trip.getOwnerId() + ":" + userId,
                "Your invited traveler joined a trip");
        notifications.emitMemberAccepted(member, trip, userId);
        realtime.publishAfterCommit(TripRealtimeEventType.MEMBER_ACCEPTED, tripId, member.getId(), userId);
        return new TripInviteAcceptedResponse(tripId);
    }

    private Optional<Trip> invitedTrip(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return links.findByToken(token.trim())
                .flatMap(link -> trips.findById(link.getTripId()))
                .filter(trip -> !Boolean.TRUE.equals(trip.getIsDeleted()))
                .filter(trip -> !contentModeration.isTakenDown(ModeratedContentType.TRIP, trip.getId()));
    }

    private boolean isIn(Trip trip, UUID userId) {
        return trip.getOwnerId().equals(userId)
                || members.findByTripIdAndUserId(trip.getId(), userId)
                        .filter(member -> member.getStatus() == MemberStatus.ACCEPTED)
                        .isPresent();
    }

    private void requireOwner(UUID tripId, UUID userId) {
        Trip trip = trips.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));
        if (!trip.getOwnerId().equals(userId)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only owner can invite members");
        }
    }

    private static String nameOf(User user) {
        return user.getFullName() == null || user.getFullName().isBlank() ? user.getUsername() : user.getFullName().trim();
    }

    private static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
