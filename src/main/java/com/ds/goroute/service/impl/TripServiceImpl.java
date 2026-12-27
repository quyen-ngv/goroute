package com.ds.goroute.service.impl;

import com.ds.goroute.dto.FeedPlaceKind;
import com.ds.goroute.dto.FeedTripRules;
import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.ExpenseSplitCount;
import com.ds.goroute.dto.PublicTripSearchCriteria;
import com.ds.goroute.dto.request.CloneTripRequest;
import com.ds.goroute.dto.request.CreateTripRequest;
import com.ds.goroute.dto.request.InviteMemberRequest;
import com.ds.goroute.dto.request.LinkGuestRequest;
import com.ds.goroute.dto.request.TripDestinationRequest;
import com.ds.goroute.dto.request.UpdateTripRequest;
import com.ds.goroute.dto.response.*;
import com.ds.goroute.entity.*;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.*;
import com.ds.goroute.service.ExpenseService;
import com.ds.goroute.service.ExchangeRateService;
import com.ds.goroute.service.ImageStorageCleanupService;
import com.ds.goroute.service.LocationImageService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.UserCheckinService;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.TripService;
import com.ds.goroute.service.AiCreditService;
import com.ds.goroute.service.StarService;
import com.ds.goroute.type.TripCreationCharge;
import com.ds.goroute.service.notification.NotificationHelper;
import com.ds.goroute.service.notification.SocialNotificationService;
import com.ds.goroute.service.trip.PublicTripRankingCache;
import com.ds.goroute.type.*;
import com.ds.goroute.utils.JsonUtils;
import com.ds.goroute.utils.MediaAssetResponseMapper;
import com.ds.goroute.utils.MemoryImageUrlNormalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class TripServiceImpl implements TripService {
    /** Page cap for the Friends tab: every trip card costs several queries to assemble. */
    private static final int MAX_FOLLOWING_TRIPS_PAGE_SIZE = 50;
    /** Page cap for public trip search, matching the controller's @Max. */
    private static final int MAX_PUBLIC_TRIP_SEARCH_PAGE_SIZE = 50;
    /**
     * Memory photos a search or Friends-tab card carries. The card shows a strip of a few;
     * the trip detail loads the whole gallery, and totalMemoryCount says how many exist.
     */
    static final int CARD_MEMORY_PREVIEW_LIMIT = 6;

    private final StarService starService;
    private final AiCreditService aiCreditService;
    /** Field-injected and optional so the hand-built service in unit tests keeps its constructor. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.service.TripPreferenceService tripPreferenceService;
    /** Optional for the same reason; without it every search page is ranked by the database. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PublicTripRankingCache publicTripRankingCache;
    /** Optional for the same reason; without it a taken-down trip is treated as live. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.service.ContentModerationService contentModerationService;

    // Feed signals (V245). Optional like the two above, so the unit tests that build this
    // service by hand keep compiling; without them nothing is hidden and nothing reads seen.
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.service.FeedFeedbackService feedFeedbackService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.service.FeedImpressionService feedImpressionService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.service.UserBlockService userBlockService;

    /**
     * The activities-per-day rule of every public trip list (FEED config). Optional like the
     * ones above; without it no list filters on activities.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.service.trip.FeedTripRulesProvider feedTripRulesProvider;

    private final TripRepository tripRepository;
    private final TripAccessGuard tripAccessGuard;
    private final com.ds.goroute.service.TripChatService tripChatService;
    private final TripMemberRepository tripMemberRepository;
    private final UserRepository userRepository;
    private final ActivityRepository activityRepository;
    private final ExpenseRepository expenseRepository;
    private final ExpenseSplitRepository expenseSplitRepository;
    private final CheckinRepository checkinRepository;
    private final TripNoteRepository tripNoteRepository;
    private final NotificationHelper notificationHelper;
    private final LocationImageService locationImageService;
    private final ExpenseService expenseService;
    private final ExchangeRateService exchangeRateService;
    private final UserReviewRepository userReviewRepository;
    private final UserReviewProfileRepository userReviewProfileRepository;
    private final ReviewHelpfulVoteRepository reviewHelpfulVoteRepository;
    private final TripHelpfulVoteRepository tripHelpfulVoteRepository;
    private final PlaceScoreRepository placeScoreRepository;
    private final MediaAssetRepository mediaAssetRepository;
    private final ImageStorageCleanupService imageStorageCleanupService;
    private final TripRealtimePublisher tripRealtimePublisher;
    private final com.ds.goroute.service.TrackService trackService;
    /**
     * Field-injected so the positional constructor the tests call stays as it is; null there,
     * which deleteTrip tolerates.
     */
    @org.springframework.beans.factory.annotation.Autowired
    private com.ds.goroute.service.TripDocumentService tripDocumentService;
    /** Field-injected for the same reason; null in those tests, which removeMember tolerates. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.ds.goroute.service.TripInviteLinkService tripInviteLinkService;
    private final TripDestinationRepository tripDestinationRepository;
    private final SocialNotificationService socialNotificationService;
    private final UserCheckinService userCheckinService;
    private final Executor applicationTaskExecutor;
    private final ContentCommentRepository contentCommentRepository;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;
    /** Read only for the translated names of the places a shared trip's stops are linked to. */
    private final com.ds.goroute.repository.PlaceRepository placeRepository;
    private final com.ds.goroute.service.expense.GuestLedgerMover guestLedgerMover;

    private List<TripDestination> buildDestinationsForTrip(
            UUID tripId,
            List<TripDestinationRequest> requests,
            String fallbackDestination,
            String fallbackPlaceId,
            BigDecimal fallbackLat,
            BigDecimal fallbackLng,
            LocalDate tripStartDate,
            LocalDate tripEndDate) {
        List<TripDestination> destinations = new ArrayList<>();
        if (requests != null && !requests.isEmpty()) {
            int index = 0;
            for (TripDestinationRequest request : requests) {
                String name = firstNonBlank(request.getName(), request.getAddress(), fallbackDestination);
                if (name == null) {
                    continue;
                }
                LocalDate startDate = request.getStartDate();
                LocalDate endDate = request.getEndDate();
                if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
                    throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Destination start date must be before end date");
                }
                if ((startDate != null && (startDate.isBefore(tripStartDate) || startDate.isAfter(tripEndDate))) ||
                        (endDate != null && (endDate.isBefore(tripStartDate) || endDate.isAfter(tripEndDate)))) {
                    throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Destination date range must be inside trip date range");
                }
                destinations.add(TripDestination.builder()
                        .id(UUID.randomUUID())
                        .tripId(tripId)
                        .name(name)
                        .address(firstNonBlank(request.getAddress(), request.getName()))
                        .placeId(request.getPlaceId())
                        .lat(request.getLat())
                        .lng(request.getLng())
                        .orderIndex(request.getOrderIndex() != null ? request.getOrderIndex() : index)
                        .startDate(startDate)
                        .endDate(endDate)
                        .isPrimary(destinations.isEmpty() || Boolean.TRUE.equals(request.getIsPrimary()))
                        .build());
                index++;
            }
        }

        if (destinations.isEmpty() && firstNonBlank(fallbackDestination) != null) {
            destinations.add(TripDestination.builder()
                    .id(UUID.randomUUID())
                    .tripId(tripId)
                    .name(fallbackDestination)
                    .address(fallbackDestination)
                    .placeId(fallbackPlaceId)
                    .lat(fallbackLat)
                    .lng(fallbackLng)
                    .orderIndex(0)
                    .startDate(tripStartDate)
                    .endDate(tripEndDate)
                    .isPrimary(true)
                    .build());
        }

        destinations.sort(Comparator.comparing(
                TripDestination::getOrderIndex,
                Comparator.nullsLast(Integer::compareTo)
        ));
        if (!destinations.isEmpty()) {
            for (int i = 0; i < destinations.size(); i++) {
                destinations.get(i).setOrderIndex(i);
                destinations.get(i).setIsPrimary(i == 0);
            }
        }
        return destinations;
    }

    private List<TripDestination> cloneDestinationsForTrip(
            Trip originalTrip,
            UUID newTripId,
            LocalDate newStartDate,
            LocalDate newEndDate) {
        List<TripDestination> originals = tripDestinationRepository.findByTripId(originalTrip.getId());
        if (originals.isEmpty()) {
            originals = buildDestinationsForTrip(
                    originalTrip.getId(),
                    null,
                    originalTrip.getDestination(),
                    originalTrip.getDestinationPlaceId(),
                    originalTrip.getDestinationLat(),
                    originalTrip.getDestinationLng(),
                    originalTrip.getStartDate(),
                    originalTrip.getEndDate()
            );
        }

        List<TripDestination> cloned = new ArrayList<>();
        for (TripDestination original : originals) {
            cloned.add(TripDestination.builder()
                    .id(UUID.randomUUID())
                    .tripId(newTripId)
                    .name(original.getName())
                    .address(original.getAddress())
                    .placeId(original.getPlaceId())
                    .lat(original.getLat())
                    .lng(original.getLng())
                    .orderIndex(original.getOrderIndex())
                    .startDate(newStartDate)
                    .endDate(newEndDate)
                    .isPrimary(Boolean.TRUE.equals(original.getIsPrimary()))
                    .build());
        }
        return cloned;
    }

    private List<TripDestinationResponse> destinationResponses(Trip trip) {
        return destinationResponses(trip, tripDestinationRepository.findByTripId(trip.getId()));
    }

    /** As {@link #destinationResponses(Trip)}, for destinations already loaded in a batch. */
    private List<TripDestinationResponse> destinationResponses(Trip trip, List<TripDestination> destinations) {
        if (destinations == null || destinations.isEmpty()) {
            destinations = buildDestinationsForTrip(
                    trip.getId(),
                    null,
                    trip.getDestination(),
                    trip.getDestinationPlaceId(),
                    trip.getDestinationLat(),
                    trip.getDestinationLng(),
                    trip.getStartDate(),
                    trip.getEndDate()
            );
        }
        return destinations.stream()
                .sorted(Comparator.comparing(TripDestination::getOrderIndex, Comparator.nullsLast(Integer::compareTo)))
                .map(this::mapToTripDestinationResponse)
                .toList();
    }

    private TripDestinationResponse mapToTripDestinationResponse(TripDestination destination) {
        return TripDestinationResponse.builder()
                .id(destination.getId())
                .name(destination.getName())
                .address(destination.getAddress())
                .placeId(destination.getPlaceId())
                .lat(destination.getLat())
                .lng(destination.getLng())
                .orderIndex(destination.getOrderIndex())
                .startDate(destination.getStartDate())
                .endDate(destination.getEndDate())
                .isPrimary(destination.getIsPrimary())
                .coverageRadiusKm(locationImageService.findCoverageRadiusKm(
                        destination.getLocationImageId(), destination.getLat(), destination.getLng(),
                        Arrays.asList(destination.getAddress(), destination.getName())).orElse(null))
                .build();
    }

    /** The trip-level counterpart of a destination's coverage radius, from its main destination. */
    private BigDecimal tripCoverageRadiusKm(Trip trip) {
        return locationImageService.findCoverageRadiusKm(
                trip.getLocationImageId(), trip.getDestinationLat(), trip.getDestinationLng(),
                Arrays.asList(trip.getDestination())).orElse(null);
    }

    private String routeSummary(List<TripDestinationResponse> destinations) {
        if (destinations == null || destinations.isEmpty()) {
            return null;
        }
        return destinations.stream()
                .map(TripDestinationResponse::getName)
                .filter(name -> name != null && !name.isBlank())
                .collect(Collectors.joining(" → "));
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    @Override
    @Transactional
    public TripResponse createTrip(CreateTripRequest request, UUID userId) {
        return createTrip(request, userId, TripCreationCharge.REQUIRE_BALANCE);
    }

    @Override
    @Transactional
    public TripResponse createTrip(CreateTripRequest request, UUID userId, TripCreationCharge charge) {
        // Validate dates
        if (request.getStartDate().isAfter(request.getEndDate())) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Start date must be before end date");
        }
        UUID tripId = UUID.randomUUID();
        // Charged first, so a refused creation does no other work; a failure later rolls it back.
        aiCreditService.chargeTripCreation(userId, tripId, charge);

        List<TripDestination> destinations = buildDestinationsForTrip(
                null,
                request.getDestinations(),
                request.getDestination(),
                request.getDestinationPlaceId(),
                request.getDestinationLat(),
                request.getDestinationLng(),
                request.getStartDate(),
                request.getEndDate()
        );
        TripDestination primaryDestination = destinations.isEmpty() ? null : destinations.get(0);
        String destinationName = primaryDestination != null ? primaryDestination.getName() : request.getDestination();
        String destinationAddress = primaryDestination != null ? primaryDestination.getAddress() : request.getDestination();
        String destinationPlaceId = primaryDestination != null ? primaryDestination.getPlaceId() : request.getDestinationPlaceId();
        BigDecimal destinationLat = primaryDestination != null ? primaryDestination.getLat() : request.getDestinationLat();
        BigDecimal destinationLng = primaryDestination != null ? primaryDestination.getLng() : request.getDestinationLng();

        // Auto set cover image based on primary destination
        String coverImage = locationImageService.getImageForDestination(destinationAddress);

        Trip trip = Trip.builder()
                .id(tripId)
                .name(request.getName())
                .coverImageUrl(coverImage)
                .destination(destinationAddress != null ? destinationAddress : destinationName)
                .destinationPlaceId(destinationPlaceId)
                .destinationLat(destinationLat)
                .destinationLng(destinationLng)
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .budget(request.getBudget())
                .currency(request.getCurrency() != null ? request.getCurrency() : "VND")
                .status(TripStatus.PLANNING)
                .visibility(TripVisibility.PRIVATE)
                .shareCode(generateShareCode())
                .ownerId(userId)
                .shareExpenses(false)
                .shareNotes(true)
                .isDeleted(false)
                .build();

        tripRepository.insert(trip);
        destinations.forEach(destination -> destination.setTripId(trip.getId()));
        destinations.forEach(tripDestinationRepository::insert);
        if (tripPreferenceService != null) {
            tripPreferenceService.save(trip.getId(), request.getPreferences(), TripPreference.SOURCE_MANUAL);
        }

        // Add owner as member
        TripMember owner = TripMember.builder()
                .id(UUID.randomUUID())
                .tripId(trip.getId())
                .userId(userId)
                .role(MemberRole.OWNER)
                .status(MemberStatus.ACCEPTED)
                .joinedAt(LocalDateTime.now())
                .build();
        tripMemberRepository.insert(owner);

        tripChatService.onTripCreated(trip.getId());
        log.info("Trip created: {} by user: {}", trip.getId(), userId);
        return mapToTripResponse(trip, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TripResponse> getTrips(UUID userId, String status) {
        List<Trip> trips = tripRepository.findByUserId(userId);

        // Filter by status if provided
        if (status != null && !status.isEmpty() && !status.equalsIgnoreCase("all")) {
            final String statusFilter = status;
            trips = trips.stream()
                    .filter(t -> t.getStatus().toString().equalsIgnoreCase(statusFilter))
                    .collect(Collectors.toList());
        }

        // Every trip here is one the caller owns or is an accepted member of, so each thread is
        // readable and its count is the one the comments endpoint would give.
        Map<UUID, Integer> commentCounts = tripCommentCounts(trips);
        TripListData listData = loadTripListData(trips, userId);
        return trips.stream()
                .map(t -> {
                    TripResponse response = mapToTripResponse(t, userId, listData);
                    response.setCommentCount(commentCounts.getOrDefault(t.getId(), 0));
                    return response;
                })
                .collect(Collectors.toList());
    }

    /**
     * Active comment count per trip, in one grouped query for the whole list, as
     * GET /content-comments/count would answer it. Callers pass only trips whose thread the
     * viewer can read (public, or the viewer is an accepted member); a deleted trip counts 0
     * and a taken-down one is zeroed by the query.
     */
    private Map<UUID, Integer> tripCommentCounts(List<Trip> trips) {
        List<UUID> ids = trips.stream()
                .filter(trip -> !Boolean.TRUE.equals(trip.getIsDeleted()))
                .map(Trip::getId)
                .toList();
        return ids.isEmpty() ? Map.of() : contentCommentRepository.countActiveByTargets(ModeratedContentType.TRIP, ids);
    }

    @Override
    @Transactional(readOnly = true)
    public TripDetailResponse getTripDetail(UUID tripId, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        // Trip detail is available only to the owner or an ACCEPTED member.
        var member = tripMemberRepository.findByTripIdAndUserId(tripId, userId);
        boolean isOwner = trip.getOwnerId().equals(userId);
        boolean isAcceptedMember = member
                .map(TripMember::getStatus)
                .filter(MemberStatus.ACCEPTED::equals)
                .isPresent();
        if (!isOwner && !isAcceptedMember) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Access denied");
        }
        // Without it the app treats a trip it opened by id (not yet in its own list, e.g. just
        // after accepting an invite) as a read-only public trip.
        String userRole = isOwner || member.get().getRole() == MemberRole.OWNER
                ? MemberRole.OWNER.name()
                : member.get().getRole().name();

        List<TripMember> members = tripMemberRepository.findByTripId(tripId);
        List<TripMemberResponse> memberResponses = members.stream()
                .map(this::mapToTripMemberResponse)
                .collect(Collectors.toList());

        User owner = userRepository.findById(trip.getOwnerId())
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Owner not found"));
        UserResponse ownerResponse = mapToUserResponse(owner);

        TripStatsResponse stats = calculateTripStats(tripId);

        // Auto fill cover image if not set
        String coverImageUrl = trip.getCoverImageUrl();
        if (coverImageUrl == null || coverImageUrl.isEmpty()) {
            coverImageUrl = locationImageService.getImageForDestination(trip.getDestination());
        }

        List<TripDestinationResponse> destinationResponses = destinationResponses(trip);

        return TripDetailResponse.builder()
                .id(trip.getId())
                .name(trip.getName())
                .coverImageUrl(coverImageUrl)
                .destination(trip.getDestination())
                .lat(trip.getDestinationLat())
                .lng(trip.getDestinationLng())
                .coverageRadiusKm(tripCoverageRadiusKm(trip))
                .destinations(destinationResponses)
                .routeSummary(routeSummary(destinationResponses))
                .startDate(trip.getStartDate())
                .endDate(trip.getEndDate())
                .status(trip.getStatus().toString())
                .budget(trip.getBudget())
                .currency(trip.getCurrency())
                .visibility(trip.getVisibility().toString())
                .shareCode(trip.getShareCode())
                .shareExpenses(trip.getShareExpenses())
                .shareNotes(trip.getShareNotes())
                .description(trip.getDescription())
                .startingPointName(trip.getStartingPointName())
                .startingPointAddress(trip.getStartingPointAddress())
                .startingPointLat(trip.getStartingPointLat())
                .startingPointLng(trip.getStartingPointLng())
                .startingPointTime(trip.getStartingPointTime())
                .owner(ownerResponse)
                .members(memberResponses)
                .stats(stats)
                .userRole(userRole)
                .build();
    }

    @Override
    @Transactional
    public TripResponse updateTrip(UUID tripId, UpdateTripRequest request, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));
        // Visibility, destinations or the cover may change what public search ranks.
        invalidatePublicTripRankingAfterCommit();

        // The owner or an accepted EDITOR. A VIEWER sees the trip and cannot rename or re-date it.
        tripAccessGuard.requireEditAccess(tripId, userId);
        Trip before = new Trip();
        BeanUtils.copyProperties(trip, before);

        if (request.getName() != null) trip.setName(request.getName());
        if (request.getCoverImageUrl() != null) trip.setCoverImageUrl(request.getCoverImageUrl());
        if (request.getDestination() != null) trip.setDestination(request.getDestination());
        if (request.getDestinationLat() != null) trip.setDestinationLat(request.getDestinationLat());
        if (request.getDestinationLng() != null) trip.setDestinationLng(request.getDestinationLng());
        if (request.getDestinations() != null) {
            List<TripDestination> destinations = buildDestinationsForTrip(
                    tripId,
                    request.getDestinations(),
                    trip.getDestination(),
                    trip.getDestinationPlaceId(),
                    trip.getDestinationLat(),
                    trip.getDestinationLng(),
                    trip.getStartDate(),
                    trip.getEndDate()
            );
            tripDestinationRepository.replaceForTrip(tripId, destinations);
            if (!destinations.isEmpty()) {
                TripDestination primary = destinations.get(0);
                trip.setDestination(primary.getAddress() != null ? primary.getAddress() : primary.getName());
                trip.setDestinationPlaceId(primary.getPlaceId());
                trip.setDestinationLat(primary.getLat());
                trip.setDestinationLng(primary.getLng());
            }
        }
        if (request.getStartDate() != null) trip.setStartDate(request.getStartDate());
        if (request.getEndDate() != null) trip.setEndDate(request.getEndDate());
        if (request.getBudget() != null) trip.setBudget(request.getBudget());
        boolean tripCurrencyChanged = false;
        if (request.getCurrency() != null) {
            String currentCurrency = trip.getCurrency() != null ? trip.getCurrency() : "VND";
            tripCurrencyChanged = !request.getCurrency().equalsIgnoreCase(currentCurrency);
            if (tripCurrencyChanged && request.getBudget() == null && trip.getBudget() != null) {
                trip.setBudget(exchangeRateService.convert(
                        trip.getBudget(), currentCurrency, request.getCurrency()));
            }
            trip.setCurrency(request.getCurrency());
        }
        if (request.getStatus() != null) trip.setStatus(TripStatus.valueOf(request.getStatus()));
        TripVisibility previousVisibility = trip.getVisibility();
        if (request.getVisibility() != null) {
            TripVisibility nextVisibility = TripVisibility.valueOf(request.getVisibility());
            trip.setVisibility(nextVisibility);
            if (nextVisibility == TripVisibility.PUBLIC && previousVisibility != TripVisibility.PUBLIC) {
                trip.setPublicSharedAt(LocalDateTime.now());
            }
        }
        if (request.getShareExpenses() != null) trip.setShareExpenses(request.getShareExpenses());
        if (request.getShareNotes() != null) trip.setShareNotes(request.getShareNotes());
        if (request.getDescription() != null) trip.setDescription(request.getDescription());

        // Update starting point
        if (request.getStartingPointName() != null) trip.setStartingPointName(request.getStartingPointName());
        if (request.getStartingPointAddress() != null) trip.setStartingPointAddress(request.getStartingPointAddress());
        if (request.getStartingPointLat() != null) trip.setStartingPointLat(request.getStartingPointLat());
        if (request.getStartingPointLng() != null) trip.setStartingPointLng(request.getStartingPointLng());
        if (request.getStartingPointTime() != null) trip.setStartingPointTime(request.getStartingPointTime());

        tripRepository.updateById(trip);
        log.info("Trip updated: {}", tripId);

        if (trip.getVisibility() == TripVisibility.PUBLIC && previousVisibility != TripVisibility.PUBLIC) {
            eventPublisher.publishEvent(new com.ds.goroute.event.TripSharedPublicEvent(tripId, trip.getOwnerId()));
        }

        if (tripCurrencyChanged) {
            expenseService.recalculateForTripCurrency(tripId);
        }

        notificationHelper.emitTripUpdated(trip, userId);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.TRIP_UPDATED, tripId, tripId, userId,
                Map.of("fields", changedTripFields(before, trip, request.getDestinations() != null)));

        return mapToTripResponse(trip, userId);
    }

    @Override
    @Transactional
    public void deleteTrip(UUID tripId, UUID userId, boolean deleteChat) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));
        invalidatePublicTripRankingAfterCommit();

        if (!trip.getOwnerId().equals(userId)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only owner can delete trip");
        }

        imageStorageCleanupService.deleteImagesForEntityRecord("TRIP", tripId);

        // Read before the delete. Once the trip is soft-deleted the socket's per-message check
        // drops trip.deleted for every subscriber, so each member (the owner's other devices
        // included) is told on their own topic instead; the trip-topic event stays for any
        // client that still reads it.
        List<UUID> affectedUserIds = usersWhoCanSeeTrip(trip);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.TRIP_DELETED, tripId, tripId, userId);
        tripRealtimePublisher.publishAccessRevokedAfterCommit(
                tripId, affectedUserIds, TripAccessRevokedReason.DELETED);

        tripRepository.deleteById(tripId);
        tripChatService.onTripDeleted(tripId, deleteChat);
        // Routes recorded in a deleted trip have nothing left to belong to (TR-24).
        trackService.onTripDeleted(tripId);
        // Tickets, visas and ID copies go with the trip, files included (E02-S09).
        if (tripDocumentService != null) tripDocumentService.onTripDeleted(tripId);
        log.info("Trip deleted: {}", tripId);

        notificationHelper.emitTripDeleted(trip, userId);
    }

    @Override
    @Transactional
    public TripMemberResponse inviteMember(UUID tripId, InviteMemberRequest request, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        if (!trip.getOwnerId().equals(userId)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only owner can invite members");
        }

        TripMember member;
        boolean memberAlreadyPersisted = false;

        // Check if adding guest member
        if (Boolean.TRUE.equals(request.getIsGuest())) {
            // Validate guest name
            if (request.getGuestName() == null || request.getGuestName().trim().isEmpty()) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Guest name is required");
            }

            // Create guest member
            member = TripMember.builder()
                    .id(UUID.randomUUID())
                    .tripId(tripId)
                    .userId(null) // Guest khÃ´ng cÃ³ userId
                    .role(MemberRole.valueOf(request.getRole()))
                    .status(MemberStatus.ACCEPTED) // Guest auto accepted
                    .invitedBy(userId)
                    .isGuest(true)
                    .guestName(request.getGuestName()) // Treat as both username and fullName
                    .joinedAt(LocalDateTime.now())
                    .build();

            log.info("Guest member added to trip: {} - {}", tripId, request.getGuestName());
        } else {
            // Original logic for registered user
            if (request.getIdentifier() == null || request.getIdentifier().trim().isEmpty()) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Email or username is required");
            }

            User invitedUser;
            String identifier = request.getIdentifier();

            if (identifier.contains("@")) {
                invitedUser = userRepository.findByEmail(identifier)
                        .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "User not found with email: " + identifier));
            } else {
                invitedUser = userRepository.findByUsername(identifier)
                        .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "User not found with username: " + identifier));
            }

            MemberRole requestedRole = MemberRole.valueOf(request.getRole());
            var existingMember = tripMemberRepository.findByTripIdAndUserId(tripId, invitedUser.getId());
            if (existingMember.isPresent()) {
                member = existingMember.get();
                if (!isReactivatableMember(member)) {
                    throw new BusinessException(ErrorConstant.TRIP_MEMBER_ALREADY_EXISTS);
                }

                // The unique (trip_id, user_id) constraint means a declined/left row
                // must be reactivated instead of inserting a second membership row.
                member.setRole(requestedRole);
                member.setStatus(MemberStatus.PENDING);
                member.setInvitedBy(userId);
                member.setJoinedAt(null);
                member.setCreatedAt(LocalDateTime.now());
                member.setGuestName(null);
                member.setIsGuest(false);
                tripMemberRepository.updateById(member);
                memberAlreadyPersisted = true;
            } else {
                member = TripMember.builder()
                        .id(UUID.randomUUID())
                        .tripId(tripId)
                        .userId(invitedUser.getId())
                        .role(requestedRole)
                        .status(MemberStatus.PENDING)
                        .invitedBy(userId)
                        .isGuest(false)
                        .build();
            }

            log.info("Member invited to trip: {} - {}", tripId, invitedUser.getId());
        }

        if (!memberAlreadyPersisted) {
            // New members and guests are inserted here.
            tripMemberRepository.insert(member);
        }
        tripRealtimePublisher.publishAfterCommit(
                member.getStatus() == MemberStatus.ACCEPTED
                        ? TripRealtimeEventType.MEMBER_ACCEPTED
                        : TripRealtimeEventType.MEMBER_INVITED,
                tripId,
                member.getId(),
                userId);

        if (member.getUserId() != null && member.getStatus() == MemberStatus.PENDING) {
            Map<String, Object> inviteData = new HashMap<>();
            inviteData.put("actorName", notificationHelper.actorName(userId));
            inviteData.put("newMemberName", notificationHelper.actorName(member.getUserId()));
            inviteData.put("tripName", trip.getName());
            inviteData.put("deepLink", "/notifications?tab=invites");
            notificationHelper.emitGeneric(tripId, userId, NotificationType.TRIP_INVITE,
                    inviteData, List.of(member.getUserId()), null);
            notificationHelper.emitGenericToMembers(tripId, userId, NotificationType.MEMBER_INVITED,
                    inviteData, List.of(member.getUserId()));
        } else {
            notificationHelper.emitMemberAdded(member, trip, userId);
        }

        return mapToTripMemberResponse(member);
    }

    @Override
    @Transactional
    public void acceptInvite(UUID tripId, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        TripMember member = tripMemberRepository.findByTripIdAndUserId(tripId, userId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Invitation not found"));

        if (member.getStatus() != MemberStatus.PENDING) {
            throw new BusinessException(ErrorConstant.TRIP_INVITATION_NOT_PENDING);
        }
        if (member.getInvitedBy() == null) {
            throw new BusinessException(
                    ErrorConstant.FORBIDDEN_ERROR,
                    "Join requests must be accepted by the trip owner"
            );
        }

        member.setStatus(MemberStatus.ACCEPTED);
        member.setJoinedAt(LocalDateTime.now());
        tripMemberRepository.updateById(member);
        tripChatService.onMembershipChanged(tripId);
        log.info("Member accepted invite: {} - {}", tripId, userId);
        starService.grant(trip.getOwnerId(), 1, "INVITE_ACCEPTED",
                "invite:" + trip.getOwnerId() + ":" + userId,
                "Your invited traveler joined a trip");

        notificationHelper.emitMemberAccepted(member, trip, userId);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_ACCEPTED, tripId, member.getId(), userId);
    }

    @Override
    @Transactional
    public void declineInvite(UUID tripId, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));
        TripMember member = tripMemberRepository.findByTripIdAndUserId(tripId, userId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Invitation not found"));

        if (member.getStatus() != MemberStatus.PENDING) {
            throw new BusinessException(ErrorConstant.TRIP_INVITATION_NOT_PENDING);
        }

        member.setStatus(MemberStatus.DECLINED);
        tripMemberRepository.updateById(member);
        log.info("Member declined invite: {} - {}", tripId, userId);
        if (member.getInvitedBy() != null) {
            notificationHelper.emitGeneric(tripId, userId, NotificationType.TRIP_INVITE_DECLINED,
                    Map.of(
                            "memberName", notificationHelper.actorName(userId),
                            "tripName", trip.getName(),
                            "deepLink", "/trip/" + tripId + "/members"
                    ), List.of(member.getInvitedBy()), null);
        }
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_DECLINED, tripId, member.getId(), userId);
        tripRealtimePublisher.publishAccessRevokedAfterCommit(
                tripId, List.of(userId), TripAccessRevokedReason.DECLINED);
    }

    @Override
    @Transactional
    public void respondToInvitation(UUID tripId, String action, UUID userId) {
        if (action == null || action.isBlank()) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Action is required");
        }

        switch (action.trim().toLowerCase()) {
            case "accept" -> acceptInvite(tripId, userId);
            case "decline" -> declineInvite(tripId, userId);
            default -> throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Invalid action. Use accept or decline");
        }
    }

    @Override
    @Transactional
    public void removeMember(UUID tripId, UUID memberId, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        TripMember member = tripMemberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Member not found"));

        if (!member.getTripId().equals(tripId)) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Member does not belong to this trip");
        }

        boolean isOwner = trip.getOwnerId().equals(userId);
        boolean isSelfDecline = member.getUserId() != null
                && member.getUserId().equals(userId)
                && member.getStatus() == MemberStatus.PENDING;

        if (!isOwner && !isSelfDecline) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only owner can remove members");
        }

        if (member.getUserId() != null && member.getUserId().equals(trip.getOwnerId())) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Cannot remove trip owner");
        }

        if (isSelfDecline) {
            member.setStatus(MemberStatus.DECLINED);
            tripMemberRepository.updateById(member);
            log.info("Member declined invite via remove: {} - {}", tripId, userId);
            if (member.getInvitedBy() != null) {
                notificationHelper.emitGeneric(tripId, userId, NotificationType.TRIP_INVITE_DECLINED,
                        Map.of("memberName", notificationHelper.actorName(userId), "tripName", trip.getName(),
                                "deepLink", "/trip/" + tripId + "/members"),
                        List.of(member.getInvitedBy()), null);
            }
            tripRealtimePublisher.publishAfterCommit(
                    TripRealtimeEventType.MEMBER_DECLINED, tripId, memberId, userId);
            tripRealtimePublisher.publishAccessRevokedAfterCommit(
                    tripId, List.of(userId), TripAccessRevokedReason.DECLINED);
            return;
        }

        if (member.getUserId() != null && tripInviteLinkService != null) {
            tripInviteLinkService.onMemberRemoved(tripId);
        }
        if (member.getStatus() == MemberStatus.PENDING) {
            tripMemberRepository.deleteById(memberId);
            NotificationType type = member.getInvitedBy() == null
                    ? NotificationType.MEMBER_JOIN_REJECTED
                    : NotificationType.TRIP_INVITE_CANCELLED;
            if (member.getUserId() != null) {
                notificationHelper.emitGeneric(tripId, userId, type,
                        Map.of("actorName", notificationHelper.actorName(userId), "tripName", trip.getName()),
                        List.of(member.getUserId()), null);
            }
            tripRealtimePublisher.publishAfterCommit(
                    TripRealtimeEventType.MEMBER_REMOVED, tripId, memberId, userId);
            tripRealtimePublisher.publishAccessRevokedAfterCommit(
                    tripId, accountOf(member), TripAccessRevokedReason.REMOVED);
            return;
        }

        // A guest exists only as rows of this trip: deleting one still named by an expense or a
        // payment leaves a "Guest" in the balances that nobody can settle with.
        if (Boolean.TRUE.equals(member.getIsGuest()) && guestLedgerMover.isOnLedger(memberId)) {
            throw new BusinessException(ErrorConstant.TRIP_GUEST_ON_LEDGER,
                    "This guest is still on the trip's expenses or payments");
        }
        tripMemberRepository.deleteById(memberId);
        tripChatService.onMembershipChanged(tripId);
        if (member.getUserId() != null) {
            trackService.onMemberLeft(tripId, member.getUserId());
        }
        log.info("Member removed from trip: {} - {}", tripId, memberId);

        if (member.getUserId() != null) {
            notificationHelper.emitGeneric(tripId, userId, NotificationType.MEMBER_REMOVED,
                    Map.of(
                            "actorName", notificationHelper.actorName(userId),
                            "removedMemberName", notificationHelper.actorName(member.getUserId()),
                            "tripName", trip.getName(),
                            "recipientContext", "target"
                    ), List.of(member.getUserId()), null);
        }
        notificationHelper.emitGenericToMembers(tripId, userId, NotificationType.MEMBER_REMOVED,
                Map.of(
                        "actorName", notificationHelper.actorName(userId),
                        "removedMemberName", member.getUserId() != null
                                ? notificationHelper.actorName(member.getUserId()) : member.getGuestName(),
                        "tripName", trip.getName(),
                        "deepLink", "/trip/" + tripId + "/members"
                ), member.getUserId() == null ? List.of() : List.of(member.getUserId()));
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_REMOVED, tripId, memberId, userId);
        // The member.removed above is filtered away from the one person it is about.
        tripRealtimePublisher.publishAccessRevokedAfterCommit(
                tripId, accountOf(member), TripAccessRevokedReason.REMOVED);
    }

    @Override
    @Transactional
    public void updateMemberRole(UUID tripId, UUID memberId, String role, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        if (!trip.getOwnerId().equals(userId)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only owner can update member role");
        }

        TripMember member = tripMemberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Member not found"));

        if (!tripId.equals(member.getTripId())) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Member does not belong to this trip");
        }

        MemberRole newRole;
        try {
            newRole = MemberRole.valueOf(role.trim().toUpperCase());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Invalid member role");
        }
        if (newRole == MemberRole.OWNER) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Cannot assign owner role");
        }

        member.setRole(newRole);
        tripMemberRepository.updateById(member);
        log.info("Member role updated: {} - {} - {}", tripId, memberId, newRole);
        Map<String, Object> roleData = Map.of(
                "actorName", notificationHelper.actorName(userId),
                "memberName", member.getUserId() != null
                        ? notificationHelper.actorName(member.getUserId()) : member.getGuestName(),
                "role", newRole.name(),
                "tripName", trip.getName(),
                "deepLink", "/trip/" + tripId + "/members"
        );
        if (member.getUserId() != null) {
            notificationHelper.emitGeneric(tripId, userId, NotificationType.MEMBER_ROLE_UPDATED,
                    roleData, List.of(member.getUserId()), null);
        }
        notificationHelper.emitGenericToMembers(tripId, userId, NotificationType.MEMBER_ROLE_UPDATED,
                roleData, member.getUserId() == null ? List.of() : List.of(member.getUserId()));
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_ROLE_UPDATED, tripId, memberId, userId);
    }

    @Override
    @Transactional
    public void updateGuestName(UUID tripId, UUID guestMemberId, String guestName, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        if (!trip.getOwnerId().equals(userId)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only owner can update guest name");
        }

        TripMember guestMember = tripMemberRepository.findById(guestMemberId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Guest member not found"));

        if (!guestMember.getTripId().equals(tripId)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Guest member does not belong to this trip");
        }

        if (!Boolean.TRUE.equals(guestMember.getIsGuest())) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Member is not a guest");
        }

        String previousGuestName = guestMember.getGuestName();
        guestMember.setGuestName(guestName);
        tripMemberRepository.updateById(guestMember);
        log.info("Guest name updated: {} - {} - {}", tripId, guestMemberId, guestName);
        notificationHelper.emitGenericToMembers(tripId, userId, NotificationType.GUEST_UPDATED,
                Map.of(
                        "actorName", notificationHelper.actorName(userId),
                        "previousGuestName", previousGuestName,
                        "guestName", guestName,
                        "tripName", trip.getName(),
                        "deepLink", "/trip/" + tripId + "/members"
                ), null);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_GUEST_UPDATED, tripId, guestMemberId, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TripMemberResponse> getTripMembers(UUID tripId, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        // Check if user has access (must be ACCEPTED member, not LEFT)
        var member = tripMemberRepository.findByTripIdAndUserId(tripId, userId);
        boolean hasAccess = trip.getOwnerId().equals(userId) ||
                           (member.isPresent() && member.get().getStatus() == MemberStatus.ACCEPTED);

        if (!hasAccess) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Access denied");
        }

        List<TripMember> members = tripMemberRepository.findByTripId(tripId);
        return members.stream()
                .filter(m -> m.getStatus() != MemberStatus.LEFT && m.getStatus() != MemberStatus.DECLINED)
                .map(this::mapToTripMemberResponse)
                .collect(Collectors.toList());
    }

    /**
     * What the cards of a trip list need besides the trip rows, read once for the whole list. Read
     * per trip it was about eight queries each, so somebody with 50 trips cost 400 per open.
     */
    private record TripListData(
            Map<UUID, TripStatsResponse> stats,
            Map<UUID, TripMember> viewerMembership,
            Map<UUID, List<MemoryImageResponse>> memories,
            Map<UUID, List<TripDestination>> destinations,
            Map<UUID, User> owners) {
    }

    private TripListData loadTripListData(List<Trip> trips, UUID viewerId) {
        if (trips.isEmpty()) {
            return new TripListData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
        }
        List<UUID> tripIds = trips.stream().map(Trip::getId).toList();

        Map<UUID, Integer> activityCounts = activityRepository.countByTripIds(tripIds);
        Map<UUID, Integer> checkinCounts = checkinRepository.countByTripIds(tripIds);
        Map<UUID, Integer> memberCounts = tripMemberRepository.countAcceptedByTripIds(tripIds);
        Map<UUID, BigDecimal> spending = expenseRepository.sumByTripIds(tripIds);
        Map<UUID, TripStatsResponse> stats = new HashMap<>();
        for (Trip trip : trips) {
            UUID id = trip.getId();
            stats.put(id, tripStats(trip, activityCounts.getOrDefault(id, 0), checkinCounts.getOrDefault(id, 0),
                    memberCounts.getOrDefault(id, 0), spending.getOrDefault(id, BigDecimal.ZERO)));
        }

        // Owned trips need no member row: owning the trip already decides the role.
        List<UUID> notOwned = trips.stream()
                .filter(trip -> !viewerId.equals(trip.getOwnerId()))
                .map(Trip::getId)
                .toList();
        Map<UUID, TripMember> viewerMembership = notOwned.isEmpty()
                ? Map.of()
                : tripMemberRepository.findByTripIdsAndUserId(notOwned, viewerId).stream()
                        .collect(Collectors.toMap(TripMember::getTripId, member -> member,
                                (first, second) -> first));

        Map<UUID, List<MediaAsset>> assetsByTrip = mediaAssetRepository.findTripMemoriesByTripIds(tripIds);
        List<MediaAsset> allAssets = assetsByTrip.values().stream().flatMap(List::stream).toList();
        Map<UUID, User> uploaders = uploadersFor(allAssets);
        Set<UUID> activityIds = allAssets.stream()
                .map(MediaAsset::getActivityId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> activityNames = activityIds.isEmpty()
                ? Map.of()
                : activityRepository.findNamesByIds(activityIds);
        Map<UUID, List<MemoryImageResponse>> memories = new HashMap<>();
        assetsByTrip.forEach((tripId, assets) -> memories.put(tripId,
                MediaAssetResponseMapper.toImageResponses(assets, uploaders, activityNames)));

        Set<UUID> ownerIds = trips.stream()
                .map(Trip::getOwnerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, User> owners = ownerIds.isEmpty()
                ? Map.of()
                : userRepository.findByIds(ownerIds).stream()
                        .collect(Collectors.toMap(User::getId, user -> user, (first, second) -> first));

        return new TripListData(stats, viewerMembership, memories,
                tripDestinationRepository.findByTripIds(tripIds), owners);
    }

    private TripResponse mapToTripResponse(Trip trip, UUID userId) {
        return mapToTripResponse(trip, userId, null);
    }

    /**
     * @param listData what {@link #loadTripListData} read for the list this trip is part of;
     *                 {@code null} for a single trip, which is then read on its own
     */
    private TripResponse mapToTripResponse(Trip trip, UUID userId, TripListData listData) {
        UUID tripId = trip.getId();
        TripStatsResponse stats = listData != null ? listData.stats().get(tripId) : calculateTripStats(trip);

        // Auto fill cover image if not set
        String coverImageUrl = trip.getCoverImageUrl();
        if (coverImageUrl == null || coverImageUrl.isEmpty()) {
            coverImageUrl = locationImageService.getImageForDestination(trip.getDestination());
        }

        // The owner first (most important), then the member row; an OWNER member row is the
        // fallback for old data. Neither: the viewer has no role in this trip.
        String userRole = null;
        if (trip.getOwnerId() != null && trip.getOwnerId().equals(userId)) {
            userRole = "OWNER";
        } else {
            TripMember member = listData != null
                    ? listData.viewerMembership().get(tripId)
                    : tripMemberRepository.findByTripIdAndUserId(tripId, userId).orElse(null);
            if (member != null) {
                userRole = member.getRole().toString();
            }
        }

        List<MemoryImageResponse> memoryImages = listData != null
                ? listData.memories().getOrDefault(tripId, List.of())
                : getTripMemoryImages(tripId);
        List<String> memoryImageUrls = getMemoryImageUrls(memoryImages);
        List<TripDestinationResponse> destinationResponses = listData != null
                ? destinationResponses(trip, listData.destinations().get(tripId))
                : destinationResponses(trip);
        User owner;
        if (trip.getOwnerId() == null) {
            owner = null;
        } else if (listData != null) {
            owner = listData.owners().get(trip.getOwnerId());
        } else {
            owner = userRepository.findById(trip.getOwnerId()).orElse(null);
        }
        String ownerName = owner == null
                ? null
                : (owner.getFullName() != null && !owner.getFullName().isBlank()
                    ? owner.getFullName()
                    : owner.getUsername());

        return TripResponse.builder()
                .id(trip.getId())
                .name(trip.getName())
                .coverImageUrl(coverImageUrl)
                .memoryImageUrls(memoryImageUrls)
                .memoryImageUrlsV2(memoryImages)
                .destination(trip.getDestination())
                .lat(trip.getDestinationLat())
                .lng(trip.getDestinationLng())
                .coverageRadiusKm(tripCoverageRadiusKm(trip))
                .destinations(destinationResponses)
                .routeSummary(routeSummary(destinationResponses))
                .startDate(trip.getStartDate())
                .endDate(trip.getEndDate())
                .timezone(com.ds.goroute.service.time.TripTimeZones.zoneIdOf(trip))
                .status(trip.getStatus() != null ? trip.getStatus().toString() : null)
                .budget(trip.getBudget())
                .currency(trip.getCurrency())
                .visibility(trip.getVisibility() != null ? trip.getVisibility().toString() : null)
                .shareCode(trip.getShareCode())
                .shareExpenses(trip.getShareExpenses())
                .shareNotes(trip.getShareNotes())
                .description(trip.getDescription())
                .stats(stats)
                .userRole(userRole)
                .ownerId(trip.getOwnerId())
                .ownerName(ownerName)
                .ownerAvatarUrl(owner != null ? owner.getAvatarUrl() : null)
                .viewCount(trip.getViewCount())
                .copyCount(trip.getCopyCount())
                .helpfulVotes(trip.getHelpfulVotes() != null ? trip.getHelpfulVotes() : 0)
                .unhelpfulVotes(trip.getUnhelpfulVotes() != null ? trip.getUnhelpfulVotes() : 0)
                .publicSharedAt(trip.getPublicSharedAt())
                .build();
    }

    private TripMemberResponse mapToTripMemberResponse(TripMember member) {
        // Handle guest member
        if (Boolean.TRUE.equals(member.getIsGuest())) {
            return TripMemberResponse.builder()
                    .id(member.getId())
                    .user(UserResponse.builder()
                            .id(null)
                            .fullName(member.getGuestName())
                            .username(member.getGuestName()) // Use guestName as username
                            .email(null)
                            .avatarUrl(null)
                            .build())
                    .role(member.getRole().toString())
                    .status(member.getStatus().toString())
                    .invitedBy(member.getInvitedBy())
                    .joinedAt(member.getJoinedAt())
                    .isGuest(true)
                    .build();
        }

        // Handle registered user
        User user = userRepository.findById(member.getUserId())
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "User not found"));
        return TripMemberResponse.builder()
                .id(member.getId())
                .user(mapToUserResponse(user))
                .role(member.getRole().toString())
                .status(member.getStatus().toString())
                .invitedBy(member.getInvitedBy())
                .joinedAt(member.getJoinedAt())
                .isGuest(false)
                .build();
    }

    private UserResponse mapToUserResponse(User user) {
        if (user == null) return null;
        return UserResponse.builder()
                .id(user.getId())
                .fullName(user.getFullName())
                .email(user.getEmail())
                .username(user.getUsername())
                .avatarUrl(user.getAvatarUrl())
                .defaultCurrency(user.getDefaultCurrency())
                .language(user.getLanguage())
                .build();
    }

    private TripStatsResponse calculateTripStats(UUID tripId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));
        return calculateTripStats(trip);
    }

    /** Same stats for a caller that already holds the trip row, so it is not read twice. */
    private TripStatsResponse calculateTripStats(Trip trip) {
        UUID tripId = trip.getId();
        int totalItems = activityRepository.findByTripId(tripId).size();
        int checkedInItems = checkinRepository.findByTripId(tripId).size();
        int totalMembers = countAcceptedMembers(tripId);
        BigDecimal totalExpenses = expenseRepository.findByTripId(tripId).stream()
                .map(e -> e.getAmountInTripCurrency() != null ? e.getAmountInTripCurrency() : e.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return tripStats(trip, totalItems, checkedInItems, totalMembers, totalExpenses);
    }

    private static TripStatsResponse tripStats(Trip trip, int totalItems, int checkedInItems,
                                               int totalMembers, BigDecimal totalExpenses) {
        BigDecimal remainingBudget = trip.getBudget() != null ? trip.getBudget().subtract(totalExpenses) : BigDecimal.ZERO;

        return TripStatsResponse.builder()
                .totalItems(totalItems)
                .checkedInItems(checkedInItems)
                .totalMembers(totalMembers)
                .totalExpenses(totalExpenses)
                .remainingBudget(remainingBudget)
                .build();
    }

    private UUID parseActivityPlaceId(String placeId) {
        if (placeId == null || placeId.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(placeId);
        } catch (IllegalArgumentException e) {
            // Expected data, not a fault: a typed-in stop ("manual") or a map provider id.
            log.debug("Activity placeId is not a backend UUID: {}", placeId);
            return null;
        }
    }

    private List<UserReviewResponse> buildSharedTripReviews(
            UUID placeId,
            UUID ownerId,
            Set<UUID> memberUserIds,
            UUID viewerId
    ) {
        List<UserReview> reviews = userReviewRepository.findByPlaceId(placeId, 1000, 0).stream()
                .filter(review -> memberUserIds.contains(review.getUserId()))
                .sorted(sharedTripReviewComparator(ownerId))
                .collect(Collectors.toList());

        return reviews.stream()
                .map(review -> mapToSharedTripUserReviewResponse(review, viewerId))
                .collect(Collectors.toList());
    }

    private Comparator<UserReview> sharedTripReviewComparator(UUID ownerId) {
        return Comparator
                .comparingInt((UserReview review) -> review.getUserId().equals(ownerId) ? 0 : 1)
                .thenComparing(UserReview::getOverallRating, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(UserReview::getUnhelpfulVotes, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(UserReview::getHelpfulVotes, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(UserReview::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private UserReviewResponse mapToSharedTripUserReviewResponse(UserReview review, UUID viewerId) {
        User user = userRepository.findById(review.getUserId()).orElse(null);
        UserReviewProfile profile = userReviewProfileRepository.findByUserId(review.getUserId()).orElse(null);
        List<MemoryImageResponse> photoResponses = MediaAssetResponseMapper.toImageResponses(
                mediaAssetRepository.findByEntity("USER_REVIEW", review.getId()));

        Boolean hasVotedHelpful = null;
        boolean isOwnReview = false;
        if (viewerId != null) {
            isOwnReview = review.getUserId().equals(viewerId);
            ReviewHelpfulVote vote = reviewHelpfulVoteRepository.findByReviewIdAndUserId(
                    review.getId(), viewerId);
            if (vote != null) {
                hasVotedHelpful = vote.isHelpful();
            }
        }

        return UserReviewResponse.builder()
                .id(review.getId())
                .userId(review.getUserId())
                .placeId(review.getPlaceId())
                .tripId(review.getTripId())
                .userName(user != null ? user.getFullName() : "Unknown")
                .userAvatar(user != null ? user.getAvatarUrl() : null)
                .userTier(profile != null ? profile.getTier() : UserTier.NEWCOMER)
                .overallRating(review.getOverallRating())
                .foodRating(review.getFoodRating())
                .priceRating(review.getPriceRating())
                .ambianceRating(review.getAmbianceRating())
                .serviceRating(review.getServiceRating())
                .text(review.getText())
                .photos(photoResponses.isEmpty() ? null : MediaAssetResponseMapper.toUrls(photoResponses))
                .photosV2(photoResponses)
                .weight(review.getWeight() != null ? review.getWeight() : BigDecimal.ONE)
                .helpfulVotes(review.getHelpfulVotes() != null ? review.getHelpfulVotes() : 0)
                .unhelpfulVotes(review.getUnhelpfulVotes() != null ? review.getUnhelpfulVotes() : 0)
                .hasVotedHelpful(hasVotedHelpful)
                .isOwnReview(isOwnReview)
                .createdAt(review.getCreatedAt())
                .updatedAt(review.getUpdatedAt())
                .build();
    }

    private BigDecimal calculateTripAverage(List<UserReviewResponse> reviews) {
        if (reviews == null || reviews.isEmpty()) {
            return null;
        }
        BigDecimal total = reviews.stream()
                .map(UserReviewResponse::getOverallRating)
                .filter(Objects::nonNull)
                .map(BigDecimal::valueOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long count = reviews.stream()
                .map(UserReviewResponse::getOverallRating)
                .filter(Objects::nonNull)
                .count();
        if (count == 0) {
            return null;
        }
        return total.divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP);
    }

    private PlaceScoreResponse buildPlatformScore(UUID placeId) {
        return placeScoreRepository.findByPlaceId(placeId)
                .map(score -> {
                    BigDecimal displayScore = score.getTripmindScore() != null
                            ? score.getTripmindScore()
                            : score.getGoogleScore();
                    return PlaceScoreResponse.builder()
                            .placeId(placeId)
                            .tripmindScore(score.getTripmindScore())
                            .googleScore(score.getGoogleScore())
                            .reviewCount(score.getReviewCount())
                            .displayScore(displayScore != null ? displayScore.toPlainString() : null)
                            .displayLabel("Platform score")
                            .useGoogleScore(score.getTripmindScore() == null && score.getGoogleScore() != null)
                            .lastCalculatedAt(score.getLastCalculatedAt())
                            .build();
                })
                .orElse(null);
    }

    private String generateShareCode() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    @Override
    public List<TripInvitationResponse> getPendingInvitations(UUID userId) {
        List<TripMember> pendingMembers = tripMemberRepository.findPendingByUserId(userId);

        return pendingMembers.stream()
                .filter(member -> member.getInvitedBy() != null)
                .map(member -> {
                    try {
                        Trip trip = tripRepository.findById(member.getTripId())
                                .orElse(null);

                        if (trip == null) {
                            log.warn("Trip not found for pending invitation: tripId={}", member.getTripId());
                            return null;
                        }

                        User inviter = null;
                        if (member.getInvitedBy() != null) {
                            inviter = userRepository.findById(member.getInvitedBy()).orElse(null);
                        }

                        if (inviter == null) {
                            log.warn("Inviter not found for pending invitation: invitedBy={}, using placeholder", member.getInvitedBy());
                            // Create placeholder inviter
                            inviter = User.builder()
                                    .id(member.getInvitedBy())
                                    .fullName("Unknown User")
                                    .username("unknown")
                                    .build();
                        }

                        // Auto fill cover image if not set
                        String coverImageUrl = trip.getCoverImageUrl();
                        if (coverImageUrl == null || coverImageUrl.isEmpty()) {
                            coverImageUrl = locationImageService.getImageForDestination(trip.getDestination());
                        }

                        return TripInvitationResponse.builder()
                                .memberId(member.getId())
                                .tripId(trip.getId())
                                .tripName(trip.getName())
                                .coverImageUrl(coverImageUrl)
                                .destination(trip.getDestination())
                                .startDate(trip.getStartDate())
                                .endDate(trip.getEndDate())
                                .invitedBy(mapToUserResponse(inviter))
                                .role(member.getRole().toString())
                                .invitedAt(member.getCreatedAt())
                                .build();
                    } catch (Exception e) {
                        log.error("Error processing pending invitation for member: {}, error: {}", member.getId(), e.getMessage(), e);
                        return null;
                    }
                })
                .filter(Objects::nonNull) // Filter out failed invitations
                .collect(Collectors.toList());
    }

    @Override
    public List<TripAccessRequestResponse> getPendingAccessRequests(UUID userId) {
        List<TripMember> pendingMembers = tripMemberRepository.findPendingByUserId(userId);

        return pendingMembers.stream()
                .filter(member -> member.getInvitedBy() == null)
                .map(member -> {
                    try {
                        Trip trip = tripRepository.findById(member.getTripId())
                                .orElse(null);

                        if (trip == null) {
                            log.warn("Trip not found for pending access request: tripId={}", member.getTripId());
                            return null;
                        }

                        String coverImageUrl = trip.getCoverImageUrl();
                        if (coverImageUrl == null || coverImageUrl.isEmpty()) {
                            coverImageUrl = locationImageService.getImageForDestination(trip.getDestination());
                        }

                        return TripAccessRequestResponse.builder()
                                .memberId(member.getId())
                                .tripId(trip.getId())
                                .tripName(trip.getName())
                                .coverImageUrl(coverImageUrl)
                                .destination(trip.getDestination())
                                .startDate(trip.getStartDate())
                                .endDate(trip.getEndDate())
                                .role(member.getRole().toString())
                                .requestedAt(member.getCreatedAt())
                                .build();
                    } catch (Exception e) {
                        log.error("Error processing pending access request for member: {}, error: {}", member.getId(), e.getMessage(), e);
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void linkGuestToUser(UUID tripId, UUID guestMemberId, LinkGuestRequest request, UUID currentUserId) {
        // Validate guest member
        TripMember guestMember = tripMemberRepository.findById(guestMemberId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Guest member not found"));

        if (!Boolean.TRUE.equals(guestMember.getIsGuest())) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Member is not a guest");
        }

        if (!guestMember.getTripId().equals(tripId)) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Guest member does not belong to this trip");
        }

        // Validate target user exists in trip
        UUID targetUserId = request.getTargetUserId();
        TripMember targetMember = tripMemberRepository.findByTripIdAndUserId(tripId, targetUserId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Target user is not a member of this trip"));

        if (Boolean.TRUE.equals(targetMember.getIsGuest())) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Cannot link to another guest member");
        }

        // Validate current user is owner or editor. The plain member lookup used before this
        // ignored status and role, so a PENDING invitee or a VIEWER could link a guest away.
        tripAccessGuard.requireEditAccess(tripId, currentUserId);

        // Linking deletes the guest row, and the FK on paid_by_guest_member_id nulls itself out
        // while expenses.paid_by keeps the dead member id: an expense paid by nobody. So the
        // payer is moved to the target user below, the same way signup auto-link does it. That
        // move is never silent: the first call is refused with the count, the app shows it to
        // the user, and only a call carrying confirmMoveExpenses goes through.
        // Counts an expense the guest paid only part of, too: its payment moves as well.
        int paidExpenses = guestLedgerMover.countExpensesPaidBy(guestMemberId);
        if (paidExpenses > 0 && !Boolean.TRUE.equals(request.getConfirmMoveExpenses())) {
            throw new BusinessException(
                    ErrorConstant.TRIP_GUEST_HAS_EXPENSES,
                    paidExpenses + " expense(s) in this trip are recorded as paid by this guest. "
                            + "Confirm to move them to the linked account.");
        }

        List<ExpenseSplit> guestSplits = expenseSplitRepository.findByGuestMemberId(guestMemberId);
        int mergedSplits = moveGuestSplitsToUser(guestSplits, targetUserId);
        int movedExpenses = expenseRepository.reassignGuestPayerToUser(guestMemberId, targetUserId);
        // The ledger reads payer rows and settlements, not the columns above: move them too,
        // or the user would be two people in the balances.
        guestLedgerMover.moveToUser(guestMemberId, targetUserId);

        tripMemberRepository.deleteById(guestMemberId);

        tripChatService.onMembershipChanged(tripId);
        log.info("Guest member linked: trip={}, guest={} -> user={}, moved {} expense splits"
                        + " ({} merged into the user's own) and {} paid expenses",
                tripId, guestMemberId, targetUserId, guestSplits.size(), mergedSplits, movedExpenses);

        Map<String, Object> linkedData = Map.of(
                "guestName", guestMember.getGuestName(),
                "linkedUserName", notificationHelper.actorName(targetUserId),
                "tripName", notificationHelper.tripName(tripId),
                "deepLink", "/trip/" + tripId + "/members"
        );
        Map<String, Object> targetData = new HashMap<>(linkedData);
        targetData.put("recipientContext", "target");
        notificationHelper.emitGeneric(tripId, currentUserId, NotificationType.GUEST_LINKED,
                targetData, List.of(targetUserId), null);
        notificationHelper.emitGenericToMembers(tripId, currentUserId, NotificationType.GUEST_LINKED,
                linkedData, List.of(targetUserId));
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_REMOVED, tripId, guestMemberId, currentUserId);
        // The guest's splits now belong to the linked user, so balances moved. A guest row has
        // no account behind it, so nobody loses access here.
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.EXPENSE_UPDATED, tripId, null, currentUserId);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.LEDGER_UPDATED, tripId, tripId, currentUserId);
    }

    /**
     * Hands a guest's splits to a user. Where the user already has a split on the same expense,
     * the guest's amount is added to it instead, so one expense never shows the same person
     * twice. Splits are only merged when both are settled or both are not: merging a settled
     * share into an open one would ask for money already paid back. Returns how many merged.
     */
    private int moveGuestSplitsToUser(List<ExpenseSplit> guestSplits, UUID userId) {
        if (guestSplits.isEmpty()) {
            return 0;
        }
        List<UUID> expenseIds = guestSplits.stream().map(ExpenseSplit::getExpenseId).distinct().toList();
        Map<UUID, ExpenseSplit> userSplitByExpense = expenseSplitRepository.findByExpenseIds(expenseIds).stream()
                .filter(split -> userId.equals(split.getUserId()))
                .collect(Collectors.toMap(ExpenseSplit::getExpenseId, split -> split, (first, second) -> first));

        int merged = 0;
        for (ExpenseSplit guestSplit : guestSplits) {
            ExpenseSplit userSplit = userSplitByExpense.get(guestSplit.getExpenseId());
            boolean sameSettlement = userSplit != null
                    && Boolean.TRUE.equals(userSplit.getIsSettled()) == Boolean.TRUE.equals(guestSplit.getIsSettled());
            if (sameSettlement) {
                userSplit.setAmount(userSplit.getAmount().add(guestSplit.getAmount()));
                expenseSplitRepository.update(userSplit);
                // The guest share's "paid" mark now stands for part of the merged share; without
                // the new link it would outlive the expense once that is deleted.
                guestLedgerMover.relinkShare(guestSplit.getId(), userSplit.getId());
                expenseSplitRepository.delete(guestSplit.getId());
                merged++;
                continue;
            }
            guestSplit.setUserId(userId);
            guestSplit.setGuestMemberId(null);
            guestSplit.setGuestName(null);
            expenseSplitRepository.update(guestSplit);
        }
        return merged;
    }

    @Override
    @Transactional(readOnly = true)
    public PublicTripResponse getPublicTrip(UUID tripId, UUID viewerId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        if (!canViewPublicTrip(trip)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Trip is not shared");
        }
        requireNotTakenDownFor(trip, viewerId);

        // Increment view count async (don't block response)
        incrementViewCountAsync(tripId);

        // Auto fill cover image if not set
        String coverImageUrl = trip.getCoverImageUrl();
        if (coverImageUrl == null || coverImageUrl.isEmpty()) {
            coverImageUrl = locationImageService.getImageForDestination(trip.getDestination());
        }
        List<MemoryImageResponse> memoryImages = getTripMemoryImages(tripId);
        List<String> memoryImageUrls = getMemoryImageUrls(memoryImages);

        // Get activities
        List<com.ds.goroute.entity.Activity> activities = activityRepository.findByTripId(tripId);
        List<TripMember> acceptedMembers = tripMemberRepository.findByTripId(tripId).stream()
                .filter(m -> m.getStatus() == MemberStatus.ACCEPTED)
                .filter(m -> m.getUserId() != null)
                .collect(Collectors.toList());
        Set<UUID> memberUserIds = acceptedMembers.stream()
                .map(TripMember::getUserId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        memberUserIds.add(trip.getOwnerId());

        // Get expenses if shared
        Map<UUID, List<PublicExpenseResponse>> expensesByActivity = new java.util.HashMap<>();
        List<PublicExpenseResponse> tripLevelExpenses = new java.util.ArrayList<>();

        if (Boolean.TRUE.equals(trip.getShareExpenses())) {
            List<com.ds.goroute.entity.Expense> expenses = expenseRepository.findByTripId(tripId);
            Map<UUID, List<MediaAsset>> expenseAssets = mediaAssetRepository
                    .findByEntityIds("EXPENSE", expenses.stream().map(Expense::getId).toList())
                    .stream()
                    .filter(asset -> asset.getAssetRole() == null
                            || "PHOTO".equalsIgnoreCase(asset.getAssetRole()))
                    .collect(Collectors.groupingBy(MediaAsset::getEntityId));
            // One grouped count for the trip rather than one query per expense: this page is
            // reachable without signing in, so the query count is whatever a stranger asks for.
            Map<UUID, Integer> splitCounts = expenseRepository.findSplitCountsByTripId(tripId).stream()
                    .collect(Collectors.toMap(ExpenseSplitCount::getExpenseId,
                            count -> count.getSplitCount() == null ? 0 : count.getSplitCount(),
                            (first, second) -> first));
            for (com.ds.goroute.entity.Expense e : expenses) {
                int splitCount = splitCounts.getOrDefault(e.getId(), 0);
                List<MemoryImageResponse> expensePhotoResponses = MediaAssetResponseMapper.toImageResponses(
                        expenseAssets.getOrDefault(e.getId(), List.of()));
                PublicExpenseResponse expenseResponse = PublicExpenseResponse.builder()
                        .id(e.getId())
                        .amount(e.getAmount())
                        .currency(e.getCurrency())
                        .category(String.valueOf(e.getCategory()))
                        .description(e.getDescription())
                        .splitCount(splitCount)
                        .photoUrls(MediaAssetResponseMapper.toUrls(expensePhotoResponses))
                        .photoUrlsV2(expensePhotoResponses)
                        // A shared trip shows the day of the spend, not the day it was typed in.
                        .createdAt(e.getExpenseDate() != null ? e.getExpenseDate() : e.getCreatedAt())
                        .build();

                if (e.getActivityId() != null) {
                    expensesByActivity.computeIfAbsent(e.getActivityId(), k -> new java.util.ArrayList<>()).add(expenseResponse);
                } else {
                    tripLevelExpenses.add(expenseResponse);
                }
            }
        }

        // Get notes if shared
        Map<UUID, List<PublicNoteResponse>> notesByActivity = new java.util.HashMap<>();
        List<PublicNoteResponse> tripLevelNotes = new java.util.ArrayList<>();

        if (Boolean.TRUE.equals(trip.getShareNotes())) {
            List<TripNote> notes = tripNoteRepository.findByTripId(tripId);
            for (TripNote n : notes) {
                if (Boolean.FALSE.equals(n.getIsShared()) || n.getNoteType() == TripNoteType.TODO) {
                    continue;
                }
                PublicNoteResponse noteResponse = PublicNoteResponse.builder()
                        .id(n.getId())
                        .content(n.getContent())
                        .createdAt(n.getCreatedAt())
                        .build();

                if (n.getActivityId() != null) {
                    notesByActivity.computeIfAbsent(n.getActivityId(), k -> new java.util.ArrayList<>()).add(noteResponse);
                } else {
                    tripLevelNotes.add(noteResponse);
                }
            }
        }

        // Check-ins made during the trip, split into the ones that belong to a stop and the
        // ones that do not. A check-in pointing at an activity that is no longer on the trip
        // is treated as trip-level rather than dropped: the visit still happened.
        Set<UUID> activityIds = activities.stream()
                .map(com.ds.goroute.entity.Activity::getId)
                .collect(Collectors.toSet());
        Map<UUID, List<UserCheckinResponse>> checkinsByActivity = new java.util.HashMap<>();
        List<UserCheckinResponse> tripLevelCheckins = new java.util.ArrayList<>();
        for (UserCheckinResponse checkin : userCheckinService.byTrip(viewerId, tripId)) {
            if (checkin.getActivityId() != null && activityIds.contains(checkin.getActivityId())) {
                checkinsByActivity.computeIfAbsent(checkin.getActivityId(), k -> new java.util.ArrayList<>())
                        .add(checkin);
            } else {
                tripLevelCheckins.add(checkin);
            }
        }

        // The stops' places in the reader's language, one query for the trip.
        Map<UUID, List<com.ds.goroute.entity.PlaceTranslation>> placeTranslations =
                placeRepository.findTranslationsByPlaceIds(activities.stream()
                        .map(com.ds.goroute.entity.Activity::catalogPlaceId)
                        .filter(java.util.Objects::nonNull)
                        .distinct()
                        .toList());
        String language = com.ds.goroute.config.filter.AcceptLanguageFilter.currentCode();

        // Build activity responses with nested expenses and notes
        List<PublicActivityResponse> activityResponses = activities.stream()
                .map(a -> {
                    UUID placeId = parseActivityPlaceId(a.getPlaceId());
                    UUID catalogPlaceId = a.catalogPlaceId();
                    // As on the private activity: the place's name in the reader's language
                    // while the stop's name is still a name of that place.
                    String localizedName = catalogPlaceId == null ? null
                            : com.ds.goroute.service.PlaceTranslationService.localizedCopy(
                                    a.getName(), null, placeTranslations.get(catalogPlaceId), language);
                    List<MemoryImageResponse> activityMemoryImages = getActivityMemoryImages(a.getId(), a.getName());
                    List<UserReviewResponse> memberReviews = placeId != null
                            ? buildSharedTripReviews(placeId, trip.getOwnerId(), memberUserIds, viewerId)
                            : null;
                    return PublicActivityResponse.builder()
                            .id(a.getId())
                            .dayNumber(a.getDayNumber())
                            .placeId(placeId)
                            .bookingId(a.getBookingId())
                            .name(localizedName != null ? localizedName : a.getName())
                            .address(a.getAddress())
                            .lat(a.getLat())
                            .lng(a.getLng())
                            .endAddress(a.getEndAddress())
                            .endLat(a.getEndLat())
                            .endLng(a.getEndLng())
                            .transportMode(a.getTransportMode() != null ? a.getTransportMode().name() : null)
                            .startTime(a.getStartTime())
                            .endTime(a.getEndTime())
                            .category(a.getCategory())
                            .rating(a.getRating())
                            .reviewCount(memberReviews != null ? memberReviews.size() : null)
                            .photoUrl(a.getPhotoUrl())
                            .memoryImageUrls(getMemoryImageUrls(activityMemoryImages))
                            .memoryImageUrlsV2(activityMemoryImages)
                            .description(a.getDescription())
                            .platformScore(placeId != null ? buildPlatformScore(placeId) : null)
                            .tripAvgScore(calculateTripAverage(memberReviews))
                            .memberReviews(memberReviews == null || memberReviews.isEmpty() ? null : memberReviews)
                            .expenses(expensesByActivity.getOrDefault(a.getId(), null))
                            .notes(notesByActivity.getOrDefault(a.getId(), null))
                            .checkins(checkinsByActivity.getOrDefault(a.getId(), null))
                            .build();
                })
                .collect(Collectors.toList());

        // Get owner info
        User owner = userRepository.findById(trip.getOwnerId()).orElse(null);
        String ownerName = owner != null ? owner.getFullName() : null;
        String ownerAvatarUrl = owner != null ? owner.getAvatarUrl() : null;
        List<TripDestinationResponse> destinationResponses = destinationResponses(trip);

        return PublicTripResponse.builder()
                .id(trip.getId())
                .name(trip.getName())
                .coverImageUrl(coverImageUrl)
                .memoryImageUrls(memoryImageUrls)
                .memoryImageUrlsV2(memoryImages)
                .totalMemoryCount(memoryImages.size())
                .description(trip.getDescription())
                .destination(trip.getDestination())
                .lat(trip.getDestinationLat())
                .lng(trip.getDestinationLng())
                .destinations(destinationResponses)
                .routeSummary(routeSummary(destinationResponses))
                .startDate(trip.getStartDate())
                .endDate(trip.getEndDate())
                .currency(trip.getCurrency())
                .ownerId(trip.getOwnerId())
                .ownerName(ownerName)
                .ownerAvatarUrl(ownerAvatarUrl)
                .activities(activityResponses)
                .expenses(tripLevelExpenses.isEmpty() ? null : tripLevelExpenses)
                .notes(tripLevelNotes.isEmpty() ? null : tripLevelNotes)
                .checkins(tripLevelCheckins.isEmpty() ? null : tripLevelCheckins)
                .viewCount(trip.getViewCount())
                .copyCount(trip.getCopyCount())
                .helpfulVotes(trip.getHelpfulVotes() != null ? trip.getHelpfulVotes() : 0)
                .unhelpfulVotes(trip.getUnhelpfulVotes() != null ? trip.getUnhelpfulVotes() : 0)
                .hasVotedHelpful(resolveTripHasVotedHelpful(trip.getId(), viewerId))
                .commentCount(tripCommentCounts(List.of(trip)).getOrDefault(trip.getId(), 0))
                .isOwnTrip(viewerId != null && trip.getOwnerId().equals(viewerId))
                .totalMembers(countAcceptedMembers(trip.getId()))
                .totalActivities(activityResponses != null ? activityResponses.size() : 0)
                .publicSharedAt(trip.getPublicSharedAt())
                .build();
    }

    /**
     * Whether this trip may be read through the anonymous public endpoint.
     *
     * <p>PUBLIC is open to anyone and listed. SHARED is the share dialog's "Link only": anyone
     * holding the link may read it, it is just never listed or searchable -- the trip id is the
     * unguessable part. Restricting SHARED to members broke every shared link, because the
     * people a link is sent to are by definition not members yet. PRIVATE is never viewable
     * here, not even by its owner. Mirrors {@code TripAccessGuard.requirePublicView}.
     */
    boolean canViewPublicTrip(Trip trip) {
        TripVisibility visibility = trip.getVisibility() == null ? TripVisibility.PRIVATE : trip.getVisibility();
        return switch (visibility) {
            case PUBLIC, SHARED -> true;
            case PRIVATE -> false;
        };
    }

    @Override
    @Transactional
    public TripVoteResponse voteTripHelpful(UUID tripId, UUID userId, Boolean voted) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));
        ensurePublicTripVotable(trip);

        boolean becameHelpful = setTripVote(tripId, userId, true, voted);
        syncTripVoteCounts(trip);
        if (becameHelpful) {
            socialNotificationService.notifyLike(
                    trip.getOwnerId(), userId, "TRIP", tripId);
        }
        return buildTripVoteResponse(trip, userId);
    }

    @Override
    @Transactional
    public TripVoteResponse voteTripUnhelpful(UUID tripId, UUID userId, Boolean voted) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));
        ensurePublicTripVotable(trip);

        setTripVote(tripId, userId, false, voted);
        syncTripVoteCounts(trip);
        return buildTripVoteResponse(trip, userId);
    }

    /**
     * Puts the viewer's {@code helpful} vote on ({@code voted} true) or takes it off (false);
     * null flips it. The two votes are exclusive, so putting one on replaces the other, and
     * taking off a vote the viewer does not hold changes nothing. Returns whether the viewer
     * now holds a {@code helpful} vote they did not hold before.
     */
    private boolean setTripVote(UUID tripId, UUID userId, boolean helpful, Boolean voted) {
        TripHelpfulVote existingVote = tripHelpfulVoteRepository.findByTripIdAndUserId(tripId, userId);
        boolean holds = existingVote != null && existingVote.isHelpful() == helpful;
        boolean wanted = voted == null ? !holds : voted;
        if (wanted == holds) {
            return false;
        }
        if (!wanted) {
            tripHelpfulVoteRepository.delete(tripId, userId);
        } else if (existingVote != null) {
            existingVote.setHelpful(helpful);
            tripHelpfulVoteRepository.update(existingVote);
        } else {
            tripHelpfulVoteRepository.save(TripHelpfulVote.builder()
                    .tripId(tripId)
                    .userId(userId)
                    .isHelpful(helpful)
                    .createdAt(LocalDateTime.now())
                    .build());
        }
        return wanted;
    }

    private TripVoteResponse buildTripVoteResponse(Trip trip, UUID userId) {
        return TripVoteResponse.builder()
                .tripId(trip.getId())
                .helpfulVotes(trip.getHelpfulVotes() != null ? trip.getHelpfulVotes() : 0)
                .unhelpfulVotes(trip.getUnhelpfulVotes() != null ? trip.getUnhelpfulVotes() : 0)
                .hasVotedHelpful(resolveTripHasVotedHelpful(trip.getId(), userId))
                .build();
    }

    /**
     * A takedown (moderation queue or the admin public-trip console) hides the trip from
     * everyone except its owner and accepted members, who keep the trip itself.
     */
    private void requireNotTakenDownFor(Trip trip, UUID viewerId) {
        if (contentModerationService == null
                || !contentModerationService.isTakenDown(ModeratedContentType.TRIP, trip.getId())) {
            return;
        }
        boolean insider = viewerId != null && (viewerId.equals(trip.getOwnerId())
                || tripMemberRepository.findByTripIdAndUserId(trip.getId(), viewerId)
                        .filter(member -> member.getStatus() == MemberStatus.ACCEPTED)
                        .isPresent());
        if (!insider) {
            throw new BusinessException(ErrorConstant.CONTENT_TAKEN_DOWN, "This content has been removed.");
        }
    }

    private List<Trip> withoutTakenDown(List<Trip> trips) {
        if (contentModerationService == null || trips.isEmpty()) {
            return trips;
        }
        Set<UUID> takenDown = contentModerationService.takenDownIds(
                ModeratedContentType.TRIP, trips.stream().map(Trip::getId).toList());
        return takenDown.isEmpty() ? trips
                : trips.stream().filter(trip -> !takenDown.contains(trip.getId())).toList();
    }

    private void ensurePublicTripVotable(Trip trip) {
        if (trip.getVisibility() == TripVisibility.PRIVATE) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Trip is not shared");
        }
    }

    private void syncTripVoteCounts(Trip trip) {
        int helpfulCount = tripHelpfulVoteRepository.countByTripIdAndIsHelpful(trip.getId(), true);
        int unhelpfulCount = tripHelpfulVoteRepository.countByTripIdAndIsHelpful(trip.getId(), false);
        trip.setHelpfulVotes(helpfulCount);
        trip.setUnhelpfulVotes(unhelpfulCount);
        tripRepository.updateVoteCounts(trip);
    }

    private Boolean resolveTripHasVotedHelpful(UUID tripId, UUID viewerId) {
        if (viewerId == null) {
            return null;
        }
        TripHelpfulVote vote = tripHelpfulVoteRepository.findByTripIdAndUserId(tripId, viewerId);
        if (vote == null) {
            return null;
        }
        return vote.isHelpful();
    }

    @Override
    @Transactional
    public TripResponse joinTripByCode(String code, UUID userId) {
        Trip trip = tripRepository.findByShareCode(code)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found with code: " + code));

        // Check if user is already an active/pending member. A declined or left
        // membership is reusable because trip_members has a unique user/trip key.
        var existingMember = tripMemberRepository.findByTripIdAndUserId(trip.getId(), userId);
        TripMember member;
        if (existingMember.isPresent()) {
            member = existingMember.get();
            if (!isReactivatableMember(member)) {
                throw new BusinessException(ErrorConstant.TRIP_MEMBER_ALREADY_EXISTS);
            }

            // A code join is an owner approval request, not an invitation. Clear
            // invitedBy so acceptMember() can distinguish the two workflows.
            member.setRole(MemberRole.VIEWER);
            member.setStatus(MemberStatus.PENDING);
            member.setInvitedBy(null);
            member.setJoinedAt(null);
            member.setCreatedAt(LocalDateTime.now());
            member.setGuestName(null);
            member.setIsGuest(false);
            tripMemberRepository.updateById(member);
        } else {
            member = TripMember.builder()
                    .id(UUID.randomUUID())
                    .tripId(trip.getId())
                    .userId(userId)
                    .role(MemberRole.VIEWER)
                    .status(MemberStatus.PENDING)
                    .build();

            tripMemberRepository.insert(member);
        }
        tripChatService.onMembershipChanged(trip.getId());
        log.info("User joined trip by code: tripId={}, userId={}, code={}", trip.getId(), userId, code);

        notificationHelper.emitGeneric(trip.getId(), userId, NotificationType.MEMBER_JOIN_REQUESTED,
                Map.of(
                        "memberName", notificationHelper.actorName(userId),
                        "tripName", trip.getName(),
                        "deepLink", "/trip/" + trip.getId() + "/members"
                ), List.of(trip.getOwnerId()), null);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_INVITED, trip.getId(), member.getId(), userId);

        return mapToTripResponse(trip, userId);
    }

    /** The owner and every member with an account who holds or was offered the trip. */
    private List<UUID> usersWhoCanSeeTrip(Trip trip) {
        List<UUID> userIds = new ArrayList<>();
        userIds.add(trip.getOwnerId());
        for (TripMember member : tripMemberRepository.findByTripId(trip.getId())) {
            if (member.getUserId() != null
                    && (member.getStatus() == MemberStatus.ACCEPTED || member.getStatus() == MemberStatus.PENDING)) {
                userIds.add(member.getUserId());
            }
        }
        return userIds;
    }

    /** The account behind a member row; empty for a guest, who has none to notify. */
    private List<UUID> accountOf(TripMember member) {
        return member.getUserId() == null ? List.of() : List.of(member.getUserId());
    }

    /**
     * What an update actually changed, in wire names, so a client can tell a rename from a
     * currency or budget change (which also invalidates its budget and expense views).
     */
    private static List<String> changedTripFields(Trip before, Trip after, boolean destinationsReplaced) {
        List<String> fields = new ArrayList<>();
        addIfChanged(fields, "name", before.getName(), after.getName());
        addIfChanged(fields, "coverImageUrl", before.getCoverImageUrl(), after.getCoverImageUrl());
        addIfChanged(fields, "destination",
                List.of(Objects.toString(before.getDestination(), ""),
                        Objects.toString(before.getDestinationPlaceId(), ""),
                        normalized(before.getDestinationLat()), normalized(before.getDestinationLng())),
                List.of(Objects.toString(after.getDestination(), ""),
                        Objects.toString(after.getDestinationPlaceId(), ""),
                        normalized(after.getDestinationLat()), normalized(after.getDestinationLng())));
        if (destinationsReplaced) {
            fields.add("destinations");
        }
        addIfChanged(fields, "startDate", before.getStartDate(), after.getStartDate());
        addIfChanged(fields, "endDate", before.getEndDate(), after.getEndDate());
        addIfChanged(fields, "budget", normalized(before.getBudget()), normalized(after.getBudget()));
        addIfChanged(fields, "currency", before.getCurrency(), after.getCurrency());
        addIfChanged(fields, "status", before.getStatus(), after.getStatus());
        addIfChanged(fields, "visibility", before.getVisibility(), after.getVisibility());
        addIfChanged(fields, "shareExpenses", before.getShareExpenses(), after.getShareExpenses());
        addIfChanged(fields, "shareNotes", before.getShareNotes(), after.getShareNotes());
        addIfChanged(fields, "description", before.getDescription(), after.getDescription());
        addIfChanged(fields, "startingPoint",
                Arrays.asList(before.getStartingPointName(), before.getStartingPointAddress(),
                        normalized(before.getStartingPointLat()), normalized(before.getStartingPointLng()),
                        before.getStartingPointTime()),
                Arrays.asList(after.getStartingPointName(), after.getStartingPointAddress(),
                        normalized(after.getStartingPointLat()), normalized(after.getStartingPointLng()),
                        after.getStartingPointTime()));
        return fields;
    }

    private static void addIfChanged(List<String> fields, String field, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            fields.add(field);
        }
    }

    /** 100 and 100.00 are the same amount; BigDecimal.equals disagrees. */
    private static String normalized(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private boolean isReactivatableMember(TripMember member) {
        return member.getStatus() == MemberStatus.DECLINED
                || member.getStatus() == MemberStatus.LEFT;
    }

    @Override
    @Transactional
    public void acceptMember(UUID tripId, UUID memberId, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        // Check if current user is owner
        if (!trip.getOwnerId().equals(userId)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Only owner can accept members");
        }

        TripMember member = tripMemberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Member not found"));

        // Check if member belongs to this trip
        if (!member.getTripId().equals(tripId)) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Member does not belong to this trip");
        }

        // Check if member is in PENDING status
        if (member.getStatus() != MemberStatus.PENDING) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Member is not in pending status");
        }

        if (member.getInvitedBy() != null) {
            throw new BusinessException(
                    ErrorConstant.INVALID_PARAMETERS,
                    "Invited members must accept the invitation themselves"
            );
        }

        member.setStatus(MemberStatus.ACCEPTED);
        member.setJoinedAt(LocalDateTime.now());
        tripMemberRepository.updateById(member);
        tripChatService.onMembershipChanged(tripId);
        log.info("Member accepted: tripId={}, memberId={}, acceptedBy={}", tripId, memberId, userId);

        notificationHelper.emitGeneric(tripId, userId, NotificationType.MEMBER_ACCESS_GRANTED,
                Map.of(
                        "actorName", notificationHelper.actorName(userId),
                        "tripName", trip.getName(),
                        "deepLink", "/trip/" + tripId
                ), List.of(member.getUserId()), null);
        notificationHelper.emitGenericToMembers(tripId, userId, NotificationType.MEMBER_ACCEPTED,
                Map.of(
                        "memberName", notificationHelper.actorName(member.getUserId()),
                        "tripName", trip.getName(),
                        "deepLink", "/trip/" + tripId + "/members"
                ), List.of(member.getUserId()));
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_ACCEPTED, tripId, memberId, userId);
    }

    @Override
    @Transactional
    public void leaveTrip(UUID tripId, UUID userId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        // Owner cannot leave trip
        if (trip.getOwnerId().equals(userId)) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Owner cannot leave trip. Please delete the trip or transfer ownership first.");
        }

        TripMember member = tripMemberRepository.findByTripIdAndUserId(tripId, userId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "You are not a member of this trip"));

        // Update status to LEFT instead of deleting
        member.setStatus(MemberStatus.LEFT);
        tripMemberRepository.updateById(member);
        tripChatService.onMembershipChanged(tripId);
        trackService.onMemberLeft(tripId, userId);
        log.info("Member left trip: tripId={}, userId={}", tripId, userId);

        notificationHelper.emitMemberLeft(member, trip, userId);
        tripRealtimePublisher.publishAfterCommit(
                TripRealtimeEventType.MEMBER_REMOVED, tripId, member.getId(), userId);
        tripRealtimePublisher.publishAccessRevokedAfterCommit(
                tripId, List.of(userId), TripAccessRevokedReason.LEFT);
    }

    @Override
    @Transactional
    public TripResponse cloneTrip(UUID tripId, CloneTripRequest request, UUID userId) {
        // 1. Validate dates
        if (request.getStartDate().isAfter(request.getEndDate())) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Start date must be before end date");
        }

        // 2. Get original trip
        Trip originalTrip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));

        // 3. Verify user can clone this trip
        // Allow cloning if:
        // - User is owner
        // - User is accepted member
        // - Trip is public/shared (anyone can clone)
        boolean canClone = originalTrip.getOwnerId().equals(userId) ||
                tripMemberRepository.findByTripIdAndUserId(tripId, userId)
                        .filter(m -> m.getStatus() == MemberStatus.ACCEPTED)
                        .isPresent() ||
                originalTrip.getVisibility() == TripVisibility.PUBLIC ||
                originalTrip.getVisibility() == TripVisibility.SHARED;

        if (!canClone) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "You don't have access to clone this trip");
        }
        requireNotTakenDownFor(originalTrip, userId);

        // 4. A clone is a trip, so it costs what a trip costs. Left out, this was the way
        // past the charge: copy somebody's public trip instead of starting one. Charged
        // after the access check, so a clone the user is not allowed to make cannot spend
        // credits on its way to being refused.
        UUID newTripId = UUID.randomUUID();
        aiCreditService.chargeTripCreation(userId, newTripId, TripCreationCharge.REQUIRE_BALANCE);

        // 5. Create new trip with user-provided info
        Trip newTrip = Trip.builder()
                .id(newTripId)
                .name(request.getName())
                .coverImageUrl(originalTrip.getCoverImageUrl())
                .destination(originalTrip.getDestination())
                .destinationPlaceId(originalTrip.getDestinationPlaceId())
                .destinationLat(originalTrip.getDestinationLat())
                .destinationLng(originalTrip.getDestinationLng())
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .budget(request.getBudget())
                .currency(request.getCurrency() != null ? request.getCurrency() : "VND")
                .status(TripStatus.PLANNING)
                .visibility(TripVisibility.PRIVATE)
                .shareCode(generateShareCode())
                .timezone(originalTrip.getTimezone())
                .ownerId(userId) // Current user becomes owner
                .description(originalTrip.getDescription())
                .startingPointName(originalTrip.getStartingPointName())
                .startingPointAddress(originalTrip.getStartingPointAddress())
                .startingPointLat(originalTrip.getStartingPointLat())
                .startingPointLng(originalTrip.getStartingPointLng())
                .startingPointTime(originalTrip.getStartingPointTime())
                .shareExpenses(false)
                .shareNotes(true)
                .isDeleted(false)
                .build();

        tripRepository.insert(newTrip);
        List<TripDestination> clonedDestinations = cloneDestinationsForTrip(
                originalTrip,
                newTrip.getId(),
                request.getStartDate(),
                request.getEndDate()
        );
        clonedDestinations.forEach(tripDestinationRepository::insert);
        log.info("Cloned trip created: originalTripId={}, newTripId={}, userId={}", tripId, newTrip.getId(), userId);
        starService.grant(originalTrip.getOwnerId(), 2, "TRIP_CLONED",
                "clone:" + tripId + ":" + userId, "Someone cloned your trip");

        // 6. Add user as owner member
        TripMember owner = TripMember.builder()
                .id(UUID.randomUUID())
                .tripId(newTrip.getId())
                .userId(userId)
                .role(MemberRole.OWNER)
                .status(MemberStatus.ACCEPTED)
                .joinedAt(LocalDateTime.now())
                .build();
        tripMemberRepository.insert(owner);
        tripChatService.onTripCreated(newTrip.getId());

        // 7. Increment copy count of original trip
        try {
            tripRepository.incrementCopyCount(tripId);
        } catch (Exception e) {
            log.warn("Failed to increment copy count for trip: {}", tripId, e);
        }

        // 8. Clone activities (without expenses)
        List<Activity> originalActivities = activityRepository.findByTripId(tripId);
        for (Activity originalActivity : originalActivities) {
            Activity newActivity = Activity.builder()
                    .id(UUID.randomUUID())
                    .tripId(newTrip.getId())
                    .dayNumber(originalActivity.getDayNumber())
                    .sortOrder(originalActivity.getSortOrder())
                    .placeId(originalActivity.getPlaceId())
                    .customPlaceId(originalActivity.getCustomPlaceId())
                    .name(originalActivity.getName())
                    .address(originalActivity.getAddress())
                    .lat(originalActivity.getLat())
                    .lng(originalActivity.getLng())
                    .endLat(originalActivity.getEndLat())
                    .endLng(originalActivity.getEndLng())
                    .endAddress(originalActivity.getEndAddress())
                    .startTime(originalActivity.getStartTime())
                    .endTime(originalActivity.getEndTime())
                    .endDayNumber(originalActivity.getEndDayNumber())
                    .estimatedCost(originalActivity.getEstimatedCost())
                    .costCurrency(originalActivity.getCostCurrency())
                    .category(originalActivity.getCategory())
                    .transportMode(originalActivity.getTransportMode())
                    .rating(originalActivity.getRating())
                    .photoUrl(originalActivity.getPhotoUrl())
                    .notes(originalActivity.getNotes())
                    .description(originalActivity.getDescription())
                    .status(ActivityStatus.CONFIRMED)
                    .addedBy(userId)
                    .isAccommodation(originalActivity.getIsAccommodation())
                    .isStartingPoint(originalActivity.getIsStartingPoint())
                    .startingPointDate(originalActivity.getStartingPointDate())
                    .build();

            activityRepository.insert(newActivity);
        }

        log.info("Cloned {} activities for trip: {}", originalActivities.size(), newTrip.getId());

        if (!originalTrip.getOwnerId().equals(userId)) {
            notificationHelper.emitGeneric(tripId, userId, NotificationType.TRIP_CLONED,
                    Map.of(
                            "actorName", notificationHelper.actorName(userId),
                            "tripName", originalTrip.getName(),
                            "deepLink", "/tour/trip/" + tripId
                    ), List.of(originalTrip.getOwnerId()), null);
        }

        // 9. Return response
        return mapToTripResponse(newTrip, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PublicTripResponse> searchPublicTrips(BigDecimal latitude,
                                                       BigDecimal longitude,
                                                       BigDecimal radiusKm,
                                                       String destination,
                                                       String keyword,
                                                       boolean allPublic,
                                                       String randomSeed,
                                                       boolean preferImages,
                                                       boolean recommended,
                                                       FeedPlaceKind placeKind,
                                                       int page,
                                                       int size,
                                                       UUID viewerId,
                                                       UUID excludeUserId) {
        PublicTripSearchCriteria criteria = PublicTripSearchCriteria.of(
                latitude, longitude, radiusKm, destination, keyword,
                allPublic, randomSeed, preferImages, recommended, placeKind);
        return searchPublicTrips(criteria, page, size, viewerId, excludeUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PublicTripResponse> searchPublicTrips(PublicTripSearchCriteria criteria,
                                                       int page,
                                                       int size,
                                                       UUID viewerId,
                                                       UUID excludeUserId) {
        int limit = Math.max(1, Math.min(size, MAX_PUBLIC_TRIP_SEARCH_PAGE_SIZE));
        int offset = Math.max(0, page) * limit;
        if (criteria.feedRules() == null) {
            // Explore, Home, Pengoo: the listing rule. The Feed already sent its own rules.
            criteria = criteria.withFeedRules(listingRules());
        }

        List<UUID> pageIds = rankedPublicTripIds(criteria, excludeUserId, viewerId, offset, limit);
        List<Trip> trips = loadPublicTripsInOrder(pageIds, viewerId);
        if (trips.size() < pageIds.size() && publicTripRankingCache != null) {
            // A trip in the cached ranking went private, was deleted or taken down since it
            // was ranked. Rank again once rather than hand back a short page, which the app
            // reads as the end of the list.
            publicTripRankingCache.evict(criteria);
            pageIds = rankedPublicTripIds(criteria, excludeUserId, viewerId, offset, limit);
            trips = loadPublicTripsInOrder(pageIds, viewerId);
        }
        return toPublicTripSummaries(trips, viewerId);
    }

    /**
     * Trip ids of one search page. Served from the shared ranking when the page lies inside
     * its window, after dropping the trips {@code excludeUserId} owns or has joined -- the
     * same rows the query's own exclusion removes, so the slice equals what the query would
     * return. Deeper pages, and services built without the cache, ask the database.
     *
     * <p>Trips hidden from {@code viewerId} -- a block either way, or the viewer's own "hide"
     * (feed_feedback) -- leave both paths: in SQL for the database, in Java for the cached
     * window, which is shared by every viewer.
     */
    private List<UUID> rankedPublicTripIds(PublicTripSearchCriteria criteria,
                                           UUID excludeUserId,
                                           UUID viewerId,
                                           int offset,
                                           int limit) {
        if (publicTripRankingCache != null && offset + limit <= PublicTripRankingCache.WINDOW) {
            List<TripRankRow> window = publicTripRankingCache.window(criteria);
            List<TripRankRow> visible = withoutHiddenFrom(withoutTripsOf(window, excludeUserId), viewerId);
            boolean wholeRanking = window.size() < PublicTripRankingCache.WINDOW;
            if (wholeRanking || offset + limit <= visible.size()) {
                return visible.stream()
                        .skip(offset)
                        .limit(limit)
                        .map(TripRankRow::getId)
                        .toList();
            }
        }
        return tripRepository.searchPublicTripRanking(criteria, excludeUserId, viewerId, limit, offset).stream()
                .map(TripRankRow::getId)
                .toList();
    }

    /** {@code ranking} without trips hidden from {@code viewerId}: blocks either way and feed hides. */
    private List<TripRankRow> withoutHiddenFrom(List<TripRankRow> ranking, UUID viewerId) {
        if (viewerId == null || ranking.isEmpty()) {
            return ranking;
        }
        Set<UUID> blocked = userBlockService == null ? Set.of()
                : userBlockService.blockedAmong(viewerId, ranking.stream().map(TripRankRow::getOwnerId).toList());
        com.ds.goroute.service.FeedFeedbackService.Hidden hidden = feedFeedbackService == null
                ? com.ds.goroute.service.FeedFeedbackService.Hidden.NONE
                : feedFeedbackService.hiddenFor(viewerId);
        if (blocked.isEmpty() && hidden == com.ds.goroute.service.FeedFeedbackService.Hidden.NONE) {
            return ranking;
        }
        return ranking.stream()
                .filter(row -> !blocked.contains(row.getOwnerId()))
                .filter(row -> !hidden.hides(com.ds.goroute.type.FeedItemType.TRIP, row.getId(), row.getOwnerId()))
                .toList();
    }

    /** {@code ranking} without the trips {@code userId} owns or is an accepted member of. */
    private List<TripRankRow> withoutTripsOf(List<TripRankRow> ranking, UUID userId) {
        if (userId == null || ranking.isEmpty()) {
            return ranking;
        }
        List<UUID> ids = ranking.stream().map(TripRankRow::getId).toList();
        Set<UUID> joined = tripMemberRepository.findByTripIdsAndUserId(ids, userId).stream()
                .filter(member -> member.getStatus() == MemberStatus.ACCEPTED)
                .map(TripMember::getTripId)
                .collect(Collectors.toSet());
        return ranking.stream()
                .filter(row -> !userId.equals(row.getOwnerId()))
                .filter(row -> !joined.contains(row.getId()))
                .toList();
    }

    /**
     * The still-public trips among {@code ids}, in the order of {@code ids}, without other
     * people's trips that fail the listing rule ({@code viewerId}'s own and joined trips stay).
     */
    private List<Trip> loadPublicTripsInOrder(List<UUID> ids, UUID viewerId) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, Trip> byId = tripRepository.findPublicByIds(ids, listingRules(), viewerId).stream()
                .collect(Collectors.toMap(Trip::getId, trip -> trip, (first, second) -> first));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    /** The activities-per-day rule every list of other people's public trips applies; null when off. */
    private FeedTripRules listingRules() {
        return feedTripRulesProvider == null ? null : feedTripRulesProvider.listing();
    }

    @Override
    @Transactional
    public int reconcileContentCounts() {
        return tripRepository.reconcileContentCounts();
    }

    private void invalidatePublicTripRankingAfterCommit() {
        if (publicTripRankingCache != null) {
            publicTripRankingCache.invalidateAllAfterCommit();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<PublicTripResponse> getFollowingTrips(UUID viewerId, Double focusLat, Double focusLng,
                                                      FeedPlaceKind kind, FeedTripRules feedRules,
                                                      int page, int size) {
        int limit = Math.max(1, Math.min(size, MAX_FOLLOWING_TRIPS_PAGE_SIZE));
        int offset = Math.max(0, page) * limit;
        boolean focused = focusLat != null && focusLng != null;
        // The Feed's Friends tab sends its rules; the Home Friends tab gets the listing rule.
        List<Trip> trips = tripRepository.findFollowingTrips(viewerId,
                focused ? focusLat : null, focused ? focusLng : null, kind,
                feedRules != null ? feedRules : listingRules(), limit, offset);
        List<PublicTripResponse> summaries = toPublicTripSummaries(trips, viewerId);
        // The Friends tab keeps its order and marks what the viewer has not seen yet.
        Set<UUID> seen = feedImpressionService == null ? Set.of()
                : feedImpressionService.seenIds(viewerId, com.ds.goroute.type.FeedItemType.TRIP,
                        trips.stream().map(Trip::getId).toList());
        for (int i = 0; i < summaries.size(); i++) {
            PublicTripResponse summary = summaries.get(i);
            summary.setFocusRank(trips.get(i).getFocusRank());
            summary.setSeen(seen.contains(trips.get(i).getId()));
            // The app orders the Friends tab on this. A trip made public before the
            // column existed has none, and its creation date is the honest stand-in --
            // the same one the query sorts by.
            if (summary.getPublicSharedAt() == null) {
                summary.setPublicSharedAt(trips.get(i).getCreatedAt());
            }
        }
        return summaries;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PublicTripResponse> getPublicTripCards(UUID viewerId, List<UUID> tripIds) {
        if (tripIds == null || tripIds.isEmpty()) {
            return List.of();
        }
        List<Trip> trips = loadPublicTripsInOrder(tripIds.stream().distinct().toList(), viewerId);
        List<PublicTripResponse> summaries = toPublicTripSummaries(trips, viewerId);
        for (int i = 0; i < summaries.size(); i++) {
            if (summaries.get(i).getPublicSharedAt() == null) {
                summaries.get(i).setPublicSharedAt(trips.get(i).getCreatedAt());
            }
        }
        return summaries;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PublicTripResponse> getPublicTripsWithPlace(UUID placeId, int page, int size, UUID viewerId) {
        if (placeId == null) {
            return List.of();
        }
        int limit = Math.max(1, Math.min(size, MAX_PUBLIC_TRIP_SEARCH_PAGE_SIZE));
        int offset = Math.max(0, page) * limit;
        List<UUID> ids = tripRepository.findPublicTripIdsByPlace(placeId, listingRules(), limit, offset);
        return toPublicTripSummaries(loadPublicTripsInOrder(ids, viewerId), viewerId);
    }

    /**
     * Public trips as list cards: everything a search or feed row shows, with the heavy
     * children (activities, expenses, notes) left out and only their counts carried.
     *
     * <p>One query per kind of data for the whole page, never one per trip: owners,
     * destinations, the viewer's votes, member/activity/comment counts, memory previews
     * (at most {@link #CARD_MEMORY_PREVIEW_LIMIT} per trip) with their total, the uploaders
     * and stop names of those previews. The fallback cover is looked up once per distinct
     * destination name. Order and size of the result follow {@code trips}.
     */
    private List<PublicTripResponse> toPublicTripSummaries(List<Trip> trips, UUID viewerId) {
        if (trips.isEmpty()) {
            return List.of();
        }
        List<UUID> tripIds = trips.stream().map(Trip::getId).toList();

        Set<UUID> ownerIds = trips.stream()
                .map(Trip::getOwnerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, User> owners = ownerIds.isEmpty()
                ? Map.of()
                : userRepository.findByIds(ownerIds).stream()
                        .collect(Collectors.toMap(User::getId, user -> user, (first, second) -> first));
        Map<UUID, List<TripDestination>> destinationsByTrip = tripDestinationRepository.findByTripIds(tripIds);
        Map<UUID, TripHelpfulVote> viewerVotes = viewerId == null
                ? Map.of()
                : tripHelpfulVoteRepository.findByTripIdsAndUserId(tripIds, viewerId);
        Map<UUID, Integer> memberCounts = tripMemberRepository.countAcceptedByTripIds(tripIds);
        Map<UUID, Integer> activityCounts = activityRepository.countByTripIds(tripIds);
        Map<UUID, Integer> commentCounts = tripCommentCounts(trips);

        Map<UUID, List<MediaAsset>> previews =
                mediaAssetRepository.findTripMemoryPreviewsByTripIds(tripIds, CARD_MEMORY_PREVIEW_LIMIT);
        // A trip with no preview has no memory at all, so only the others need counting.
        Map<UUID, Integer> memoryCounts = previews.isEmpty()
                ? Map.of()
                : mediaAssetRepository.countTripMemoriesByTripIds(previews.keySet());
        List<MediaAsset> previewAssets = previews.values().stream().flatMap(List::stream).toList();
        Map<UUID, User> uploaders = uploadersFor(previewAssets);
        Set<UUID> previewActivityIds = previewAssets.stream()
                .map(MediaAsset::getActivityId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> activityNames = previewActivityIds.isEmpty()
                ? Map.of()
                : activityRepository.findNamesByIds(previewActivityIds);

        // Trips to the same city share a fallback cover; one lookup per name on the page.
        Map<String, String> fallbackCovers = new HashMap<>();
        List<PublicTripResponse> summaries = new ArrayList<>(trips.size());
        for (Trip trip : trips) {
            UUID tripId = trip.getId();
            String coverImageUrl = trip.getCoverImageUrl();
            if (coverImageUrl == null || coverImageUrl.isEmpty()) {
                String destinationName = trip.getDestination();
                if (!fallbackCovers.containsKey(destinationName)) {
                    fallbackCovers.put(destinationName, locationImageService.getImageForDestination(destinationName));
                }
                coverImageUrl = fallbackCovers.get(destinationName);
            }
            List<MemoryImageResponse> memoryImages = MediaAssetResponseMapper.toImageResponses(
                    previews.getOrDefault(tripId, List.of()), uploaders, activityNames);
            User owner = owners.get(trip.getOwnerId());
            List<TripDestinationResponse> destinationResponses =
                    destinationResponses(trip, destinationsByTrip.get(tripId));
            TripHelpfulVote viewerVote = viewerVotes.get(tripId);

            summaries.add(PublicTripResponse.builder()
                    .id(tripId)
                    .name(trip.getName())
                    .coverImageUrl(coverImageUrl)
                    .memoryImageUrls(getMemoryImageUrls(memoryImages))
                    .memoryImageUrlsV2(memoryImages)
                    .totalMemoryCount(memoryCounts.getOrDefault(tripId, 0))
                    .description(trip.getDescription())
                    .destination(trip.getDestination())
                    .lat(trip.getDestinationLat())
                    .lng(trip.getDestinationLng())
                    .destinations(destinationResponses)
                    .routeSummary(routeSummary(destinationResponses))
                    .startDate(trip.getStartDate())
                    .endDate(trip.getEndDate())
                    .currency(trip.getCurrency())
                    .ownerId(trip.getOwnerId())
                    .ownerName(owner != null ? owner.getFullName() : null)
                    .ownerAvatarUrl(owner != null ? owner.getAvatarUrl() : null)
                    .activities(null)
                    .expenses(null)
                    .notes(null)
                    .viewCount(trip.getViewCount())
                    .copyCount(trip.getCopyCount())
                    .helpfulVotes(trip.getHelpfulVotes() != null ? trip.getHelpfulVotes() : 0)
                    .unhelpfulVotes(trip.getUnhelpfulVotes() != null ? trip.getUnhelpfulVotes() : 0)
                    .hasVotedHelpful(viewerVote != null ? viewerVote.isHelpful() : null)
                    .commentCount(commentCounts.getOrDefault(tripId, 0))
                    .isOwnTrip(viewerId != null && viewerId.equals(trip.getOwnerId()))
                    .totalMembers(memberCounts.getOrDefault(tripId, 0))
                    .totalActivities(activityCounts.getOrDefault(tripId, 0))
                    .publicSharedAt(trip.getPublicSharedAt())
                    .build());
        }
        return summaries;
    }

    private int countAcceptedMembers(UUID tripId) {
        return (int) tripMemberRepository.findByTripId(tripId).stream()
                .filter(m -> m.getStatus() == MemberStatus.ACCEPTED)
                .count();
    }

    private List<MemoryImageResponse> getTripMemoryImages(UUID tripId) {
        List<MediaAsset> assets = mediaAssetRepository.findTripMemoriesByTripId(tripId);
        return toMemoryImageResponses(assets, activityNamesForTripPhotos(tripId, assets));
    }

    /**
     * @param activityName already in hand at every call site, so naming the stop
     *                     costs nothing here
     */
    private List<MemoryImageResponse> getActivityMemoryImages(UUID activityId, String activityName) {
        List<MediaAsset> assets = mediaAssetRepository.findTripMemoriesByActivityId(activityId);
        Map<UUID, String> names = activityName == null || activityName.isBlank()
                ? Map.of()
                : Map.of(activityId, activityName);
        return toMemoryImageResponses(assets, names);
    }

    private List<MemoryImageResponse> toMemoryImageResponses(List<MediaAsset> assets,
                                                             Map<UUID, String> activityNames) {
        return MediaAssetResponseMapper.toImageResponses(assets, uploadersFor(assets), activityNames);
    }

    /**
     * The users behind a set of photos, in one query rather than one per photo.
     *
     * <p>A trip's memories usually come from a handful of members, so the map is
     * small even when the gallery is long.
     */
    private Map<UUID, User> uploadersFor(List<MediaAsset> assets) {
        Set<UUID> uploaderIds = assets.stream()
                .map(MediaAsset::getUploadedBy)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (uploaderIds.isEmpty()) return Map.of();
        return userRepository.findByIds(uploaderIds).stream()
                .collect(Collectors.toMap(User::getId, user -> user, (first, second) -> first));
    }

    /**
     * Names for the activities a trip's photos are attached to.
     *
     * <p>Trip-level memories carry no activity, so a gallery of only those skips
     * the query entirely.
     */
    private Map<UUID, String> activityNamesForTripPhotos(UUID tripId, List<MediaAsset> assets) {
        boolean anyAttachedToActivity = assets.stream().anyMatch(asset -> asset.getActivityId() != null);
        if (!anyAttachedToActivity) return Map.of();

        Map<UUID, String> names = new HashMap<>();
        for (Activity activity : activityRepository.findByTripId(tripId)) {
            if (activity.getName() != null) {
                names.put(activity.getId(), activity.getName());
            }
        }
        return names;
    }

    private List<String> getMemoryImageUrls(List<MemoryImageResponse> images) {
        return MediaAssetResponseMapper.toUrls(images);
    }

    @Override
    @Transactional(readOnly = true)
    public TripRecentLocationResponse getRecentLocation(UUID userId) {
        Trip recentTrip = tripRepository.findMostRecentByUserId(userId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "No trips found for user"));

        return TripRecentLocationResponse.builder()
                .name(recentTrip.getDestination())
                .lat(recentTrip.getDestinationLat())
                .lng(recentTrip.getDestinationLng())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public TripSearchBiasResponse resolveSearchBias(UUID tripId, int dayNumber, UUID userId, UUID overrideDestinationId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Trip not found"));
        ensureTripAccess(trip, userId);

        if (overrideDestinationId != null) {
            Optional<TripDestination> override = tripDestinationRepository.findById(overrideDestinationId)
                    .filter(destination -> tripId.equals(destination.getTripId()));
            if (override.isPresent() && hasCoordinates(override.get())) {
                TripDestination destination = override.get();
                return TripSearchBiasResponse.builder()
                        .lat(destination.getLat())
                        .lng(destination.getLng())
                        .source("USER_OVERRIDE")
                        .label("User selected search area")
                        .destinationId(destination.getId())
                        .destinationName(destination.getName())
                        .build();
            }
        }

        Optional<Activity> currentDayLast = latestActivityWithCoordinates(tripId, dayNumber);
        if (currentDayLast.isPresent()) {
            Activity activity = currentDayLast.get();
            return TripSearchBiasResponse.builder()
                    .lat(activity.getLat())
                    .lng(activity.getLng())
                    .source("CURRENT_DAY_LAST_ITEM")
                    .label("Last item on this day")
                    .build();
        }

        for (int previousDay = dayNumber - 1; previousDay >= 1; previousDay--) {
            Optional<Activity> previousDayLast = latestActivityWithCoordinates(tripId, previousDay);
            if (previousDayLast.isPresent()) {
                Activity activity = previousDayLast.get();
                return TripSearchBiasResponse.builder()
                        .lat(activity.getLat())
                        .lng(activity.getLng())
                        .source("PREVIOUS_DAY_LAST_ITEM")
                        .label("Last item from previous day")
                        .build();
            }
        }

        LocalDate targetDate = trip.getStartDate().plusDays(Math.max(0, dayNumber - 1));
        List<TripDestination> matchingDestinations = tripDestinationRepository.findByTripId(tripId).stream()
                .filter(this::hasCoordinates)
                .filter(destination -> containsDate(destination, targetDate))
                .sorted(Comparator.comparing(TripDestination::getOrderIndex, Comparator.nullsLast(Integer::compareTo)))
                .toList();
        if (matchingDestinations.size() == 1) {
            TripDestination destination = matchingDestinations.get(0);
            return TripSearchBiasResponse.builder()
                    .lat(destination.getLat())
                    .lng(destination.getLng())
                    .source("DESTINATION_DATE_RANGE")
                    .label("Trip area for this day")
                    .destinationId(destination.getId())
                    .destinationName(destination.getName())
                    .build();
        }
        if (matchingDestinations.size() > 1) {
            TripDestination destination = matchingDestinations.get(0);
            return TripSearchBiasResponse.builder()
                    .lat(destination.getLat())
                    .lng(destination.getLng())
                    .source("DESTINATION_OVERLAP_DEFAULT")
                    .label("Default area for overlapping destination day")
                    .destinationId(destination.getId())
                    .destinationName(destination.getName())
                    .build();
        }

        if (trip.getDestinationLat() != null && trip.getDestinationLng() != null) {
            return TripSearchBiasResponse.builder()
                    .lat(trip.getDestinationLat())
                    .lng(trip.getDestinationLng())
                    .source("TRIP_CENTER")
                    .label("Primary trip area")
                    .destinationName(trip.getDestination())
                    .build();
        }

        return TripSearchBiasResponse.builder()
                .source("NONE")
                .label("Search without location bias")
                .build();
    }

    private void ensureTripAccess(Trip trip, UUID userId) {
        var member = tripMemberRepository.findByTripIdAndUserId(trip.getId(), userId);
        boolean hasAccess = trip.getOwnerId().equals(userId) ||
                (member.isPresent() && member.get().getStatus() == MemberStatus.ACCEPTED);
        if (!hasAccess) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Access denied");
        }
    }

    private Optional<Activity> latestActivityWithCoordinates(UUID tripId, int dayNumber) {
        List<Activity> activities = activityRepository.findByTripIdAndDayNumber(tripId, dayNumber).stream()
                .filter(activity -> activity.getLat() != null && activity.getLng() != null)
                .toList();
        if (activities.isEmpty()) {
            return Optional.empty();
        }

        List<Activity> withTime = activities.stream()
                .filter(activity -> activity.getStartTime() != null)
                .toList();
        if (!withTime.isEmpty()) {
            return withTime.stream().max(
                    Comparator.comparing(Activity::getStartTime)
                            .thenComparing(Activity::getSortOrder, Comparator.nullsFirst(Integer::compareTo))
                            .thenComparing(Activity::getCreatedAt, Comparator.nullsFirst(LocalDateTime::compareTo))
            );
        }

        return activities.stream().max(
                Comparator.comparing(Activity::getSortOrder, Comparator.nullsFirst(Integer::compareTo))
                        .thenComparing(Activity::getCreatedAt, Comparator.nullsFirst(LocalDateTime::compareTo))
        );
    }

    private boolean hasCoordinates(TripDestination destination) {
        return destination.getLat() != null && destination.getLng() != null;
    }

    private boolean containsDate(TripDestination destination, LocalDate date) {
        if (destination.getStartDate() == null || destination.getEndDate() == null || date == null) {
            return false;
        }
        return !date.isBefore(destination.getStartDate()) && !date.isAfter(destination.getEndDate());
    }

    @Override
    @Transactional(readOnly = true)
    public List<TripResponse> getProfileTrips(UUID targetUserId, UUID viewerId) {
        userRepository.findById(targetUserId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "User not found"));

        boolean isSelf = viewerId != null && viewerId.equals(targetUserId);
        List<Trip> trips = isSelf
                ? tripRepository.findByOwnerId(targetUserId)
                : withoutTakenDown(tripRepository.findPublicTripsByOwnerId(targetUserId, listingRules()));

        UUID mapViewerId = viewerId != null ? viewerId : targetUserId;

        // The owner's own trips (their thread is readable to them) or someone else's public
        // trips (readable to anyone): every count here is what the comments endpoint gives.
        Map<UUID, Integer> commentCounts = tripCommentCounts(trips);
        // The real viewer's votes, never mapViewerId's: for a guest that falls back to the
        // profile owner, whose own hearts must not show as the guest's.
        Map<UUID, TripHelpfulVote> viewerVotes = viewerId == null || trips.isEmpty()
                ? Map.of()
                : tripHelpfulVoteRepository.findByTripIdsAndUserId(
                        trips.stream().map(Trip::getId).toList(), viewerId);
        TripListData listData = loadTripListData(trips, mapViewerId);
        return trips.stream()
                .map(trip -> {
                    TripResponse response = mapToTripResponse(trip, mapViewerId, listData);
                    response.setCommentCount(commentCounts.getOrDefault(trip.getId(), 0));
                    TripHelpfulVote vote = viewerVotes.get(trip.getId());
                    response.setHasVotedHelpful(vote == null ? null : vote.isHelpful());
                    return response;
                })
                .collect(Collectors.toList());
    }

    /**
     * Fire-and-forget so the detail response is not held up by the counter write.
     * Runs on the shared bounded pool: a raw {@code new Thread()} here meant one OS
     * thread per view on a publicly reachable endpoint.
     */
    private void incrementViewCountAsync(UUID tripId) {
        applicationTaskExecutor.execute(() -> {
            try {
                tripRepository.incrementViewCount(tripId);
            } catch (Exception e) {
                log.warn("Failed to increment view count for trip: {}", tripId, e);
            }
        });
    }
}
