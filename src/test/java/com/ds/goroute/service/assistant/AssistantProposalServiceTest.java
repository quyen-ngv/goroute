package com.ds.goroute.service.assistant;

import com.ds.goroute.dto.request.AssistantReplyRequest;
import com.ds.goroute.dto.request.CreateActivityRequest;
import com.ds.goroute.dto.request.CreateExpenseRequest;
import com.ds.goroute.dto.request.CreateTripNoteRequest;
import com.ds.goroute.dto.request.ExpenseSplitRequest;
import com.ds.goroute.dto.request.TodoItemRequest;
import com.ds.goroute.dto.request.UpdateActivityRequest;
import com.ds.goroute.dto.response.ActivityResponse;
import com.ds.goroute.dto.response.AssistantProposalResponse;
import com.ds.goroute.dto.response.TripNoteResponse;
import com.ds.goroute.dto.response.TripResponse;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.AssistantProposal;
import com.ds.goroute.entity.AssistantTurn;
import com.ds.goroute.entity.Place;
import com.ds.goroute.config.filter.AcceptLanguageFilter;
import com.ds.goroute.dto.response.AssistantTripPlanResponse;
import com.ds.goroute.entity.PlaceTranslation;
import com.ds.goroute.type.TranslationLocale;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripMember;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.LocationImageRepository;
import com.ds.goroute.repository.AssistantRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.TripMemberRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.trip.TripDayService;
import com.ds.goroute.service.ActivityService;
import com.ds.goroute.service.ExpenseService;
import com.ds.goroute.service.TextModerationService;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.TripNoteService;
import com.ds.goroute.service.TripService;
import com.ds.goroute.service.moderation.ModerationVerdict;
import com.ds.goroute.type.MemberStatus;
import com.ds.goroute.type.ModerationAction;
import com.ds.goroute.service.MarketplaceConversationAccessService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.WebSocketService;
import com.ds.goroute.type.PlaceGroup;
import com.ds.goroute.type.PlaceVisibilityStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AssistantProposalServiceTest {

    private static final UUID TRIP = UUID.randomUUID();
    private static final UUID OTHER_TRIP = UUID.randomUUID();
    private static final UUID CONVERSATION = UUID.randomUUID();
    private static final UUID ASKER = UUID.randomUUID();
    private static final UUID EDITOR = UUID.randomUUID();
    private static final UUID PLACE = UUID.randomUUID();
    private static final UUID ACTIVITY = UUID.randomUUID();
    private static final UUID FOREIGN_ACTIVITY = UUID.randomUUID();
    private static final UUID EDITOR_MEMBER = UUID.randomUUID();
    private static final UUID GUEST_MEMBER = UUID.randomUUID();

    @Mock private AssistantRepository repository;
    @Mock private TripRepository trips;
    @Mock private ActivityRepository activities;
    @Mock private PlaceRepository places;
    @Mock private ActivityService activityService;
    @Mock private TripDayService tripDays;
    @Mock private TripAccessGuard tripAccessGuard;
    @Mock private MarketplaceConversationAccessService conversationAccess;
    @Mock private WebSocketService webSocketService;
    @Mock private TripMemberRepository members;
    @Mock private UserRepository users;
    @Mock private ExpenseService expenseService;
    @Mock private TripService tripService;
    @Mock private TripNoteService noteService;
    @Mock private TextModerationService moderation;
    @Mock private LocationImageRepository areas;
    @Mock private TripRealtimePublisher realtime;

    private AssistantProposalService service;
    private final AssistantTurn turn = AssistantTurn.builder().id(UUID.randomUUID()).conversationId(CONVERSATION)
            .tripId(TRIP).userId(ASKER).build();

    @BeforeEach
    void setUp() {
        AssistantTripEdits tripEdits = new AssistantTripEdits(activities, members, users, activityService, expenseService,
                tripService, noteService, moderation);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        AssistantTripPlans tripPlans = new AssistantTripPlans(places, areas, activities, tripService, tripDays, realtime,
                moderation, objectMapper);
        service = new AssistantProposalService(repository, trips, activities, places, activityService, tripDays, tripEdits,
                tripPlans, tripAccessGuard, conversationAccess, webSocketService, objectMapper);
        Trip trip = Trip.builder().id(TRIP).ownerId(ASKER).name("Dốc Lết").currency("VND")
                .budget(new BigDecimal("10000000"))
                .startDate(LocalDate.of(2026, 11, 1)).endDate(LocalDate.of(2026, 11, 3)).build();
        when(moderation.evaluate(any(), any(), any(), any(), any())).thenReturn(ModerationVerdict.allowed());
        when(members.findByTripId(TRIP)).thenReturn(List.of(
                TripMember.builder().id(UUID.randomUUID()).tripId(TRIP).userId(ASKER).status(MemberStatus.ACCEPTED).build(),
                TripMember.builder().id(EDITOR_MEMBER).tripId(TRIP).userId(EDITOR).status(MemberStatus.ACCEPTED).build(),
                TripMember.builder().id(GUEST_MEMBER).tripId(TRIP).isGuest(true).guestName("Lan")
                        .status(MemberStatus.ACCEPTED).build()));
        when(users.findByIds(any())).thenReturn(List.of(User.builder().id(ASKER).fullName("Quyền").build(),
                User.builder().id(EDITOR).fullName("Minh").build()));
        when(trips.findById(TRIP)).thenReturn(Optional.of(trip));
        when(places.findById(PLACE)).thenReturn(Optional.of(Place.builder().id(PLACE).title("Bún chả cá")
                .placeGroup(PlaceGroup.FOOD_AND_DRINK).visibilityStatus(PlaceVisibilityStatus.ACTIVE).build()));
        when(activities.findById(ACTIVITY)).thenReturn(Optional.of(Activity.builder().id(ACTIVITY).tripId(TRIP)
                .dayNumber(1).name("Cầu Rồng").build()));
        when(activities.findById(FOREIGN_ACTIVITY)).thenReturn(Optional.of(Activity.builder().id(FOREIGN_ACTIVITY)
                .tripId(OTHER_TRIP).dayNumber(1).name("Elsewhere").build()));
    }

    private static AssistantReplyRequest.ProposalDraft draft(String action) {
        AssistantReplyRequest.ProposalDraft draft = new AssistantReplyRequest.ProposalDraft();
        draft.setAction(action);
        return draft;
    }

    @Test
    void onlyProposalsNamingThisTripsDaysAndActivitiesAreKept() {
        AssistantReplyRequest.ProposalDraft add = draft("ADD");
        add.setPlaceId(PLACE.toString());
        add.setDayNumber(2);
        add.setStartTime("19:00");
        add.setEndTime("18:00");          // before the start: dropped, the add stays
        AssistantReplyRequest.ProposalDraft outsideTrip = draft("ADD");
        outsideTrip.setPlaceId(PLACE.toString());
        outsideTrip.setDayNumber(9);
        AssistantReplyRequest.ProposalDraft foreign = draft("REMOVE");
        foreign.setActivityId(FOREIGN_ACTIVITY.toString());
        AssistantReplyRequest.ProposalDraft move = draft("MOVE");
        move.setActivityId(ACTIVITY.toString());
        move.setToDayNumber(3);

        List<UUID> created = service.createFromReply(turn, TRIP, List.of(add, outsideTrip, foreign, move));

        assertThat(created).hasSize(2);
        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository, org.mockito.Mockito.times(2)).insertProposal(stored.capture());
        assertThat(stored.getAllValues().get(0).getPayload())
                .contains("\"placeName\":\"Bún chả cá\"").contains("\"startTime\":\"19:00\"")
                .contains("\"category\":\"restaurant\"").doesNotContain("endTime");
        assertThat(stored.getAllValues().get(1).getAction()).isEqualTo("MOVE");
    }

    @Test
    void applyingAnAddCreatesTheActivityAsThePersonWhoTapped() {
        UUID proposalId = pending("ADD", "{\"placeId\":\"" + PLACE + "\",\"dayNumber\":2,\"startTime\":\"19:00\",\"category\":\"restaurant\"}");
        when(activityService.createActivity(eq(TRIP), any(), eq(EDITOR)))
                .thenReturn(ActivityResponse.builder().id(UUID.randomUUID()).build());

        service.apply(EDITOR, proposalId, null);

        verify(tripAccessGuard).requireEditAccess(TRIP, EDITOR);
        ArgumentCaptor<CreateActivityRequest> request = ArgumentCaptor.forClass(CreateActivityRequest.class);
        verify(activityService).createActivity(eq(TRIP), request.capture(), eq(EDITOR));
        assertThat(request.getValue().getDayNumber()).isEqualTo(2);
        assertThat(request.getValue().getStartTime()).isEqualTo(LocalTime.of(19, 0));
        assertThat(request.getValue().getPlaceId()).isEqualTo(PLACE.toString());
        verify(repository).resolveProposal(eq(proposalId), eq("APPLIED"), eq(EDITOR), any(), any(), eq(null), any());
    }

    @Test
    void aMapPlaceCanBeAddedButNotWithoutItsCoordinates() {
        AssistantReplyRequest.ProposalDraft add = draft("ADD");
        add.setDayNumber(2);
        add.setMapPlace(mapPlace("MAPBOX", "dXJuOm1ieHBvaTox", new BigDecimal("21.03")));
        AssistantReplyRequest.ProposalDraft noPoint = draft("ADD");
        noPoint.setDayNumber(2);
        noPoint.setMapPlace(mapPlace("GOONG", "g-1", null));
        AssistantReplyRequest.ProposalDraft move = draft("MOVE");
        move.setActivityId(ACTIVITY.toString());
        move.setToDayNumber(3);
        move.setMapPlace(mapPlace("GOONG", "g-2", new BigDecimal("21.03")));

        List<UUID> created = service.createFromReply(turn, TRIP, List.of(add, noPoint, move));

        assertThat(created).hasSize(2);
        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository, org.mockito.Mockito.times(2)).insertProposal(stored.capture());
        assertThat(stored.getAllValues().get(0).getPayload())
                .contains("\"placeName\":\"Lẩu Bò Ban Công\"").contains("\"mapProvider\":\"MAPBOX\"")
                .contains("\"mapPlaceId\":\"dXJuOm1ieHBvaTox\"").contains("\"category\":\"attraction\"")
                .doesNotContain("placeId\":\"" + PLACE);
        assertThat(stored.getAllValues().get(1).getPayload()).doesNotContain("mapPlaceId");
    }

    @Test
    void applyingAMapPlaceMakesAPlainActivityThatKeepsTheMapboxId() {
        UUID created = UUID.randomUUID();
        UUID proposalId = pending("ADD", "{\"placeName\":\"Lẩu Bò Ban Công\",\"address\":\"12 ngõ 87\","
                + "\"lat\":\"21.03\",\"lng\":\"105.8\",\"mapProvider\":\"MAPBOX\",\"mapPlaceId\":\"mb-1\","
                + "\"dayNumber\":2,\"category\":\"restaurant\"}");
        when(activityService.createActivity(eq(TRIP), any(), eq(EDITOR)))
                .thenReturn(ActivityResponse.builder().id(created).build());

        service.apply(EDITOR, proposalId, null);

        ArgumentCaptor<CreateActivityRequest> request = ArgumentCaptor.forClass(CreateActivityRequest.class);
        verify(activityService).createActivity(eq(TRIP), request.capture(), eq(EDITOR));
        assertThat(request.getValue().getName()).isEqualTo("Lẩu Bò Ban Công");
        assertThat(request.getValue().getPlaceId()).isNull();
        assertThat(request.getValue().getLat()).isEqualByComparingTo("21.03");
        verify(activities).setMapboxId(TRIP, created, "mb-1");
        verify(places, never()).findById(any());
    }

    private static AssistantReplyRequest.MapPlaceRef mapPlace(String provider, String id, BigDecimal lat) {
        AssistantReplyRequest.MapPlaceRef map = new AssistantReplyRequest.MapPlaceRef();
        map.setProvider(provider);
        map.setProviderPlaceId(id);
        map.setName("Lẩu Bò Ban Công");
        map.setAddress("12 ngõ 87 Vũ Phạm Hàm");
        map.setLat(lat);
        map.setLng(new BigDecimal("105.80"));
        return map;
    }

    @Test
    void anActivityDeletedMeanwhileMakesTheProposalStale() {
        UUID gone = UUID.randomUUID();
        UUID proposalId = pending("REMOVE", "{\"activityId\":\"" + gone + "\"}");

        service.apply(EDITOR, proposalId, null);

        verify(activityService, never()).deleteActivity(any(), any(), any());
        verify(repository).resolveProposal(eq(proposalId), eq("STALE"), eq(EDITOR), any(), eq(null), any(), any());
    }

    @Test
    void aViewerCannotApply() {
        UUID proposalId = pending("REMOVE", "{\"activityId\":\"" + ACTIVITY + "\"}");
        doThrow(new BusinessException(4030001, "viewer")).when(tripAccessGuard).requireEditAccess(TRIP, ASKER);

        assertThatThrownBy(() -> service.apply(ASKER, proposalId, null)).isInstanceOf(BusinessException.class);
        verify(activityService, never()).deleteActivity(any(), any(), any());
    }

    @Test
    void anAlreadyResolvedProposalIsReturnedAsItIs() {
        UUID proposalId = UUID.randomUUID();
        AssistantProposal applied = AssistantProposal.builder().id(proposalId).conversationId(CONVERSATION).tripId(TRIP)
                .action("ADD").status("APPLIED").payload("{}").build();
        when(repository.lockProposal(proposalId)).thenReturn(Optional.of(applied));
        when(repository.findProposal(proposalId)).thenReturn(Optional.of(applied));

        AssistantProposalResponse response = service.apply(EDITOR, proposalId, null);

        assertThat(response.getStatus()).isEqualTo("APPLIED");
        verify(activityService, never()).createActivity(any(), any(), any());
    }

    @Test
    void anExtensionLetsTheSameAnswerAddToTheNewDayAndIsStoredFirst() {
        AssistantReplyRequest.ProposalDraft add = draft("ADD");
        add.setPlaceId(PLACE.toString());
        add.setDayNumber(4);
        AssistantReplyRequest.ProposalDraft extend = draft("ADD_DAYS");
        extend.setToDayNumber(4);
        extend.setStartTime("08:00");      // an extension has no time

        List<UUID> created = service.createFromReply(turn, TRIP, List.of(add, extend));

        assertThat(created).hasSize(2);
        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository, org.mockito.Mockito.times(2)).insertProposal(stored.capture());
        assertThat(stored.getAllValues().get(0).getAction()).isEqualTo("ADD_DAYS");
        assertThat(stored.getAllValues().get(0).getPayload())
                .contains("\"dayNumber\":4").contains("\"toDayNumber\":4").doesNotContain("startTime");
        assertThat(stored.getAllValues().get(1).getAction()).isEqualTo("ADD");
    }

    @Test
    void withoutAnExtensionADayAfterTheTripIsDropped() {
        AssistantReplyRequest.ProposalDraft add = draft("ADD");
        add.setPlaceId(PLACE.toString());
        add.setDayNumber(4);

        assertThat(service.createFromReply(turn, TRIP, List.of(add))).isEmpty();
    }

    @Test
    void anExtensionThatShortensOrAddsTooManyDaysIsDropped() {
        AssistantReplyRequest.ProposalDraft same = draft("ADD_DAYS");
        same.setToDayNumber(3);
        AssistantReplyRequest.ProposalDraft tooMany = draft("ADD_DAYS");
        tooMany.setToDayNumber(3 + AssistantProposalService.MAX_ADDED_DAYS + 1);

        assertThat(service.createFromReply(turn, TRIP, List.of(same, tooMany))).isEmpty();
    }

    @Test
    void applyingAnAddOnANewDayFirstLengthensTheTripAsThePersonWhoTapped() {
        UUID proposalId = pending("ADD", "{\"placeId\":\"" + PLACE + "\",\"dayNumber\":4}");
        when(activityService.createActivity(eq(TRIP), any(), eq(EDITOR)))
                .thenReturn(ActivityResponse.builder().id(UUID.randomUUID()).build());

        service.apply(EDITOR, proposalId, null);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(tripDays, activityService);
        order.verify(tripDays).extendTo(TRIP, 4, EDITOR);
        order.verify(activityService).createActivity(eq(TRIP), any(), eq(EDITOR));
    }

    @Test
    void applyingAnExtensionAsksTheTripDaysForItsLastDay() {
        UUID proposalId = pending("ADD_DAYS", "{\"dayNumber\":4,\"toDayNumber\":5,\"baseStartDate\":\"2026-11-01\"}");

        service.apply(EDITOR, proposalId, null);

        verify(tripDays).extendTo(TRIP, 5, EDITOR);
        verify(repository).resolveProposal(eq(proposalId), eq("APPLIED"), eq(EDITOR), any(), eq(null), eq(null), any());
    }

    @Test
    void aReplacementKeepsTheActivityAndPointsItAtTheNewPlace() {
        UUID other = UUID.randomUUID();
        when(places.findById(other)).thenReturn(Optional.of(Place.builder().id(other).title("Hải sản Bé Mặn")
                .placeGroup(PlaceGroup.FOOD_AND_DRINK).visibilityStatus(PlaceVisibilityStatus.ACTIVE).build()));
        AssistantReplyRequest.ProposalDraft replace = draft("REPLACE");
        replace.setActivityId(ACTIVITY.toString());
        replace.setPlaceId(other.toString());

        service.createFromReply(turn, TRIP, List.of(replace));
        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository).insertProposal(stored.capture());
        assertThat(stored.getValue().getPayload()).contains("\"activityName\":\"Cầu Rồng\"")
                .contains("\"placeName\":\"Hải sản Bé Mặn\"").contains("\"category\":\"restaurant\"");

        UUID proposalId = pending("REPLACE", stored.getValue().getPayload());
        service.apply(EDITOR, proposalId, null);

        verify(activities).assignPlace(eq(ACTIVITY), eq(other), any(), any());
        ArgumentCaptor<UpdateActivityRequest> update = ArgumentCaptor.forClass(UpdateActivityRequest.class);
        verify(activityService).updateActivity(eq(TRIP), eq(ACTIVITY), update.capture(), eq(EDITOR));
        assertThat(update.getValue().getName()).isEqualTo("Hải sản Bé Mặn");
        assertThat(update.getValue().getDayNumber()).isNull();
    }

    @Test
    void removingDaysSaysWhatTheTripBecomesAndHowManyActivitiesGo() {
        when(activities.findByTripId(TRIP)).thenReturn(List.of(
                Activity.builder().id(ACTIVITY).tripId(TRIP).dayNumber(3).build(),
                Activity.builder().id(UUID.randomUUID()).tripId(TRIP).dayNumber(1).build()));
        AssistantReplyRequest.ProposalDraft remove = draft("REMOVE_DAYS");
        remove.setDayNumber(3);

        service.createFromReply(turn, TRIP, List.of(remove));

        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository).insertProposal(stored.capture());
        assertThat(stored.getValue().getPayload()).contains("\"toDayNumber\":3").contains("\"activityCount\":1")
                .contains("\"newStartDate\":\"2026-11-01\"").contains("\"newEndDate\":\"2026-11-02\"")
                .contains("\"baseStartDate\":\"2026-11-01\"");
    }

    @Test
    void aDayReshapeGoesAloneInItsAnswer() {
        AssistantReplyRequest.ProposalDraft add = draft("ADD");
        add.setPlaceId(PLACE.toString());
        add.setDayNumber(2);
        AssistantReplyRequest.ProposalDraft swap = draft("SWAP_DAYS");
        swap.setDayNumber(3);
        swap.setToDayNumber(1);
        AssistantReplyRequest.ProposalDraft prepend = draft("PREPEND_DAYS");
        prepend.setDays(1);
        AssistantReplyRequest.ProposalDraft retime = draft("UPDATE_TIME");
        retime.setActivityId(ACTIVITY.toString());
        retime.setStartTime("09:00");

        List<UUID> created = service.createFromReply(turn, TRIP, List.of(add, swap, prepend, retime));

        assertThat(created).hasSize(2);
        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository, org.mockito.Mockito.times(2)).insertProposal(stored.capture());
        assertThat(stored.getAllValues()).extracting(AssistantProposal::getAction)
                .containsExactly("SWAP_DAYS", "UPDATE_TIME");
        assertThat(stored.getAllValues().get(0).getPayload()).contains("\"dayNumber\":1").contains("\"toDayNumber\":3");
    }

    @Test
    void impossibleDayChangesAreDropped() {
        AssistantReplyRequest.ProposalDraft removeAll = draft("REMOVE_DAYS");
        removeAll.setDayNumber(1);
        removeAll.setToDayNumber(3);
        AssistantReplyRequest.ProposalDraft sameDay = draft("SWAP_DAYS");
        sameDay.setDayNumber(2);
        sameDay.setToDayNumber(2);
        AssistantReplyRequest.ProposalDraft tooEarly = draft("PREPEND_DAYS");
        tooEarly.setDays(AssistantProposalService.MAX_ADDED_DAYS + 1);
        AssistantReplyRequest.ProposalDraft sameStart = draft("SHIFT_DATES");
        sameStart.setStartDate("2026-11-01");

        for (AssistantReplyRequest.ProposalDraft draft : List.of(removeAll, sameDay, tooEarly, sameStart)) {
            assertThat(service.createFromReply(turn, TRIP, List.of(draft))).as(draft.getAction()).isEmpty();
        }
    }

    @Test
    void movingTheTripKeepsItsLength() {
        AssistantReplyRequest.ProposalDraft shift = draft("SHIFT_DATES");
        shift.setStartDate("2026-11-08");

        service.createFromReply(turn, TRIP, List.of(shift));

        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository).insertProposal(stored.capture());
        assertThat(stored.getValue().getPayload()).contains("\"newStartDate\":\"2026-11-08\"")
                .contains("\"newEndDate\":\"2026-11-10\"");
        UUID proposalId = pending("SHIFT_DATES", stored.getValue().getPayload());

        service.apply(EDITOR, proposalId, null);

        verify(tripDays).shiftDates(TRIP, LocalDate.of(2026, 11, 8), EDITOR);
    }

    @Test
    void prependingDaysStartsEarlierAndUsesTheSharedDayInsertion() {
        AssistantReplyRequest.ProposalDraft prepend = draft("PREPEND_DAYS");
        prepend.setDays(2);

        service.createFromReply(turn, TRIP, List.of(prepend));

        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository).insertProposal(stored.capture());
        assertThat(stored.getValue().getPayload()).contains("\"newStartDate\":\"2026-10-30\"")
                .contains("\"newEndDate\":\"2026-11-03\"");
        UUID proposalId = pending("PREPEND_DAYS", stored.getValue().getPayload());

        service.apply(EDITOR, proposalId, null);

        verify(tripAccessGuard).requireEditAccess(TRIP, EDITOR);
        verify(tripDays).insertDays(TRIP, 1, 2, EDITOR);
    }

    @Test
    void aDayChangeProposedBeforeTheTripWasRenumberedGoesStale() {
        UUID proposalId = pending("REMOVE_DAYS",
                "{\"dayNumber\":2,\"toDayNumber\":2,\"baseStartDate\":\"2026-10-31\"}");

        service.apply(EDITOR, proposalId, null);

        verify(tripDays, never()).removeDays(any(), anyInt(), anyInt(), any());
        verify(repository).resolveProposal(eq(proposalId), eq("STALE"), eq(EDITOR), any(), eq(null), any(), any());
    }

    @Test
    void anExpenseTheAskerPaidIsSplitBetweenEveryoneAndAppliedAsThePersonWhoTapped() {
        AssistantReplyRequest.ProposalDraft expense = draft("ADD_EXPENSE");
        expense.setChanges(new LinkedHashMap<>(Map.of("amount", "500.000", "category", "transport",
                "description", "Vé máy bay")));

        List<UUID> created = service.createFromReply(turn, TRIP, List.of(expense));

        assertThat(created).hasSize(1);
        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository).insertProposal(stored.capture());
        String payload = stored.getValue().getPayload();
        assertThat(payload).contains("\"amount\":\"500000\"").contains("\"category\":\"TRANSPORT\"")
                .contains("\"currency\":\"VND\"").contains("\"field\":\"paidBy\",\"to\":\"Quyền\"")
                .contains("Quyền, Minh, Lan");

        UUID proposalId = pending("ADD_EXPENSE", payload);
        service.apply(EDITOR, proposalId, null);

        ArgumentCaptor<CreateExpenseRequest> request = ArgumentCaptor.forClass(CreateExpenseRequest.class);
        verify(expenseService).createExpense(eq(TRIP), request.capture(), eq(EDITOR));
        assertThat(request.getValue().getPaidBy()).isEqualTo(ASKER);
        assertThat(request.getValue().getSplits()).extracting(ExpenseSplitRequest::getAmount)
                .containsExactly(new BigDecimal("166666"), new BigDecimal("166666"), new BigDecimal("166668"));
        assertThat(request.getValue().getSplits().get(2).getGuestMemberId()).isEqualTo(GUEST_MEMBER);
        assertThat(request.getValue().getSplits().get(2).getGuestName()).isEqualTo("Lan");
    }

    @Test
    void anExpenseNamingSomeoneNotOnTheTripIsDropped() {
        AssistantReplyRequest.ProposalDraft expense = draft("ADD_EXPENSE");
        expense.setChanges(new LinkedHashMap<>(Map.of("amount", 200000, "paidBy", UUID.randomUUID().toString())));

        assertThat(service.createFromReply(turn, TRIP, List.of(expense))).isEmpty();
    }

    @Test
    void aTripEditKeepsOnlyTheFieldsThatChange() {
        AssistantReplyRequest.ProposalDraft edit = draft("EDIT_TRIP");
        edit.setChanges(new LinkedHashMap<>(Map.of("name", "Dốc Lết", "budget", "12000000", "visibility", "nope")));

        service.createFromReply(turn, TRIP, List.of(edit));

        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository).insertProposal(stored.capture());
        assertThat(stored.getValue().getPayload()).contains("\"budget\":\"12000000\"")
                .doesNotContain("\"name\"").doesNotContain("visibility");
    }

    @Test
    void aTripEditThatChangesNothingIsDropped() {
        AssistantReplyRequest.ProposalDraft edit = draft("EDIT_TRIP");
        edit.setChanges(new LinkedHashMap<>(Map.of("name", "Dốc Lết")));

        assertThat(service.createFromReply(turn, TRIP, List.of(edit))).isEmpty();
    }

    @Test
    void blockedTextIsLeftOutOfAnActivityEdit() {
        when(moderation.evaluate(any(), any(), any(), eq("bad words"), any()))
                .thenReturn(ModerationVerdict.of(ModerationAction.BLOCK, null, null, "bad words"));
        AssistantReplyRequest.ProposalDraft edit = draft("EDIT_ACTIVITY");
        edit.setActivityId(ACTIVITY.toString());
        edit.setChanges(new LinkedHashMap<>(Map.of("notes", "bad words")));

        assertThat(service.createFromReply(turn, TRIP, List.of(edit))).isEmpty();
    }

    @Test
    void aNewActivityNeedsANameAndADayOfTheTrip() {
        AssistantReplyRequest.ProposalDraft flight = draft("NEW_ACTIVITY");
        flight.setDayNumber(1);
        flight.setStartTime("08:00");
        flight.setChanges(new LinkedHashMap<>(Map.of("name", "Bay VN123 HAN - CXR", "transportMode", "plane")));
        AssistantReplyRequest.ProposalDraft nameless = draft("NEW_ACTIVITY");
        nameless.setDayNumber(1);
        AssistantReplyRequest.ProposalDraft outside = draft("NEW_ACTIVITY");
        outside.setDayNumber(9);
        outside.setChanges(new LinkedHashMap<>(Map.of("name", "Later")));

        List<UUID> created = service.createFromReply(turn, TRIP, List.of(flight, nameless, outside));

        assertThat(created).hasSize(1);
        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository).insertProposal(stored.capture());
        assertThat(stored.getValue().getPayload()).contains("\"transportMode\":\"PLANE\"")
                .contains("\"category\":\"transport\"").contains("\"startTime\":\"08:00\"");
    }

    @Test
    void aNoteWithTodoItemsIsATodoList() {
        when(noteService.createTripNote(any(), any(), any()))
                .thenReturn(TripNoteResponse.builder().id(UUID.randomUUID()).build());
        UUID proposalId = pending("ADD_NOTE",
                "{\"changes\":{\"content\":\"Đồ cần mang\",\"todoItems\":[\"Hộ chiếu\",\"Sạc\"]}}");

        service.apply(ASKER, proposalId, null);

        ArgumentCaptor<CreateTripNoteRequest> note = ArgumentCaptor.forClass(CreateTripNoteRequest.class);
        verify(noteService).createTripNote(eq(TRIP), note.capture(), eq(ASKER));
        assertThat(note.getValue().getNoteType()).isEqualTo("TODO");
        assertThat(note.getValue().getContent()).isEqualTo("Đồ cần mang");
        assertThat(note.getValue().getTodoItems()).extracting(TodoItemRequest::getText)
                .containsExactly("Hộ chiếu", "Sạc");
    }

    @Test
    void onlyTheOwnerMayApplyAGuest() {
        UUID proposalId = pending("ADD_GUEST", "{\"changes\":{\"guestName\":\"Hoa\"}}");

        assertThat(service.get(EDITOR, proposalId).getViewerCanEdit()).isFalse();
        assertThat(service.get(ASKER, proposalId).getViewerCanEdit()).isTrue();
    }

    @Test
    void equalSharesAddUpToTheAmount() {
        assertThat(AssistantTripEdits.equalShares(new BigDecimal("100.00"), 3, 2))
                .containsExactly(new BigDecimal("33.33"), new BigDecimal("33.33"), new BigDecimal("33.34"));
        assertThat(AssistantTripEdits.amount("1,250,000", false)).isEqualByComparingTo("1250000");
        assertThat(AssistantTripEdits.amount("0", false)).isNull();
    }

    private static AssistantReplyRequest.PlanItem planItem(String placeId, String name, String startTime) {
        AssistantReplyRequest.PlanItem item = new AssistantReplyRequest.PlanItem();
        item.setPlaceId(placeId);
        item.setName(name);
        item.setStartTime(startTime);
        return item;
    }

    private static AssistantReplyRequest.PlanDay planDay(int number, AssistantReplyRequest.PlanItem... items) {
        AssistantReplyRequest.PlanDay day = new AssistantReplyRequest.PlanDay();
        day.setDayNumber(number);
        day.setItems(new java.util.ArrayList<>(List.of(items)));
        return day;
    }

    @Test
    void aNewTripPlanKeepsCataloguePlacesAndNamedStopsAndDropsAPastDate() {
        when(places.findByIds(any())).thenReturn(List.of(Place.builder().id(PLACE).title("Bún chả cá")
                .placeGroup(PlaceGroup.FOOD_AND_DRINK).visibilityStatus(PlaceVisibilityStatus.ACTIVE).build()));
        when(areas.findBestMatch(any())).thenReturn(Optional.empty());
        AssistantReplyRequest.TripPlanDraft plan = new AssistantReplyRequest.TripPlanDraft();
        plan.setName("Tà Xùa 2N1Đ");
        plan.setDestination("Tà Xùa");
        plan.setStartDate("2020-01-01");                    // in the past: dropped, picked when applying
        plan.setBudget("3.605.000");
        plan.setDays(new java.util.ArrayList<>(List.of(
                planDay(1, planItem(null, "Limousine đón ở Royal City", "06:30"),
                        planItem(PLACE.toString(), "whatever the model called it", "12:30"),
                        planItem(null, "  ", "14:00")),  // no name: dropped
                planDay(2, planItem(null, "Hồ Mắt Ngọc", "08:30")))));
        AssistantReplyRequest.ProposalDraft draft = draft("NEW_TRIP");
        draft.setPlan(plan);

        List<UUID> created = service.createFromReply(turn, null, List.of(draft, draft));

        assertThat(created).hasSize(1);                     // one new trip per answer
        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository).insertProposal(stored.capture());
        assertThat(stored.getValue().getTripId()).isNull();
        assertThat(stored.getValue().getPayload())
                .contains("\"name\":\"Bún chả cá\"").contains("\"category\":\"restaurant\"")
                .contains("\"dayCount\":2").contains("\"itemCount\":3").contains("\"budget\":\"3605000\"")
                .doesNotContain("2020-01-01");
    }

    @Test
    void aPlanCardNamesCataloguePlacesInTheReadersLanguageButKeepsTheTitleStored() throws Exception {
        String payload = "{\"plan\":{\"name\":\"Đà Lạt 2N1Đ\",\"dayCount\":2,\"days\":[{\"dayNumber\":1,\"items\":["
                + "{\"placeId\":\"" + PLACE + "\",\"name\":\"Dalat Night Market\"},{\"name\":\"Tự do\"}]}]},"
                + "\"placeId\":\"" + PLACE + "\",\"placeName\":\"Dalat Night Market\"}";
        UUID proposalId = pending("PLAN_DAYS", payload);
        when(trips.findById(TRIP)).thenReturn(Optional.empty());
        when(places.findTranslationsByPlaceIds(any())).thenReturn(Map.of(PLACE, List.of(
                PlaceTranslation.builder().placeId(PLACE).locale(TranslationLocale.EN).name("Dalat Night Market").build(),
                PlaceTranslation.builder().placeId(PLACE).locale(TranslationLocale.VI).name("Chợ đêm Đà Lạt").build())));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(AcceptLanguageFilter.HEADER_NAME, "vi-VN");
        AssistantProposalResponse[] card = new AssistantProposalResponse[1];
        new AcceptLanguageFilter().doFilter(request, new MockHttpServletResponse(),
                (req, res) -> card[0] = service.get(ASKER, proposalId));

        assertThat(card[0].getPlan().getDays().get(0).getItems())
                .extracting(AssistantTripPlanResponse.Item::getName).containsExactly("Chợ đêm Đà Lạt", "Tự do");
        assertThat(card[0].getPlaceName()).isEqualTo("Chợ đêm Đà Lạt");
        // The stored payload keeps the title that applying copies into the trip.
        assertThat(repository.findProposal(proposalId).orElseThrow().getPayload()).contains("Dalat Night Market");
    }

    @Test
    void onlyTheAskerCreatesThePlannedTripOnTheDayTheyPick() {
        LocalDate start = LocalDate.now().plusDays(10);
        UUID proposalId = UUID.randomUUID();
        AssistantProposal proposal = AssistantProposal.builder().id(proposalId).conversationId(CONVERSATION)
                .requestedBy(ASKER).action("NEW_TRIP").status("PENDING")
                .payload("{\"plan\":{\"name\":\"Tà Xùa\",\"destination\":\"Tà Xùa\",\"dayCount\":2,\"currency\":\"VND\","
                        + "\"days\":[{\"dayNumber\":1,\"items\":[{\"name\":\"Limousine\",\"startTime\":\"06:30\","
                        + "\"category\":\"transport\",\"transportMode\":\"CAR\"}]}]}}")
                .build();
        when(repository.lockProposal(proposalId)).thenReturn(Optional.of(proposal));
        when(repository.findProposal(proposalId)).thenReturn(Optional.of(proposal));
        UUID created = UUID.randomUUID();
        when(tripService.createTrip(any(), eq(ASKER))).thenReturn(TripResponse.builder().id(created).build());

        assertThatThrownBy(() -> service.apply(EDITOR, proposalId, start)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.apply(ASKER, proposalId, null)).isInstanceOf(BusinessException.class);
        service.apply(ASKER, proposalId, start);

        ArgumentCaptor<com.ds.goroute.dto.request.CreateTripRequest> request =
                ArgumentCaptor.forClass(com.ds.goroute.dto.request.CreateTripRequest.class);
        verify(tripService).createTrip(request.capture(), eq(ASKER));
        assertThat(request.getValue().getStartDate()).isEqualTo(start);
        assertThat(request.getValue().getEndDate()).isEqualTo(start.plusDays(1));
        verify(activities).insert(org.mockito.ArgumentMatchers.argThat(a -> created.equals(a.getTripId())
                && "Limousine".equals(a.getName()) && a.getDayNumber() == 1));
        verify(repository).resolveProposal(eq(proposalId), eq("APPLIED"), eq(ASKER), any(), eq(null), eq(null), eq(created));
    }

    @Test
    void aPlanForTheTripMayRunPastItsEnd() {
        when(places.findByIds(any())).thenReturn(List.of());
        AssistantReplyRequest.TripPlanDraft plan = new AssistantReplyRequest.TripPlanDraft();
        plan.setDays(new java.util.ArrayList<>(List.of(planDay(4, planItem(null, "Chợ đêm", "19:00")))));
        AssistantReplyRequest.ProposalDraft draft = draft("PLAN_DAYS");
        draft.setPlan(plan);

        assertThat(service.createFromReply(turn, TRIP, List.of(draft))).hasSize(1);

        ArgumentCaptor<AssistantProposal> stored = ArgumentCaptor.forClass(AssistantProposal.class);
        verify(repository).insertProposal(stored.capture());
        assertThat(stored.getValue().getPayload()).contains("\"newEndDate\":\"2026-11-04\"")
                .contains("\"baseStartDate\":\"2026-11-01\"");
    }

    private UUID pending(String action, String payload) {
        UUID proposalId = UUID.randomUUID();
        AssistantProposal proposal = AssistantProposal.builder().id(proposalId).conversationId(CONVERSATION).tripId(TRIP)
                .action(action).status("PENDING").payload(payload).build();
        when(repository.lockProposal(proposalId)).thenReturn(Optional.of(proposal));
        when(repository.findProposal(proposalId)).thenReturn(Optional.of(proposal));
        return proposalId;
    }
}
