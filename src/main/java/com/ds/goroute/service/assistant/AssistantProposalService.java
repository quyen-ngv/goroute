package com.ds.goroute.service.assistant;

import com.ds.goroute.config.filter.AcceptLanguageFilter;
import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.AssistantReplyRequest;
import com.ds.goroute.dto.request.CreateActivityRequest;
import com.ds.goroute.dto.request.UpdateActivityRequest;
import com.ds.goroute.dto.response.ActivityResponse;
import com.ds.goroute.dto.response.AssistantProposalResponse;
import com.ds.goroute.dto.response.AssistantTripPlanResponse;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.AssistantProposal;
import com.ds.goroute.entity.AssistantTurn;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.AssistantRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.service.trip.TripDayService;
import com.ds.goroute.service.ActivityService;
import com.ds.goroute.service.MarketplaceConversationAccessService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.WebSocketService;
import com.ds.goroute.type.AssistantProposalAction;
import com.ds.goroute.type.AssistantProposalStatus;
import com.ds.goroute.type.PlaceGroup;
import com.ds.goroute.type.PlaceVisibilityStatus;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Pengoo's proposed changes to a trip. The assistant only ever writes a proposal; applying it is
 * a person's action, performed with that person's own permission (owner or editor) through the
 * normal activity and trip services, so the trip's history, notifications and realtime events
 * name them.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantProposalService {

    static final String EVENT_PROPOSAL_UPDATED = "ASSISTANT_PROPOSAL_UPDATED";
    private static final Pattern CATEGORY = Pattern.compile("[a-z_]{2,40}");
    /** The most days one ADD_DAYS or PREPEND_DAYS proposal may add. */
    static final int MAX_ADDED_DAYS = 7;
    /** How far a SHIFT_DATES proposal may move a trip, either way. */
    static final int MAX_SHIFT_DAYS = 730;

    private final AssistantRepository repository;
    private final TripRepository trips;
    private final ActivityRepository activities;
    private final PlaceRepository places;
    private final ActivityService activityService;
    private final TripDayService tripDays;
    private final AssistantTripEdits tripEdits;
    private final AssistantTripPlans tripPlans;
    private final TripAccessGuard tripAccessGuard;
    private final MarketplaceConversationAccessService conversationAccess;
    private final WebSocketService webSocketService;
    private final ObjectMapper objectMapper;
    /** Absent in hand-built tests, where applied stops are then not looked up afterwards. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.service.placelookup.ActivityPlaceLinker placeLinker;
    /** Absent in hand-built tests, where an OPTIMIZE_PLAN draft is then dropped. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AssistantTripOptimizations optimizations;

    /**
     * Stores the valid proposals of one answer and returns their ids in order. Invalid ones are
     * dropped, never repaired: a proposal names a real activity of the trip, a real day, a real place.
     *
     * <p>Day-changing proposals come first. A change that renumbers or re-dates the days goes
     * alone: a second one, or an add/move by day number next to it, would be read against
     * numbering that is gone once the first is applied, so those are dropped.
     *
     * @param conversationTripId the trip of the thread (a trip chat); null in the 1:1 chat, where a
     *                           proposal names its own trip and the asker must be able to edit it
     */
    @Transactional
    public List<UUID> createFromReply(AssistantTurn turn, UUID conversationTripId,
                                      List<AssistantReplyRequest.ProposalDraft> drafts) {
        if (drafts == null || drafts.isEmpty()) return List.of();
        List<AssistantReplyRequest.ProposalDraft> ordered = new ArrayList<>(drafts);
        ordered.sort(Comparator.comparingInt(draft -> order(action(draft))));
        Map<UUID, Integer> extendedTo = new HashMap<>();
        boolean reshaped = false;
        boolean plannedNewTrip = false;
        boolean optimized = false;
        Set<UUID> plannedTrips = new HashSet<>();
        List<UUID> created = new ArrayList<>();
        for (AssistantReplyRequest.ProposalDraft draft : ordered) {
            AssistantProposalAction action = action(draft);
            if (action == null) {
                dropped(turn, draft, "unknown action");
                continue;
            }
            boolean byDayNumber = action == AssistantProposalAction.ADD || action == AssistantProposalAction.MOVE
                    || action == AssistantProposalAction.ADD_DAYS || action == AssistantProposalAction.NEW_ACTIVITY
                    || action == AssistantProposalAction.PLAN_DAYS || action == AssistantProposalAction.OPTIMIZE_PLAN;
            if (reshaped && (AssistantProposalAction.RESHAPES_DAYS.contains(action) || byDayNumber)) {
                dropped(turn, draft, "the answer already reshapes the trip's days");
                continue;
            }
            // One new trip per answer and one plan per trip: a second would be another version of the same plan.
            if (action == AssistantProposalAction.NEW_TRIP && plannedNewTrip) {
                dropped(turn, draft, "a second new trip in one answer");
                continue;
            }
            if (action == AssistantProposalAction.OPTIMIZE_PLAN && optimized) {
                dropped(turn, draft, "a second optimisation in one answer");
                continue;
            }
            try {
                Optional<AssistantProposal> built = buildProposal(turn, conversationTripId, action, draft, extendedTo);
                if (built.isEmpty()) {
                    dropped(turn, draft, "does not fit the trip (no trip the asker can edit, a place,"
                            + " activity or day that is not there, or a change outside the allowed bounds)");
                    continue;
                }
                AssistantProposal proposal = built.get();
                if (action == AssistantProposalAction.PLAN_DAYS && !plannedTrips.add(proposal.getTripId())) {
                    dropped(turn, draft, "a second plan for the same trip");
                    continue;
                }
                repository.insertProposal(proposal);
                created.add(proposal.getId());
                if (action == AssistantProposalAction.OPTIMIZE_PLAN) {
                    optimizations.charge(turn.getUserId(), proposal.getId());
                    optimized = true;
                }
                plannedNewTrip |= action == AssistantProposalAction.NEW_TRIP;
                if (action == AssistantProposalAction.ADD_DAYS) {
                    extendedTo.merge(proposal.getTripId(), integer(payload(proposal).get("toDayNumber")), Math::max);
                }
                reshaped |= AssistantProposalAction.RESHAPES_DAYS.contains(action);
            } catch (RuntimeException e) {
                dropped(turn, draft, e.getMessage());
            }
        }
        return created;
    }

    /**
     * A draft Pengoo sent that became no proposal: the reader gets no Apply button for it. Logged
     * with its reason so "Pengoo said it prepared a change but there is nothing to apply" can be
     * traced from the turn id.
     */
    private static void dropped(AssistantTurn turn, AssistantReplyRequest.ProposalDraft draft, String reason) {
        log.warn("Assistant turn {}: proposal dropped, action={}, reason={}",
                turn.getId(), draft.getAction(), reason);
    }

    /** Day reshapes first, then the extension the adds may need, then everything else as given. */
    private static int order(AssistantProposalAction action) {
        if (action == null) return 3;
        if (AssistantProposalAction.RESHAPES_DAYS.contains(action)) return 0;
        return action == AssistantProposalAction.ADD_DAYS ? 1 : 2;
    }

    private static AssistantProposalAction action(AssistantReplyRequest.ProposalDraft draft) {
        try {
            return draft.getAction() == null ? null : AssistantProposalAction.valueOf(draft.getAction());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Transactional(readOnly = true)
    public AssistantProposalResponse get(UUID viewerId, UUID proposalId) {
        AssistantProposal proposal = repository.findProposal(proposalId).orElseThrow(this::notFound);
        conversationAccess.requireAccess(proposal.getConversationId(), viewerId);
        AssistantProposalResponse response = response(proposal);
        // A NEW_TRIP has a trip only once applied; the trip it names may have been deleted since.
        java.util.Optional<Trip> trip = proposal.getTripId() == null
                ? java.util.Optional.empty() : trips.findById(proposal.getTripId());
        response.setTripDeleted(proposal.getTripId() != null && trip.isEmpty());
        if (AssistantProposalAction.NEW_TRIP.name().equals(proposal.getAction())) {
            // The planned trip is the asker's: only they create it, and they become its owner.
            response.setViewerCanEdit(viewerId.equals(proposal.getRequestedBy()));
            return response;
        }
        // Only the owner adds people to a trip, so only the owner may apply ADD_GUEST.
        boolean ownerOnly = AssistantProposalAction.ADD_GUEST.name().equals(proposal.getAction());
        response.setViewerCanEdit(trip
                .map(t -> ownerOnly ? viewerId.equals(t.getOwnerId()) : tripAccessGuard.canEdit(t, viewerId))
                .orElse(false));
        return response;
    }

    /**
     * Applies a pending proposal as the viewer. Idempotent: a proposal already resolved is returned
     * as it is. A proposal the trip has moved on from (its activity is gone, the days were
     * renumbered since) becomes STALE instead of failing the request.
     *
     * @param startDate NEW_TRIP only: the first day the applier picked; null keeps the plan's own
     *                  dates (a plan without dates then cannot be applied)
     */
    @Transactional
    public AssistantProposalResponse apply(UUID viewerId, UUID proposalId, LocalDate startDate) {
        return apply(viewerId, proposalId, startDate, null);
    }

    /**
     * @param acceptedChangeIds OPTIMIZE_PLAN only: the changes (activity ids) the applier kept ticked;
     *                          null applies them all
     */
    @Transactional
    public AssistantProposalResponse apply(UUID viewerId, UUID proposalId, LocalDate startDate,
                                           List<UUID> acceptedChangeIds) {
        AssistantProposal proposal = repository.lockProposal(proposalId).orElseThrow(this::notFound);
        conversationAccess.requireAccess(proposal.getConversationId(), viewerId);
        if (!AssistantProposalStatus.PENDING.name().equals(proposal.getStatus())) {
            return reload(proposalId);
        }
        Map<String, Object> payload = payload(proposal);
        AssistantProposalAction action = AssistantProposalAction.valueOf(proposal.getAction());
        LocalDateTime now = LocalDateTime.now();
        if (action == AssistantProposalAction.NEW_TRIP) {
            requireAsker(proposal, viewerId);
            UUID createdTripId = tripPlans.createTrip(payload, startDate, viewerId);
            linkPlacesLater(createdTripId);
            return resolve(proposal, AssistantProposalStatus.APPLIED, viewerId, now, null, null, createdTripId);
        }
        tripAccessGuard.requireEditAccess(proposal.getTripId(), viewerId);
        UUID tripId = proposal.getTripId();
        UUID activityId = uuid(payload.get("activityId"));
        if (AssistantProposalAction.NAMES_ACTIVITY.contains(action) && activityOfTrip(tripId, activityId).isEmpty()) {
            return resolve(proposal, AssistantProposalStatus.STALE, viewerId, now, null, "Activity no longer exists");
        }
        if (AssistantProposalAction.NAMES_EXPENSE.contains(action)) {
            String gone = tripEdits.staleExpense(tripId, payload, viewerId);
            if (gone != null) return resolve(proposal, AssistantProposalStatus.STALE, viewerId, now, null, gone);
        }
        Trip trip = trips.findById(tripId).orElseThrow(this::notFound);
        String staleReason = staleDays(action, payload, trip);
        if (staleReason == null && action == AssistantProposalAction.OPTIMIZE_PLAN) {
            staleReason = optimizations.stale(trip, payload);
        }
        if (staleReason != null) {
            return resolve(proposal, AssistantProposalStatus.STALE, viewerId, now, null, staleReason);
        }
        UUID resultActivityId = switch (action) {
            case ADD -> {
                ensureDays(tripId, integer(payload.get("dayNumber")), viewerId);
                yield addPlace(proposal, payload, viewerId);
            }
            case MOVE -> {
                ensureDays(tripId, integer(payload.get("toDayNumber")), viewerId);
                activityService.updateActivity(tripId, activityId, UpdateActivityRequest.builder()
                        .dayNumber(integer(payload.get("toDayNumber")))
                        .startTime(time(payload.get("startTime")))
                        .endTime(time(payload.get("endTime")))
                        .build(), viewerId);
                yield activityId;
            }
            case UPDATE_TIME -> {
                activityService.updateActivity(tripId, activityId, UpdateActivityRequest.builder()
                        .startTime(time(payload.get("startTime")))
                        .endTime(time(payload.get("endTime")))
                        .build(), viewerId);
                yield activityId;
            }
            case REMOVE -> {
                activityService.deleteActivity(tripId, activityId, viewerId);
                yield activityId;
            }
            case REPLACE -> {
                replacePlace(tripId, activityId, payload, viewerId);
                yield activityId;
            }
            case ADD_DAYS -> {
                ensureDays(tripId, integer(payload.get("toDayNumber")), viewerId);
                yield null;
            }
            case PREPEND_DAYS -> {
                tripDays.insertDays(tripId, 1, integer(payload.get("days")), viewerId);
                yield null;
            }
            case REMOVE_DAYS -> {
                tripDays.removeDays(tripId, integer(payload.get("dayNumber")), integer(payload.get("toDayNumber")), viewerId);
                yield null;
            }
            case SWAP_DAYS -> {
                tripDays.swapDays(tripId, integer(payload.get("dayNumber")), integer(payload.get("toDayNumber")), viewerId);
                yield null;
            }
            case SHIFT_DATES -> {
                tripDays.shiftDates(tripId, LocalDate.parse(text(payload.get("startDate"))), viewerId);
                yield null;
            }
            case INSERT_DAYS -> {
                tripDays.insertDays(tripId, integer(payload.get("dayNumber")), integer(payload.get("days")), viewerId);
                yield null;
            }
            case MOVE_DAY -> {
                tripDays.moveDay(tripId, integer(payload.get("dayNumber")), integer(payload.get("toDayNumber")), viewerId);
                yield null;
            }
            case DUPLICATE_DAY -> {
                tripDays.duplicateDay(tripId, integer(payload.get("dayNumber")), viewerId);
                yield null;
            }
            case NEW_ACTIVITY -> {
                ensureDays(tripId, integer(payload.get("dayNumber")), viewerId);
                yield tripEdits.apply(action, tripId, payload, viewerId);
            }
            case EDIT_TRIP, EDIT_ACTIVITY, ADD_EXPENSE, EDIT_EXPENSE, REMOVE_EXPENSE, ADD_NOTE, ADD_GUEST ->
                    tripEdits.apply(action, tripId, payload, viewerId);
            case PLAN_DAYS -> {
                tripPlans.planDays(tripId, payload, viewerId);
                yield null;
            }
            case OPTIMIZE_PLAN -> {
                repository.updateProposalPayload(proposalId,
                        json(optimizations.apply(trip, payload, acceptedChangeIds, viewerId)));
                yield null;
            }
            case NEW_TRIP -> throw new IllegalStateException("NEW_TRIP is applied above");
        };
        if (ADDS_STOPS.contains(action)) linkPlacesLater(tripId);
        return resolve(proposal, AssistantProposalStatus.APPLIED, viewerId, now, resultActivityId, null);
    }

    /** Actions that can save a stop with no catalogue place (a map place, or a name only). */
    private static final java.util.Set<AssistantProposalAction> ADDS_STOPS = java.util.EnumSet.of(
            AssistantProposalAction.ADD, AssistantProposalAction.REPLACE, AssistantProposalAction.NEW_ACTIVITY,
            AssistantProposalAction.EDIT_ACTIVITY, AssistantProposalAction.PLAN_DAYS);

    /** After the commit, in the background: the trip's stops without a place are looked up on Google Maps. */
    private void linkPlacesLater(UUID tripId) {
        if (placeLinker != null) placeLinker.linkTripLater(tripId);
    }

    @Transactional
    public AssistantProposalResponse dismiss(UUID viewerId, UUID proposalId) {
        AssistantProposal proposal = repository.lockProposal(proposalId).orElseThrow(this::notFound);
        conversationAccess.requireAccess(proposal.getConversationId(), viewerId);
        if (!AssistantProposalStatus.PENDING.name().equals(proposal.getStatus())) {
            return reload(proposalId);
        }
        if (AssistantProposalAction.NEW_TRIP.name().equals(proposal.getAction())) {
            requireAsker(proposal, viewerId);
        } else {
            tripAccessGuard.requireEditAccess(proposal.getTripId(), viewerId);
        }
        return resolve(proposal, AssistantProposalStatus.DISMISSED, viewerId, LocalDateTime.now(), null, null);
    }

    /**
     * Puts an applied OPTIMIZE_PLAN back, as an owner or editor, within {@link
     * AssistantTripOptimizations#UNDO_HOURS} and only while nobody changed the trip since.
     * Idempotent: a proposal already undone is returned as it is.
     */
    @Transactional
    public AssistantProposalResponse undo(UUID viewerId, UUID proposalId) {
        AssistantProposal proposal = repository.lockProposal(proposalId).orElseThrow(this::notFound);
        conversationAccess.requireAccess(proposal.getConversationId(), viewerId);
        if (!AssistantProposalAction.OPTIMIZE_PLAN.name().equals(proposal.getAction())
                || !AssistantProposalStatus.APPLIED.name().equals(proposal.getStatus())) {
            return reload(proposalId);
        }
        Trip trip = tripAccessGuard.requireEditAccess(proposal.getTripId(), viewerId);
        optimizations.undo(trip, payload(proposal), proposal.getResolvedAt(), viewerId);
        repository.undoProposal(proposalId, viewerId, LocalDateTime.now());
        AssistantProposalResponse response = reload(proposalId);
        broadcastAfterCommit(proposal.getConversationId(), viewerId, response);
        return response;
    }

    /** A planned new trip belongs to the person who asked for it. */
    private static void requireAsker(AssistantProposal proposal, UUID viewerId) {
        if (!viewerId.equals(proposal.getRequestedBy())) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only the person who asked can create this trip");
        }
    }

    /**
     * The plan cards under the given messages as notes for the history Pengoo reads, by message id.
     * Only plans: other proposals are one-line changes the answer text already names.
     *
     * @param locale the asker's app language, in which the cards' catalogue stops are named
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> planNotes(List<UUID> messageIds, String locale) {
        Map<UUID, String> notes = new LinkedHashMap<>();
        if (messageIds == null || messageIds.isEmpty()) return notes;
        for (AssistantProposal proposal : repository.findPlanProposalsOfMessages(messageIds)) {
            String note = tripPlans.historyNote(proposal, payload(proposal), locale);
            if (note != null && proposal.getMessageId() != null) {
                notes.merge(proposal.getMessageId(), note, (first, second) -> first + " " + second);
            }
        }
        return notes;
    }

    /**
     * Why a proposal that counts days can no longer be applied, or null. Day numbers are read
     * from the trip's start, so a trip that starts on another date than when it was proposed has
     * other days under those numbers; a removal or swap must also still fit the trip.
     */
    private static String staleDays(AssistantProposalAction action, Map<String, Object> payload, Trip trip) {
        if (!AssistantProposalAction.NUMBERS_DAYS.contains(action)) return null;
        String base = text(payload.get("baseStartDate"));
        if (base != null && !base.equals(String.valueOf(trip.getStartDate()))) return "The trip's days changed";
        int days = AssistantTripSnapshots.dayCount(trip);
        Integer from = integer(payload.get("dayNumber"));
        Integer to = integer(payload.get("toDayNumber"));
        return switch (action) {
            case REMOVE_DAYS -> from == null || to == null || to > days || to - from + 1 >= days
                    ? "Those days are no longer in the trip" : null;
            case SWAP_DAYS, MOVE_DAY -> from == null || to == null || from > days || to > days
                    ? "Those days are no longer in the trip" : null;
            case INSERT_DAYS, DUPLICATE_DAY -> from == null || from > days ? "Those days are no longer in the trip" : null;
            default -> null;
        };
    }

    /** Lengthens the trip at its end so it has {@code dayNumber}; see {@link TripDayService#extendTo}. */
    private void ensureDays(UUID tripId, Integer dayNumber, UUID viewerId) {
        if (dayNumber != null) tripDays.extendTo(tripId, dayNumber, viewerId);
    }

    private UUID addPlace(AssistantProposal proposal, Map<String, Object> payload, UUID viewerId) {
        UUID placeId = uuid(payload.get("placeId"));
        if (placeId == null && payload.get("mapPlaceId") != null) return addMapPlace(proposal, payload, viewerId);
        Place place = places.findById(placeId).orElseThrow(this::notFound);
        ActivityResponse created = activityService.createActivity(proposal.getTripId(), CreateActivityRequest.builder()
                .name(place.getTitle())
                .placeId(place.getId().toString())
                .address(place.getAddress())
                .lat(place.getLatitude())
                .lng(place.getLongitude())
                .dayNumber(integer(payload.get("dayNumber")))
                .startTime(time(payload.get("startTime")))
                .endTime(time(payload.get("endTime")))
                .category(text(payload.get("category")))
                .isAccommodation(place.getPlaceGroup() == PlaceGroup.ACCOMMODATION ? Boolean.TRUE : null)
                .build(), viewerId);
        return created.getId();
    }

    /**
     * A map place becomes a plain activity: its name, address and coordinates, no catalogue link,
     * and the Mapbox id when Mapbox found it.
     */
    private UUID addMapPlace(AssistantProposal proposal, Map<String, Object> payload, UUID viewerId) {
        ActivityResponse created = activityService.createActivity(proposal.getTripId(), CreateActivityRequest.builder()
                .name(text(payload.get("placeName")))
                .address(text(payload.get("address")))
                .lat(decimal(payload.get("lat")))
                .lng(decimal(payload.get("lng")))
                .dayNumber(integer(payload.get("dayNumber")))
                .startTime(time(payload.get("startTime")))
                .endTime(time(payload.get("endTime")))
                .category(text(payload.get("category")))
                .build(), viewerId);
        String mapboxId = mapboxId(payload);
        if (mapboxId != null) activities.setMapboxId(proposal.getTripId(), created.getId(), mapboxId);
        return created.getId();
    }

    /**
     * Points the activity at another catalogue place and takes that place's name, address and
     * category; its day, notes and expenses stay, and its time unless the proposal gives one.
     * A map place instead drops the catalogue link and takes the map place's name, address and
     * coordinates (and Mapbox id).
     */
    private void replacePlace(UUID tripId, UUID activityId, Map<String, Object> payload, UUID viewerId) {
        if (uuid(payload.get("placeId")) == null && payload.get("mapPlaceId") != null) {
            activities.assignMapPlace(tripId, activityId, decimal(payload.get("lat")), decimal(payload.get("lng")),
                    mapboxId(payload));
            activityService.updateActivity(tripId, activityId, UpdateActivityRequest.builder()
                    .name(text(payload.get("placeName")))
                    .address(text(payload.get("address")))
                    .category(text(payload.get("category")))
                    .startTime(time(payload.get("startTime")))
                    .endTime(time(payload.get("endTime")))
                    .build(), viewerId);
            return;
        }
        Place place = places.findById(uuid(payload.get("placeId"))).orElseThrow(this::notFound);
        // place_ref_id wins over place_id when the app reads the link, so both move together.
        activities.assignPlace(activityId, place.getId(), place.getLatitude(), place.getLongitude());
        activityService.updateActivity(tripId, activityId, UpdateActivityRequest.builder()
                .name(place.getTitle())
                .address(place.getAddress())
                .category(text(payload.get("category")))
                .isAccommodation(place.getPlaceGroup() == PlaceGroup.ACCOMMODATION)
                .startTime(time(payload.get("startTime")))
                .endTime(time(payload.get("endTime")))
                .build(), viewerId);
    }

    private AssistantProposalResponse resolve(AssistantProposal proposal, AssistantProposalStatus status, UUID viewerId,
                                              LocalDateTime at, UUID resultActivityId, String reason) {
        return resolve(proposal, status, viewerId, at, resultActivityId, reason, null);
    }

    /** @param createdTripId NEW_TRIP: the trip applying created, stored as the proposal's trip */
    private AssistantProposalResponse resolve(AssistantProposal proposal, AssistantProposalStatus status, UUID viewerId,
                                              LocalDateTime at, UUID resultActivityId, String reason,
                                              UUID createdTripId) {
        repository.resolveProposal(proposal.getId(), status.name(), viewerId, at, resultActivityId, reason, createdTripId);
        AssistantProposalResponse response = reload(proposal.getId());
        broadcastAfterCommit(proposal.getConversationId(), viewerId, response);
        return response;
    }

    private AssistantProposalResponse reload(UUID proposalId) {
        return response(repository.findProposal(proposalId).orElseThrow(this::notFound));
    }

    /**
     * @param extendedTo per trip, the last day an ADD_DAYS proposal of the same answer reaches;
     *                   ADD and MOVE may target those days too
     */
    private Optional<AssistantProposal> buildProposal(AssistantTurn turn, UUID conversationTripId,
                                                      AssistantProposalAction action,
                                                      AssistantReplyRequest.ProposalDraft draft,
                                                      Map<UUID, Integer> extendedTo) {
        if (action == AssistantProposalAction.NEW_TRIP) {
            Map<String, Object> payload = new LinkedHashMap<>();
            if (!tripPlans.buildNewTrip(draft.getPlan(), payload)) return Optional.empty();
            return Optional.of(proposal(turn, null, action, payload, draft.getSummary()));
        }
        UUID tripId = conversationTripId != null ? conversationTripId : uuid(draft.getTripId());
        if (tripId == null) return Optional.empty();
        Trip trip = trips.findById(tripId).filter(t -> !Boolean.TRUE.equals(t.getIsDeleted())).orElse(null);
        // In a trip chat anyone may ask, and a member who can edit applies; in the 1:1 chat the
        // proposal names one of the asker's own trips, which they must be able to edit.
        boolean ownTripInDirectChat = conversationTripId == null;
        if (trip == null || (ownTripInDirectChat && !tripAccessGuard.canEdit(trip, turn.getUserId()))) {
            return Optional.empty();
        }
        int days = AssistantTripSnapshots.dayCount(trip);
        int lastDay = Math.max(days, extendedTo.getOrDefault(tripId, 0));
        boolean dated = trip.getStartDate() != null && trip.getEndDate() != null;
        Integer from = draft.getDayNumber();
        Integer to = draft.getToDayNumber();
        Map<String, Object> payload = new LinkedHashMap<>();
        switch (action) {
            case ADD -> {
                Place place = activePlace(draft.getPlaceId());
                AssistantMapPlace mapPlace = place == null ? mapPlace(draft) : null;
                if ((place == null && mapPlace == null) || !validDay(from, lastDay)) return Optional.empty();
                if (place != null) putPlace(payload, place, draft.getCategory());
                else putMapPlace(payload, mapPlace, draft.getCategory());
                payload.put("dayNumber", from);
            }
            case MOVE -> {
                Activity activity = activityOfTrip(tripId, uuid(draft.getActivityId())).orElse(null);
                if (activity == null || !validDay(to, lastDay)) return Optional.empty();
                putActivity(payload, activity);
                payload.put("toDayNumber", to);
            }
            case UPDATE_TIME -> {
                Activity activity = activityOfTrip(tripId, uuid(draft.getActivityId())).orElse(null);
                if (activity == null || draft.getStartTime() == null) return Optional.empty();
                putActivity(payload, activity);
            }
            case REMOVE -> {
                Activity activity = activityOfTrip(tripId, uuid(draft.getActivityId())).orElse(null);
                if (activity == null) return Optional.empty();
                putActivity(payload, activity);
            }
            case REPLACE -> {
                Activity activity = activityOfTrip(tripId, uuid(draft.getActivityId())).orElse(null);
                Place place = activePlace(draft.getPlaceId());
                AssistantMapPlace mapPlace = place == null ? mapPlace(draft) : null;
                if (activity == null || (place == null && mapPlace == null)) return Optional.empty();
                if (place != null && place.getId().equals(AssistantTripSnapshots.catalogueId(activity))) {
                    return Optional.empty();
                }
                if (mapPlace != null && mapPlace.isMapbox() && mapPlace.providerPlaceId().equals(activity.getMapboxId())) {
                    return Optional.empty();
                }
                putActivity(payload, activity);
                if (place != null) putPlace(payload, place, draft.getCategory());
                else putMapPlace(payload, mapPlace, draft.getCategory());
            }
            case ADD_DAYS -> {
                // Only at the end, only a few days at a time, and only on a trip with dates.
                Integer target = to != null ? to : from;
                if (!dated || target == null || target <= days
                        || target > Math.min(days + MAX_ADDED_DAYS, AssistantActionService.MAX_TRIP_DAYS)) {
                    return Optional.empty();
                }
                payload.put("dayNumber", days + 1);
                payload.put("toDayNumber", target);
                putDates(payload, trip.getStartDate(), trip.getStartDate().plusDays(target - 1L));
            }
            case PREPEND_DAYS -> {
                Integer count = draft.getDays();
                if (!dated || count == null || count < 1 || count > MAX_ADDED_DAYS
                        || days + count > AssistantActionService.MAX_TRIP_DAYS) {
                    return Optional.empty();
                }
                payload.put("days", count);
                putDates(payload, trip.getStartDate().minusDays(count), trip.getEndDate());
            }
            case REMOVE_DAYS -> {
                int last = to != null ? to : from == null ? 0 : from;
                if (!dated || from == null || from < 1 || last < from || last > days || last - from + 1 >= days) {
                    return Optional.empty();
                }
                int count = last - from + 1;
                payload.put("dayNumber", from);
                payload.put("toDayNumber", last);
                payload.put("activityCount", activitiesOn(tripId, from, last));
                if (from == 1) {
                    putDates(payload, trip.getStartDate().plusDays(count), trip.getEndDate());
                } else {
                    putDates(payload, trip.getStartDate(), trip.getEndDate().minusDays(count));
                }
            }
            case SWAP_DAYS -> {
                if (!validDay(from, days) || !validDay(to, days) || from.equals(to)) return Optional.empty();
                payload.put("dayNumber", Math.min(from, to));
                payload.put("toDayNumber", Math.max(from, to));
            }
            case INSERT_DAYS -> {
                // Only between two days: before day 1 is PREPEND_DAYS, after the last ADD_DAYS.
                Integer count = draft.getDays() == null ? Integer.valueOf(1) : draft.getDays();
                if (!dated || from == null || from < 2 || from > days || count < 1 || count > MAX_ADDED_DAYS
                        || days + count > AssistantActionService.MAX_TRIP_DAYS) {
                    return Optional.empty();
                }
                payload.put("dayNumber", from);
                payload.put("days", count);
                putDates(payload, trip.getStartDate(), trip.getEndDate().plusDays(count));
            }
            case MOVE_DAY -> {
                if (!dated || !validDay(from, days) || !validDay(to, days) || from.equals(to)) return Optional.empty();
                payload.put("dayNumber", from);
                payload.put("toDayNumber", to);
                payload.put("activityCount", activitiesOn(tripId, from, from));
            }
            case DUPLICATE_DAY -> {
                if (!dated || !validDay(from, days) || days + 1 > AssistantActionService.MAX_TRIP_DAYS) {
                    return Optional.empty();
                }
                payload.put("dayNumber", from);
                payload.put("activityCount", activitiesOn(tripId, from, from));
                putDates(payload, trip.getStartDate(), trip.getEndDate().plusDays(1));
            }
            case SHIFT_DATES -> {
                LocalDate start = date(draft.getStartDate());
                if (!dated || start == null || start.equals(trip.getStartDate())
                        || Math.abs(ChronoUnit.DAYS.between(trip.getStartDate(), start)) > MAX_SHIFT_DAYS) {
                    return Optional.empty();
                }
                payload.put("startDate", start.toString());
                putDates(payload, start, start.plusDays(days - 1L));
            }
            case EDIT_TRIP, EDIT_ACTIVITY, NEW_ACTIVITY, ADD_EXPENSE, EDIT_EXPENSE, REMOVE_EXPENSE, ADD_NOTE,
                 ADD_GUEST -> {
                if (!tripEdits.build(action, trip, turn.getUserId(), lastDay, draft, payload)) return Optional.empty();
            }
            case PLAN_DAYS -> {
                if (!tripPlans.buildPlanDays(trip, draft.getPlan(), payload)) return Optional.empty();
            }
            case OPTIMIZE_PLAN -> {
                // The changes come from the optimiser, never from the draft: the draft only says what to
                // keep and whether to fit the wish list in. The asker pays for the card.
                if (optimizations == null || !optimizations.available(turn.getUserId())
                        || !optimizations.canPay(turn.getUserId())
                        || !optimizations.build(trip, from, AssistantTripOptimizations.options(draft.getChanges()), payload)) {
                    return Optional.empty();
                }
            }
            case NEW_TRIP -> {
                return Optional.empty();
            }
        }
        if (AssistantProposalAction.NUMBERS_DAYS.contains(action) && trip.getStartDate() != null) {
            payload.put("baseStartDate", trip.getStartDate().toString());
        }
        boolean timed = action == AssistantProposalAction.ADD || action == AssistantProposalAction.MOVE
                || action == AssistantProposalAction.UPDATE_TIME || action == AssistantProposalAction.REPLACE;
        if (timed && draft.getStartTime() != null) payload.put("startTime", draft.getStartTime());
        if (timed && draft.getEndTime() != null && draft.getStartTime() != null
                && time(draft.getEndTime()).isAfter(time(draft.getStartTime()))) {
            payload.put("endTime", draft.getEndTime());
        }
        return Optional.of(proposal(turn, tripId, action, payload, draft.getSummary()));
    }

    private AssistantProposal proposal(AssistantTurn turn, UUID tripId, AssistantProposalAction action,
                                       Map<String, Object> payload, String rawSummary) {
        String summary = rawSummary == null ? null : rawSummary.trim();
        return AssistantProposal.builder()
                .id(UUID.randomUUID())
                .conversationId(turn.getConversationId())
                .turnId(turn.getId())
                .tripId(tripId)
                .requestedBy(turn.getUserId())
                .action(action.name())
                .payload(json(payload))
                .summary(summary == null || summary.isEmpty() ? null : summary)
                .status(AssistantProposalStatus.PENDING.name())
                .createdAt(LocalDateTime.now())
                .build();
    }

    private Place activePlace(String rawId) {
        UUID placeId = uuid(rawId);
        if (placeId == null) return null;
        return places.findById(placeId)
                .filter(p -> p.getVisibilityStatus() == null || p.getVisibilityStatus() == PlaceVisibilityStatus.ACTIVE)
                .orElse(null);
    }

    private int activitiesOn(UUID tripId, int fromDay, int toDay) {
        int count = 0;
        for (Activity activity : activities.findByTripId(tripId)) {
            Integer day = activity.getDayNumber();
            if (day != null && day >= fromDay && day <= toDay) count++;
        }
        return count;
    }

    private Optional<Activity> activityOfTrip(UUID tripId, UUID activityId) {
        if (activityId == null) return Optional.empty();
        return activities.findById(activityId).filter(a -> tripId.equals(a.getTripId()));
    }

    private static void putActivity(Map<String, Object> payload, Activity activity) {
        payload.put("activityId", activity.getId().toString());
        payload.put("activityName", activity.getName());
        payload.put("dayNumber", activity.getDayNumber());
    }

    private static void putPlace(Map<String, Object> payload, Place place, String category) {
        payload.put("placeId", place.getId().toString());
        payload.put("placeName", place.getTitle());
        payload.put("category", category(category, place));
    }

    /**
     * The draft's map place, for an ADD or REPLACE that names no catalogue place; null otherwise or
     * when it is out of bounds (its text was filtered when the answer arrived).
     */
    private static AssistantMapPlace mapPlace(AssistantReplyRequest.ProposalDraft draft) {
        if (draft.getPlaceId() != null && !draft.getPlaceId().isBlank()) return null;
        return AssistantMapPlace.of(draft.getMapPlace(), AssistantMapPlace::trimmed).orElse(null);
    }

    /** A map place has no group to guess from; the default is the one NEW_ACTIVITY uses. */
    private static void putMapPlace(Map<String, Object> payload, AssistantMapPlace place, String category) {
        place.putInto(payload);
        String requested = category == null ? null : category.trim().toLowerCase(Locale.ROOT);
        payload.put("category", requested != null && CATEGORY.matcher(requested).matches() ? requested : "attraction");
    }

    private static void putDates(Map<String, Object> payload, LocalDate start, LocalDate end) {
        payload.put("newStartDate", start.toString());
        payload.put("newEndDate", end.toString());
    }

    private static boolean validDay(Integer day, int days) {
        return day != null && day >= 1 && day <= days;
    }

    /** The app's activity categories are lower-case words; the place's group gives the default. */
    private static String category(String requested, Place place) {
        if (requested != null && CATEGORY.matcher(requested.trim().toLowerCase(Locale.ROOT)).matches()) {
            return requested.trim().toLowerCase(Locale.ROOT);
        }
        if (place.getPlaceGroup() == PlaceGroup.ACCOMMODATION) return "hotel";
        return place.getPlaceGroup() == PlaceGroup.FOOD_AND_DRINK ? "restaurant" : "attraction";
    }

    /**
     * The card as the reader sees it: catalogue names (a plan's stops, the place of an ADD or
     * REPLACE) in the reader's app language ({@link AcceptLanguageFilter}); the stored payload
     * keeps the titles that applying copies.
     */
    AssistantProposalResponse response(AssistantProposal proposal) {
        Map<String, Object> payload = payload(proposal);
        String language = AcceptLanguageFilter.currentCode();
        AssistantTripPlanResponse plan = isPlan(proposal) ? tripPlans.view(payload.get("plan")) : null;
        tripPlans.localize(plan, language);
        UUID placeId = uuid(payload.get("placeId"));
        String placeName = text(payload.get("placeName"));
        if (placeId != null && placeName != null) {
            String localized = AssistantPlaceNames.localized(places, List.of(placeId), language).get(placeId);
            if (localized != null) placeName = localized;
        }
        return AssistantProposalResponse.builder()
                .id(proposal.getId())
                .conversationId(proposal.getConversationId())
                .tripId(proposal.getTripId())
                .action(proposal.getAction())
                .status(proposal.getStatus())
                .summary(proposal.getSummary())
                .dayNumber(integer(payload.get("dayNumber")))
                .toDayNumber(integer(payload.get("toDayNumber")))
                .startTime(text(payload.get("startTime")))
                .endTime(text(payload.get("endTime")))
                .placeId(uuid(payload.get("placeId")))
                .placeName(placeName)
                .activityId(uuid(payload.get("activityId")))
                .activityName(text(payload.get("activityName")))
                .category(text(payload.get("category")))
                .days(integer(payload.get("days")))
                .activityCount(integer(payload.get("activityCount")))
                .newStartDate(date(text(payload.get("newStartDate"))))
                .newEndDate(date(text(payload.get("newEndDate"))))
                .expenseId(uuid(payload.get("expenseId")))
                .expenseName(text(payload.get("expenseName")))
                .lines(lines(payload.get("lines")))
                .plan(plan)
                .changes(isOptimization(proposal) ? AssistantTripOptimizations.view(payload) : null)
                .kmBefore(isOptimization(proposal) ? number(payload.get("kmBefore")) : null)
                .kmAfter(isOptimization(proposal) ? number(payload.get("kmAfter")) : null)
                .undoAvailable(isOptimization(proposal)
                        && AssistantProposalStatus.APPLIED.name().equals(proposal.getStatus())
                        && AssistantTripOptimizations.undoWindowOpen(proposal.getResolvedAt()))
                .resolvedByUserId(proposal.getResolvedBy())
                .resolvedByName(proposal.getResolvedByName())
                .resolvedAt(proposal.getResolvedAt())
                .resultActivityId(proposal.getResultActivityId())
                .failureReason(proposal.getFailureReason())
                .build();
    }

    private static boolean isOptimization(AssistantProposal proposal) {
        return AssistantProposalAction.OPTIMIZE_PLAN.name().equals(proposal.getAction());
    }

    private static Double number(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        return null;
    }

    private static boolean isPlan(AssistantProposal proposal) {
        return AssistantProposalAction.NEW_TRIP.name().equals(proposal.getAction())
                || AssistantProposalAction.PLAN_DAYS.name().equals(proposal.getAction());
    }

    private void broadcastAfterCommit(UUID conversationId, UUID actorId, AssistantProposalResponse response) {
        Map<String, Object> data = objectMapper.convertValue(response, new TypeReference<Map<String, Object>>() {
        });
        Runnable send = () -> webSocketService.broadcastToConversation(conversationId, EVENT_PROPOSAL_UPDATED, data, actorId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    /** The card's field-by-field lines: field, from, to and (for money) currency, all as text. */
    private static List<Map<String, String>> lines(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) return null;
        List<Map<String, String>> out = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) continue;
            Map<String, String> line = new LinkedHashMap<>();
            map.forEach((key, value) -> {
                if (key != null && value != null) line.put(key.toString(), value.toString());
            });
            out.add(line);
        }
        return out;
    }

    private Map<String, Object> payload(AssistantProposal proposal) {
        try {
            return proposal.getPayload() == null ? Map.of()
                    : objectMapper.readValue(proposal.getPayload(), new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static UUID uuid(Object value) {
        if (value == null) return null;
        try {
            return UUID.fromString(value.toString().trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Integer integer(Object value) {
        if (value instanceof Number number) return number.intValue();
        if (value == null) return null;
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The map place's id when Mapbox found it: the only map id an activity keeps. */
    private static String mapboxId(Map<String, Object> payload) {
        return AssistantMapPlace.MAPBOX.equals(text(payload.get("mapProvider"))) ? text(payload.get("mapPlaceId")) : null;
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) return null;
        try {
            return new BigDecimal(value.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalTime time(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        try {
            return LocalTime.parse(value.toString().trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static LocalDate date(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private BusinessException notFound() {
        return new BusinessException(ErrorConstant.NOT_FOUND, "Proposal not found");
    }
}
