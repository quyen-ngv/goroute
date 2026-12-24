package com.ds.goroute.service.impl;

import com.ds.goroute.dto.response.TripInviteAcceptedResponse;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripInviteLink;
import com.ds.goroute.entity.TripMember;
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
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.notification.NotificationHelper;
import com.ds.goroute.type.MemberRole;
import com.ds.goroute.type.MemberStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TripInviteLinkServiceImplTest {

    private static final UUID TRIP = UUID.randomUUID();
    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID FRIEND = UUID.randomUUID();

    @Mock private TripInviteLinkRepository links;
    @Mock private TripRepository trips;
    @Mock private TripMemberRepository members;
    @Mock private ActivityRepository activities;
    @Mock private UserRepository users;
    @Mock private ContentModerationService moderation;
    @Mock private LocationImageService locationImages;
    @Mock private TripChatService tripChat;
    @Mock private StarService stars;
    @Mock private NotificationHelper notifications;
    @Mock private TripRealtimePublisher realtime;

    private TripInviteLinkServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new TripInviteLinkServiceImpl(links, trips, members, activities, users, moderation, locationImages,
                tripChat, stars, notifications, realtime, "https://host/goroute/");
    }

    @Test
    void theOwnerGetsTheSameLinkEveryTime() {
        givenTrip();
        when(links.findByTripId(TRIP)).thenReturn(Optional.of(link()));

        assertThat(service.getOrCreate(TRIP, OWNER).url()).isEqualTo("https://host/goroute/j/tok");
        verify(links, never()).insertIfAbsent(any());
    }

    @Test
    void onlyTheOwnerMakesOrResetsALink() {
        givenTrip();

        assertThatThrownBy(() -> service.getOrCreate(TRIP, FRIEND)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.revoke(TRIP, FRIEND)).isInstanceOf(BusinessException.class);
        verify(links, never()).deleteByTripId(any());
    }

    @Test
    void aNewcomerJoinsAtOnceAsAViewer() {
        givenLink();
        when(members.findByTripIdAndUserId(TRIP, FRIEND)).thenReturn(Optional.empty());

        TripInviteAcceptedResponse joined = service.accept("tok", FRIEND);

        assertThat(joined.tripId()).isEqualTo(TRIP);
        ArgumentCaptor<TripMember> saved = ArgumentCaptor.forClass(TripMember.class);
        verify(members).insert(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(MemberRole.VIEWER);
        assertThat(saved.getValue().getStatus()).isEqualTo(MemberStatus.ACCEPTED);
        verify(tripChat).onMembershipChanged(TRIP);
    }

    @Test
    void aPendingInvitationKeepsTheRoleTheOwnerChose() {
        givenLink();
        TripMember pending = member(MemberStatus.PENDING);
        when(members.findByTripIdAndUserId(TRIP, FRIEND)).thenReturn(Optional.of(pending));

        service.accept("tok", FRIEND);

        verify(members).updateById(pending);
        assertThat(pending.getRole()).isEqualTo(MemberRole.EDITOR);
        assertThat(pending.getStatus()).isEqualTo(MemberStatus.ACCEPTED);
    }

    @Test
    void someoneAlreadyInTheTripChangesNothing() {
        givenLink();
        when(members.findByTripIdAndUserId(TRIP, FRIEND)).thenReturn(Optional.of(member(MemberStatus.ACCEPTED)));

        assertThat(service.accept("tok", FRIEND).tripId()).isEqualTo(TRIP);
        verify(members, never()).updateById(any());
        verify(members, never()).insert(any());
    }

    @Test
    void aRevokedLinkOpensNothing() {
        when(links.findByToken("tok")).thenReturn(Optional.empty());

        assertThat(service.preview("tok", null)).isEmpty();
        assertThatThrownBy(() -> service.accept("tok", FRIEND)).isInstanceOf(BusinessException.class);
    }

    private void givenTrip() {
        when(trips.findById(TRIP)).thenReturn(Optional.of(
                Trip.builder().id(TRIP).ownerId(OWNER).name("Đà Lạt").build()));
    }

    private void givenLink() {
        givenTrip();
        when(links.findByToken("tok")).thenReturn(Optional.of(link()));
    }

    private static TripInviteLink link() {
        return TripInviteLink.builder().tripId(TRIP).token("tok").createdBy(OWNER).build();
    }

    private static TripMember member(MemberStatus status) {
        return TripMember.builder().id(UUID.randomUUID()).tripId(TRIP).userId(FRIEND)
                .role(MemberRole.EDITOR).status(status).build();
    }
}
