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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TripOwnershipServiceTest {

    private static final UUID TRIP = UUID.randomUUID();
    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID HEIR = UUID.randomUUID();

    @Mock private TripRepository trips;
    @Mock private TripMemberRepository members;
    @Mock private TripChatService chat;
    @Mock private TrackService tracks;
    @Mock private PublicTripRankingCache ranking;
    @Mock private NotificationHelper notifications;
    @Mock private TripRealtimePublisher realtime;

    @InjectMocks private TripOwnershipService service;

    @Test
    void theHeirBecomesOwnerAndThePreviousOwnerLeaves() {
        TripMember heir = TripMember.builder().id(UUID.randomUUID()).tripId(TRIP).userId(HEIR)
                .role(MemberRole.VIEWER).status(MemberStatus.ACCEPTED).build();
        TripMember previous = TripMember.builder().id(UUID.randomUUID()).tripId(TRIP).userId(OWNER)
                .role(MemberRole.OWNER).status(MemberStatus.ACCEPTED).build();
        when(trips.findById(TRIP)).thenReturn(Optional.of(Trip.builder().id(TRIP).name("Hue").ownerId(OWNER).build()));
        when(members.findNextOwner(TRIP, OWNER)).thenReturn(Optional.of(heir));
        when(members.findByTripIdAndUserId(TRIP, OWNER)).thenReturn(Optional.of(previous));
        when(notifications.actorName(HEIR)).thenReturn("Lan");

        assertThat(service.handOver(TRIP)).isTrue();

        verify(trips).changeOwner(TRIP, HEIR);
        assertThat(heir.getRole()).isEqualTo(MemberRole.OWNER);
        assertThat(previous.getStatus()).isEqualTo(MemberStatus.LEFT);
        assertThat(previous.getRole()).isNotEqualTo(MemberRole.OWNER);
        verify(chat).onMembershipChanged(TRIP);
        verify(notifications).emitGeneric(eq(TRIP), eq(OWNER), eq(NotificationType.MEMBER_ROLE_UPDATED),
                anyMap(), eq(List.of(HEIR)), isNull());
    }

    @Test
    void aTripNobodyCanTakeIsLeftAsItWas() {
        when(trips.findById(TRIP)).thenReturn(Optional.of(Trip.builder().id(TRIP).ownerId(OWNER).build()));
        when(members.findNextOwner(TRIP, OWNER)).thenReturn(Optional.empty());

        assertThat(service.handOver(TRIP)).isFalse();

        verify(trips, never()).changeOwner(any(), any());
        verifyNoInteractions(chat, realtime);
    }
}
