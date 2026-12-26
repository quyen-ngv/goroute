package com.ds.goroute.service;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.*;
import com.ds.goroute.dto.response.*;
import com.ds.goroute.entity.*;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.mapper.AiTripGenerationMapper;
import com.ds.goroute.repository.*;
import com.ds.goroute.type.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ds.goroute.repository.AppConfigRepository;
import com.ds.goroute.service.assistant.ReviewConfidence;
import com.ds.goroute.service.placelookup.PlaceHit;
import com.ds.goroute.service.placelookup.PlaceLookupProvider;
import com.ds.goroute.service.placelookup.PlaceLookupProviderType;
import com.ds.goroute.service.placelookup.PlaceLookupProviders;
import com.ds.goroute.service.placelookup.PlaceLookupQuery;
import com.ds.goroute.service.placelookup.PlaceLookupRouter;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.ds.goroute.type.TripCreationCharge;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
@Slf4j
public class AiTripGenerationService {
    private final AiTripGenerationMapper mapper;
    private final AiTripQuotaService quotaService;
    private final AiCreditService credits;
    private final PlaceRepository placeRepository;
    private final TripService tripService;
    private final ActivityRepository activityRepository;
    private final ObjectMapper objectMapper;
    private final AiTripSseService sseService;
    private final AppConfigRepository appConfigRepository;
    private final NotificationService notificationService;
    /** Field-injected and optional so the hand-built service in unit tests keeps its constructor. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TripPreferenceService tripPreferenceService;
    /** Same as above: absent in hand-built tests, which then resolve with Goong inside Vietnam as before. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PlaceLookupRouter placeLookupRouter;
    /** Same as above: absent in hand-built tests, which then search the plain 50 km circle as before. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LocationImageRepository locationImageRepository;
    /** Same as above: absent in hand-built tests, which then resolve with the catalogue and Goong/Mapbox only. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.service.placelookup.GoogleMapsPlaceSearch googleMapsPlaceSearch;
    /** Same as above: absent in hand-built tests, where saved stops are then not linked afterwards. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ds.goroute.service.placelookup.ActivityPlaceLinker activityPlaceLinker;
    /** Same as above: absent in hand-built tests, where the AI's order is saved as it came. Lazy: it reaches ActivityService. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private com.ds.goroute.service.assistant.NewTripRebalancer newTripRebalancer;
    /** Outer bound of every candidate search; the destination's tourist area narrows it further. */
    private static final BigDecimal CANDIDATE_RADIUS_KM = BigDecimal.valueOf(50);
    private static final int MENU_ITEMS_FOR_AI = 10;
    /** Most-used places read per trending window (7 and 30 days) for one destination. */
    private static final int TRENDING_PLACES_FOR_AI = 40;
    /** Places travellers used over the last year sent to the AI worker. */
    private static final int YEAR_PLACES_FOR_AI = 120;
    private static final int EXTERNAL_SEARCH_RADIUS_METERS = 50_000;
    private static final int EXTERNAL_SEARCH_LIMIT = 5;
    /** Error prefix the worker reports when it stopped a run because the user ran out of AI credits. */
    static final String CREDIT_EXHAUSTED = "CREDIT_EXHAUSTED";

    private final PlaceLookupProviders placeLookupProviders;
    /** Local cache only: it reduces repeated resolver calls; it is never a source of truth. */
    private final Cache<String, Map<String, Object>> candidateResolutionCache = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(6, TimeUnit.HOURS).build();

    /**
     * Creates the durable AI job in its own transaction. Social-video completion first stores
     * the extracted spots and then calls this method; running out of AI credits must not roll back
     * those already-useful saved spots in the surrounding social-job transaction.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AiTripGenerationJob create(AiTripGenerateRequest request, UUID userId, String idempotencyKey, String locale) {
        validateRequest(request);
        request.setDestinations(AiTripStays.inTravelOrder(request.getDestinations()));
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? UUID.randomUUID().toString() : idempotencyKey.trim();
        String payload = json(request);
        String hash = sha256(payload);
        log.info("AI trip create: user={} city={} destinations={} pace={} locale={}", userId, request.getCityName(),
                request.getDestinations() == null ? 0 : request.getDestinations().size(), request.getPace(), locale);
        AiTripGenerationJob existing = mapper.findByUserAndKey(userId, key);
        if (existing != null) {
            log.info("AI trip create: idempotent hit, returning existing job {} (status={})", existing.getId(), existing.getStatus());
            if (!existing.getRequestHash().equals(hash)) throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Idempotency key was already used for another request");
            return existing;
        }
        if (mapper.findActiveByUser(userId) != null) {
            throw new BusinessException(ErrorConstant.AI_TASK_ALREADY_RUNNING, "An AI itinerary is already being generated");
        }
        quotaService.ensureCanGenerate(userId);
        AiTripGenerationJob job = new AiTripGenerationJob();
        job.setId(UUID.randomUUID()); job.setUserId(userId); job.setIdempotencyKey(key); job.setRequestHash(hash);
        job.setRequestPayload(payload); job.setLocale(normalizeLocale(locale)); job.setAttemptId(UUID.randomUUID().toString());
        job.setStatus("QUEUED"); job.setStage("QUEUED"); job.setProgress(0); job.setQuotaStatus("RESERVED");
        mapper.insertJob(job);
        AiTripGenerationEvent event = event(job, "QUEUED", "QUEUED", 0, "ai_trip.queued", Map.of());
        mapper.insertEvent(event);
        log.info("AI trip create: job {} QUEUED for user {} (attempt {})", job.getId(), userId, job.getAttemptId());
        return mapper.findById(job.getId());
    }

    public AiTripJobResponse get(UUID jobId, UUID userId) { return AiTripJobResponse.from(owned(jobId, userId)); }
    public AiTripJobResponse active(UUID userId) {
        AiTripGenerationJob job = mapper.findActiveByUser(userId);
        return job == null ? null : AiTripJobResponse.from(job);
    }
    public SseEmitter subscribe(UUID jobId, UUID userId, long afterId) { owned(jobId, userId); return sseService.subscribe(jobId, afterId); }

    @Transactional
    public void acceptEvent(UUID jobId, AiTripJobEventRequest request) {
        AiTripGenerationJob job = mapper.findByIdForUpdate(jobId);
        if (job == null || !job.getAttemptId().equals(request.getAttemptId()) || terminal(job.getStatus())) {
            log.info("AI trip event ignored for job {}: stage={} status={} (job={}, staleAttempt={})", jobId,
                    request.getStage(), request.getStatus(), job == null ? "missing" : job.getStatus(),
                    job != null && !job.getAttemptId().equals(request.getAttemptId()));
            return;
        }
        log.info("AI trip event: job {} stage={} status={} progress={}{}", jobId, request.getStage(), request.getStatus(),
                request.getProgress(), request.getErrorMessage() == null ? "" : " error=" + request.getErrorMessage());
        if ("FAILED".equals(request.getStatus()) || "CANCELLED".equals(request.getStatus())) {
            terminal(job, request.getStatus(), request.getErrorMessage());
            return;
        }
        int progress = Math.max(job.getProgress(), request.getProgress());
        mapper.updateProgress(jobId, job.getAttemptId(), "RUNNING", request.getStage(), progress, null);
        AiTripGenerationEvent event = event(job, request.getStage(), "RUNNING", progress,
                request.getMessageKey(), request.getParams() == null ? Map.of() : request.getParams());
        mapper.insertEvent(event); sseService.publish(event);
    }

    /** Owner of a job, for attributing the worker's AI call logs; null when the job is gone. */
    public UUID jobUserId(UUID jobId) {
        AiTripGenerationJob job = mapper.findById(jobId);
        return job == null ? null : job.getUserId();
    }

    /** Editable prompt rules for the AI worker: every active row under config label AI_TRIP. */
    public Map<String,String> promptConfig(UUID jobId, String attemptId) {
        verifyAttempt(mapper.findById(jobId), attemptId);
        Map<String,String> out = new LinkedHashMap<>();
        for (var c : appConfigRepository.findAdmin(null, "AI_TRIP", true, 200, 0)) out.put(c.getKey(), c.getValue());
        return out;
    }

    public List<Map<String,Object>> candidates(UUID jobId, String attemptId, AiTripCandidateQueryRequest request) {
        AiTripGenerationJob job = mapper.findById(jobId);
        verifyAttempt(job, attemptId);
        LocationImage area = destinationArea(request.getLocationImageId(), request.getLatitude(), request.getLongitude());
        List<Place> places = placeRepository.findActiveForAiInArea(request.getLatitude(), request.getLongitude(),
                CANDIDATE_RADIUS_KM, area, PlaceGroup.normalizeCodes(request.getPlaceGroups()), request.getLimit());
        List<Map<String,Object>> result = new ArrayList<>();
        for (Place p : places) result.add(catalogueRow(p));
        log.info("AI trip candidates: job {} groups={} area={} -> {} places", jobId, request.getPlaceGroups(),
                area == null ? null : area.getFullAddress(), result.size());
        return result;
    }

    /**
     * The destination's places travellers used most lately, as catalogue rows plus by how many
     * people: {@code tripsLast7Days} (distinct trip owners) / {@code checkinsLast7Days} (distinct
     * check-in users), the same over 30 days, and over a year as {@code plannedBy} /
     * {@code visitedBy}. Same tourist area and groups as
     * {@link #candidates}. Counted in people so one account cannot make a place hot, and only
     * places two different people used in a window are listed. Trips created by AI jobs or from a
     * Pengoo card are not counted, so the AI never reads its own earlier picks back as a trend.
     * A new destination returns nothing.
     */
    public List<Map<String,Object>> trending(UUID jobId, String attemptId, AiTripCandidateQueryRequest request) {
        verifyAttempt(mapper.findById(jobId), attemptId);
        LocationImage area = destinationArea(request.getLocationImageId(), request.getLatitude(), request.getLongitude());
        List<String> groups = PlaceGroup.normalizeCodes(request.getPlaceGroups());
        BigDecimal radiusMeters = CANDIDATE_RADIUS_KM.multiply(BigDecimal.valueOf(1000));
        Map<UUID, PlaceTrendingRow> week = new HashMap<>();
        Map<UUID, PlaceTrendingRow> month = new HashMap<>();
        for (PlaceTrendingRow row : placeRepository.findTrendingByTravellers(request.getLatitude(), request.getLongitude(),
                radiusMeters, groups, PlaceTrendingPeriod.WEEK.getDays(), TRENDING_PLACES_FOR_AI)) {
            week.put(row.getPlaceId(), row);
        }
        for (PlaceTrendingRow row : placeRepository.findTrendingByTravellers(request.getLatitude(), request.getLongitude(),
                radiusMeters, groups, PlaceTrendingPeriod.MONTH.getDays(), TRENDING_PLACES_FOR_AI)) {
            month.put(row.getPlaceId(), row);
        }
        // The year says which places travellers settle on; the week and the month only what is new.
        Map<UUID, PlaceTrendingRow> year = new HashMap<>();
        for (PlaceTrendingRow row : placeRepository.findTrendingByTravellers(request.getLatitude(), request.getLongitude(),
                radiusMeters, groups, PlaceTrendingPeriod.YEAR.getDays(), YEAR_PLACES_FOR_AI)) {
            year.put(row.getPlaceId(), row);
        }
        Set<UUID> ids = new LinkedHashSet<>(week.keySet());
        ids.addAll(month.keySet());
        ids.addAll(year.keySet());
        List<Map<String,Object>> result = new ArrayList<>();
        for (Place p : placeRepository.findActiveForAiInArea(request.getLatitude(), request.getLongitude(),
                CANDIDATE_RADIUS_KM, area, groups, new ArrayList<>(ids), ids.size())) {
            Map<String,Object> row = catalogueRow(p);
            PlaceTrendingRow w = week.get(p.getId());
            PlaceTrendingRow m = month.get(p.getId());
            int weekTrips = w == null ? 0 : w.getTripCount();
            int weekCheckins = w == null ? 0 : w.getCheckinCount();
            row.put("tripsLast7Days", weekTrips);
            row.put("checkinsLast7Days", weekCheckins);
            // A week's top place can miss the month's top list; the month still contains the week.
            row.put("tripsLast30Days", Math.max(weekTrips, m == null ? 0 : m.getTripCount()));
            row.put("checkinsLast30Days", Math.max(weekCheckins, m == null ? 0 : m.getCheckinCount()));
            PlaceTrendingRow y = year.get(p.getId());
            if (y != null) {
                row.put("plannedBy", y.getTripCount());
                row.put("visitedBy", y.getCheckinCount());
            }
            result.add(row);
        }
        log.info("AI trip trending: job {} groups={} area={} -> {} places ({} this week)", jobId, groups,
                area == null ? null : area.getFullAddress(), result.size(), week.size());
        return result;
    }

    /**
     * The travel regions of a destination picked as a whole country, so the worker can plan the
     * trip city by city. A country has one centre point (Malaysia's lies in the sea between the
     * peninsula and Borneo) and planning around it found no place at all. Each row carries how
     * many catalogue places the planner could use there. Empty when the destination is not a
     * COUNTRY row or the country has no regions.
     */
    public List<Map<String, Object>> countryRegions(UUID jobId, String attemptId, UUID locationImageId) {
        verifyAttempt(mapper.findById(jobId), attemptId);
        if (locationImageId == null || locationImageRepository == null) return List.of();
        Optional<LocationImage> picked = locationImageRepository.findById(locationImageId);
        if (picked.isEmpty() || picked.get().getKind() != com.ds.goroute.enums.LocationImageKind.COUNTRY) return List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (LocationImage region : locationImageRepository.findRegionsOfCountry(locationImageId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("locationImageId", region.getId());
            row.put("name", region.getFullAddress());
            row.put("latitude", region.getLatitude());
            row.put("longitude", region.getLongitude());
            row.put("coverageRadiusKm", region.getCoverageRadiusKm());
            row.put("priority", region.getPriority());
            row.put("placeCount", placeRepository.countActiveForAiInArea(region));
            rows.add(row);
        }
        log.info("AI trip country regions: job {} country={} -> {} regions", jobId, picked.get().getFullAddress(), rows.size());
        return rows;
    }

    /**
     * The tourist area a destination belongs to: the area it was picked from, otherwise the area
     * its coordinates fall in. Null outside every curated area (abroad), or in hand-built tests.
     *
     * <p>Planning inside one area rather than a radius is what keeps Hoi An out of a Da Nang trip:
     * since the 2025 merger Hoi An is part of Da Nang city, but travellers treat it as a
     * destination of its own, and the area table (not the province) encodes exactly that.
     */
    LocationImage destinationArea(UUID locationImageId, BigDecimal latitude, BigDecimal longitude) {
        if (locationImageRepository == null) return null;
        try {
            if (locationImageId != null) {
                Optional<LocationImage> picked = locationImageRepository.findById(locationImageId);
                // A whole country is not a tourist area: plan around the coordinates with no area.
                if (picked.isPresent()) {
                    return picked.get().getKind() == com.ds.goroute.enums.LocationImageKind.COUNTRY
                            ? null
                            : picked.get();
                }
            }
            return locationImageRepository.findAreaIdForPoint(latitude, longitude)
                    .flatMap(locationImageRepository::findById)
                    .orElse(null);
        } catch (RuntimeException e) {
            log.warn("AI trip: could not resolve the tourist area of {},{}: {}", latitude, longitude, e.getMessage());
            return null;
        }
    }

    /**
     * Resolve names discovered by cited Web research. Catalogue matches must be a unique exact
     * normalized title; otherwise Google Maps is asked through the scraper's HTTP search (a hit
     * whose Google place id is in the catalogue becomes that catalogue row, whatever its title),
     * and after it the requester's map provider (Goong or Mapbox) is queried
     * server-side and is accepted only when its returned canonical name is also an exact
     * normalized match near the destination.  An
     * unresolved row deliberately has no address or coordinates.
     */
    public List<Map<String, Object>> resolveCandidates(UUID jobId, String attemptId, AiTripCandidateResolutionRequest request) {
        AiTripGenerationJob job = mapper.findById(jobId);
        verifyAttempt(job, attemptId);
        if (request.getCandidates() == null || request.getCandidates().isEmpty()) return List.of();
        List<String> groups = PlaceGroup.normalizeCodes(request.getCandidates().stream()
                .map(AiTripCandidateResolutionRequest.Candidate::getPlaceGroup).toList());
        LocationImage area = destinationArea(request.getLocationImageId(), request.getLatitude(), request.getLongitude());
        List<Place> catalogue = placeRepository.findActiveForAiInArea(request.getLatitude(), request.getLongitude(),
                CANDIDATE_RADIUS_KM, area, groups, 500);
        PlaceLookupProviderType lookup = lookupProviderFor(job.getUserId(), request.getLatitude(), request.getLongitude());
        List<Map<String, Object>> resolved = new ArrayList<>();
        for (AiTripCandidateResolutionRequest.Candidate candidate : request.getCandidates()) {
            String key = lookup + "|" + resolutionKey(request, candidate);
            Map<String, Object> value = candidateResolutionCache.get(key,
                    ignored -> resolveCandidate(candidate, request.getLatitude(), request.getLongitude(), catalogue, area, lookup));
            Map<String, Object> row = new LinkedHashMap<>(value);
            row.put("candidateId", candidate.getCandidateId());
            resolved.add(row);
        }
        log.info("AI trip Web candidate resolution: job {} candidates={} resolved={}", jobId, resolved.size(),
                resolved.stream().filter(row -> Boolean.TRUE.equals(row.get("externalResolutionVerified")) || row.get("id") != null).count());
        return resolved;
    }

    private Map<String, Object> resolveCandidate(AiTripCandidateResolutionRequest.Candidate candidate, BigDecimal latitude,
                                                   BigDecimal longitude, List<Place> catalogue, LocationImage area,
                                                   PlaceLookupProviderType lookup) {
        List<Place> exact = catalogue.stream()
                .filter(place -> place.getPlaceGroup() == PlaceGroup.fromCode(candidate.getPlaceGroup()))
                .filter(place -> normalizedName(place.getTitle()).equals(normalizedName(candidate.getTitle())))
                .toList();
        if (exact.size() == 1) {
            Place place = exact.get(0);
            Map<String, Object> row = catalogueRow(place);
            row.put("resolvedBy", "CATALOGUE");
            row.put("resolutionStatus", "RESOLVED");
            row.put("externalResolutionVerified", false);
            return row;
        }
        Map<String, Object> google = resolveOnGoogleMaps(candidate, latitude, longitude, area);
        if (google != null) return google;
        Map<String, Object> external = resolveExternally(candidate, latitude, longitude, lookup);
        if (external != null) {
            return outsideArea(area, (BigDecimal) external.get("latitude"), (BigDecimal) external.get("longitude"))
                    ? outOfAreaRow(candidate) : external;
        }
        return unresolvedRow(candidate);
    }

    /**
     * Whether a map hit lies in another tourist area than the destination's. A point in no area
     * at all still counts as inside when it is within the destination area's own radius.
     */
    private boolean outsideArea(LocationImage area, BigDecimal latitude, BigDecimal longitude) {
        if (area == null || locationImageRepository == null || latitude == null || longitude == null) return false;
        Optional<UUID> hitArea;
        try {
            hitArea = locationImageRepository.findAreaIdForPoint(latitude, longitude);
        } catch (RuntimeException e) {
            return false;
        }
        if (hitArea.isPresent()) return !hitArea.get().equals(area.getId());
        if (area.getLatitude() == null || area.getLongitude() == null) return false;
        double radius = area.getCoverageRadiusKm() == null ? 30 : area.getCoverageRadiusKm().doubleValue();
        return haversineKm(area.getLatitude(), area.getLongitude(), latitude, longitude) > radius;
    }

    /** A Web discovery that resolved to another destination (Hoi An for a Da Nang trip); the worker drops it. */
    private Map<String, Object> outOfAreaRow(AiTripCandidateResolutionRequest.Candidate candidate) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", candidate.getTitle()); row.put("placeGroup", candidate.getPlaceGroup());
        row.put("resolutionStatus", "OUT_OF_AREA"); row.put("externalResolutionVerified", false);
        return row;
    }

    /**
     * One catalogue place as the planner reads it. Besides identity, location and ratings it
     * carries the facts that decide a plan but used to be guessed from the name: a short price
     * label, whitelisted "about" tags (breakfast, kids, wheelchair, veg, halal...) and dish names;
     * and how far the score can be relied on ({@code steady}, {@code conf}, {@code why}).
     */
    private Map<String, Object> catalogueRow(Place p) {
        Map<String,Object> row = new LinkedHashMap<>();
        row.put("id", p.getId()); row.put("googlePlaceId", p.getPlaceId()); row.put("title", p.getTitle()); row.put("address", p.getAddress());
        row.put("openHours", tree(p.getOpenHours())); row.put("latitude", p.getLatitude()); row.put("longitude", p.getLongitude());
        row.put("placeGroup", p.getPlaceGroup()); row.put("category", p.getCategory());
        row.put("subTypes", p.getSubTypes() != null ? List.of(p.getSubTypes()) : List.of()); row.put("reviewCount", p.getReviewCount());
        row.put("reviewRating", p.getReviewRating()); row.put("score", p.getPlaceOverallScore()); row.put("distanceKm", p.getDistance());
        row.put("visitDurationMinutes", p.getVisitDurationMinutes());
        // The free-text `descriptions` column is not sent: only the AI description.
        row.put("aiDescription", aiDescription(p));
        row.put("menuHighlights", com.ds.goroute.utils.PlaceAiFacts.menuHighlights(p.getMenu(), MENU_ITEMS_FOR_AI));
        row.put("priceRange", com.ds.goroute.utils.PlaceAiFacts.priceLabel(p.getPriceRange(), p.getAttributes()));
        row.put("tags", com.ds.goroute.utils.PlaceAiFacts.aboutTags(p.getAbout()));
        putConfidence(row, ReviewConfidence.of(p.getReviewRating(), p.getReviewCount(), p.getReviewsPerRating(),
                p.getTripUseCount(), p.getCheckinCount()));
        return row;
    }

    private static void putConfidence(Map<String, Object> row, ReviewConfidence confidence) {
        if (confidence.steady() != null) row.put("steady", confidence.steady());
        confidence.putInto(row);
    }

    /** The shared rule ({@link PlaceLookupRouter}); hand-built tests get it without a resolver. */
    private PlaceLookupProviderType lookupProviderFor(UUID userId, BigDecimal latitude, BigDecimal longitude) {
        PlaceLookupRouter router = placeLookupRouter != null ? placeLookupRouter
                : new PlaceLookupRouter(placeLookupProviders, null);
        return router.providerFor(userId, latitude, longitude);
    }

    /**
     * The first Google Maps hit that is the same venue by name, within 50 km: its catalogue row
     * when the catalogue has that Google place id and the place is active, otherwise a verified
     * location with Google's address and coordinates (or OUT_OF_AREA when it lies in another
     * tourist area). Null when Google has no such hit or gave no answer; never throws.
     */
    private Map<String, Object> resolveOnGoogleMaps(AiTripCandidateResolutionRequest.Candidate candidate,
                                                    BigDecimal latitude, BigDecimal longitude, LocationImage area) {
        if (googleMapsPlaceSearch == null) return null;
        try {
            for (com.ds.goroute.service.placelookup.GoogleMapsPlace hit : googleMapsPlaceSearch.search(
                    candidate.getTitle(), latitude, longitude, EXTERNAL_SEARCH_RADIUS_METERS, EXTERNAL_SEARCH_LIMIT)) {
                if (!com.ds.goroute.service.placelookup.GoogleMapsPlaceSearch.sameVenue(candidate.getTitle(), hit.name())
                        || haversineKm(latitude, longitude, hit.latitude(), hit.longitude()) > 50) continue;
                if (outsideArea(area, hit.latitude(), hit.longitude())) return outOfAreaRow(candidate);
                Place known = placeRepository.findByPlaceId(hit.placeId());
                if (known != null) {
                    if (known.getVisibilityStatus() != PlaceVisibilityStatus.ACTIVE) continue;
                    Map<String, Object> row = catalogueRow(known);
                    row.put("resolvedBy", "CATALOGUE");
                    row.put("resolutionStatus", "RESOLVED");
                    row.put("externalResolutionVerified", false);
                    return row;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("googlePlaceId", hit.placeId()); row.put("title", hit.name()); row.put("address", hit.address());
                row.put("latitude", hit.latitude()); row.put("longitude", hit.longitude());
                row.put("placeGroup", candidate.getPlaceGroup()); row.put("category", hit.category());
                row.put("reviewCount", hit.reviewCount()); row.put("reviewRating", hit.rating());
                // No votes per star and no app use for a place outside the catalogue: the count-based reasons only.
                putConfidence(row, ReviewConfidence.of(hit.rating(), hit.reviewCount(), null, null, null));
                row.put("resolvedBy", "GOOGLE_MAPS"); row.put("resolutionStatus", "RESOLVED");
                row.put("externalResolutionVerified", true);
                return row;
            }
        } catch (RuntimeException e) {
            log.warn("AI trip Google Maps resolver gave no answer for '{}': {}", candidate.getTitle(), e.getClass().getSimpleName());
        }
        return null;
    }

    private Map<String, Object> resolveExternally(AiTripCandidateResolutionRequest.Candidate candidate,
                                                  BigDecimal latitude, BigDecimal longitude,
                                                  PlaceLookupProviderType lookup) {
        PlaceLookupProvider provider = placeLookupProviders.get(lookup);
        try {
            List<PlaceHit> predictions = provider.searchText(new PlaceLookupQuery(candidate.getTitle(), latitude, longitude,
                    EXTERNAL_SEARCH_RADIUS_METERS, EXTERNAL_SEARCH_LIMIT));
            for (PlaceHit prediction : predictions) {
                if (!normalizedName(candidate.getTitle()).equals(normalizedName(prediction.name()))) continue;
                Optional<PlaceHit> detail = provider.getDetails(prediction.providerPlaceId());
                if (detail.isEmpty()) continue;
                PlaceHit place = detail.get();
                BigDecimal lat = place.latitude();
                BigDecimal lng = place.longitude();
                if (!normalizedName(candidate.getTitle()).equals(normalizedName(place.name())) || lat == null || lng == null
                        || haversineKm(latitude, longitude, lat, lng) > 50) continue;
                // Historical wire name: this carries a Goong or Mapbox ID, not a Google place ID (ISSUES.md).
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("googlePlaceId", prediction.providerPlaceId()); row.put("title", place.name()); row.put("address", place.address());
                row.put("latitude", lat); row.put("longitude", lng); row.put("placeGroup", candidate.getPlaceGroup());
                row.put("category", place.primaryType());
                row.put("resolvedBy", lookup.name()); row.put("resolutionStatus", "RESOLVED"); row.put("externalResolutionVerified", true);
                return row;
            }
        } catch (Exception e) {
            log.warn("AI trip {} resolver failed for '{}': {}", lookup, candidate.getTitle(), e.getMessage());
        }
        return null;
    }

    private Map<String, Object> unresolvedRow(AiTripCandidateResolutionRequest.Candidate candidate) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", candidate.getTitle()); row.put("placeGroup", candidate.getPlaceGroup());
        row.put("resolutionStatus", "UNRESOLVED"); row.put("externalResolutionVerified", false);
        return row;
    }

    private String resolutionKey(AiTripCandidateResolutionRequest request, AiTripCandidateResolutionRequest.Candidate candidate) {
        return normalizedName(candidate.getTitle()) + "|" + candidate.getPlaceGroup() + "|"
                + request.getLatitude().setScale(3, java.math.RoundingMode.HALF_UP) + "|" + request.getLongitude().setScale(3, java.math.RoundingMode.HALF_UP);
    }

    private String normalizedName(String value) {
        if (value == null) return "";
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{Alnum}]+", " ").trim().replaceAll("\\s+", " ");
    }

    private double haversineKm(BigDecimal aLat, BigDecimal aLng, BigDecimal bLat, BigDecimal bLng) {
        double dLat = Math.toRadians(bLat.doubleValue() - aLat.doubleValue());
        double dLng = Math.toRadians(bLng.doubleValue() - aLng.doubleValue());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(aLat.doubleValue()))
                * Math.cos(Math.toRadians(bLat.doubleValue())) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }

    @Transactional
    public UUID commit(UUID jobId, AiTripCommitRequest request) {
        AiTripGenerationJob job = mapper.findByIdForUpdate(jobId);
        verifyAttempt(job, request.getAttemptId());
        log.info("AI trip commit: job {} with {} items", jobId, request.getItems().size());
        if ("COMPLETED".equals(job.getStatus())) return job.getCreatedTripId();
        if (terminal(job.getStatus())) throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "AI job is already terminal");
        AiTripGenerateRequest original = read(job.getRequestPayload(), AiTripGenerateRequest.class);
        validateItems(original, request.getItems());
        List<AiTripDestinationRequest> stays = plannedStays(original, request.getDestinations());
        List<TripDestinationRequest> destinations = new ArrayList<>();
        for (int i=0; i<stays.size(); i++) {
            AiTripDestinationRequest d = stays.get(i);
            String name=d.getName()==null||d.getName().isBlank()?original.getCityName():d.getName();
            destinations.add(TripDestinationRequest.builder().name(name).address(name)
                    .lat(d.getLatitude()).lng(d.getLongitude()).orderIndex(i).startDate(d.getStartDate()).endDate(d.getEndDate()).isPrimary(i==0).build());
        }
        AiTripDestinationRequest first = stays.get(0);
        AiTripDestinationRequest last = stays.get(stays.size()-1);
        TripResponse trip = tripService.createTrip(CreateTripRequest.builder().name(original.getTripName() == null || original.getTripName().isBlank() ? original.getCityName() : original.getTripName())
                .startDate(first.getStartDate()).endDate(last.getEndDate()).destination(original.getCityName())
                .destinationLat(first.getLatitude()).destinationLng(first.getLongitude()).destinations(destinations)
                .budget(original.getBudgetMax()).currency(original.getBudgetCurrency()).build(), job.getUserId(),
                // The balance was checked when the job started; refusing now would leave the AI bill paid
                // and nothing saved.
                TripCreationCharge.ALLOW_OVERDRAFT);
        if (tripPreferenceService != null) {
            tripPreferenceService.save(trip.getId(), tripPreferenceService.fromAiRequest(original), TripPreference.SOURCE_AI);
        }
        if (request.getTripDescription() != null) tripService.updateTrip(trip.getId(), UpdateTripRequest.builder().description(request.getTripDescription()).build(), job.getUserId());
        Map<String, String> mapboxIds = socialMapboxIds(original);
        for (AiTripCommitRequest.Item item : request.getItems()) {
            Activity activity = toActivity(item, trip.getId(), job.getUserId());
            if (activity.getPlaceRefId() == null && item.getSourceSocialCandidateRef() != null) {
                activity.setMapboxId(trunc(mapboxIds.get(item.getSourceSocialCandidateRef()), 255));
            }
            activityRepository.insert(activity);
        }
        // Re-orders each day by travel before the trip is shown (straight-line, no map bill).
        if (newTripRebalancer != null) newTripRebalancer.rebalance(trip.getId(), job.getUserId());
        // After the commit, in the background: stops saved without a catalogue place are looked up
        // on Google Maps and linked (or their place imported).
        if (activityPlaceLinker != null) activityPlaceLinker.linkTripLater(trip.getId());
        int completed = mapper.markCompleted(jobId, job.getAttemptId(), trip.getId());
        log.info("AI trip commit: job {} COMPLETED -> trip {}", jobId, trip.getId());
        AiTripGenerationEvent event = event(job, "COMPLETED", "COMPLETED", 100, "ai_trip.completed", Map.of("tripId", trip.getId()));
        mapper.insertEvent(event); sseService.publish(event);
        if (completed == 1) {
            // "source" picks the wording: only a plan built from a social video says "from the video".
            boolean fromVideo = original.getSocialContext() != null && !original.getSocialContext().isEmpty();
            notificationService.createNotification(
                    job.getUserId(), trip.getId(), NotificationType.AI_TRIP_CREATED,
                    null, null,
                    Map.of("tripId", trip.getId().toString(), "deepLink", "/trip/" + trip.getId(),
                            "source", fromVideo ? "VIDEO" : "AI"),
                    null);
        }
        return trip.getId();
    }

    @Transactional public void cancel(UUID jobId, UUID userId) { AiTripGenerationJob job=owned(jobId,userId); terminal(job,"CANCELLED",null); }
    @Transactional public void fail(UUID jobId, String error) { AiTripGenerationJob job=mapper.findByIdForUpdate(jobId); if(job!=null&&!terminal(job.getStatus())) terminal(job,"FAILED",error); }

    private void terminal(AiTripGenerationJob job, String status, String error) {
        log.info("AI trip terminal: job {} -> {}{}", job.getId(), status, error == null ? "" : " (" + error + ")");
        // A run that failed on our side, or that the user cancelled, gives its credits back; one the
        // worker stopped because the user ran out of credit (CREDIT_EXHAUSTED) keeps the charges.
        if (mapper.markTerminalAndRelease(job.getId(), status, error) == 1
                && (error == null || !error.startsWith(CREDIT_EXHAUSTED))) {
            credits.refundTask(job.getUserId(), job.getId().toString(), "AI trip " + status.toLowerCase(Locale.ROOT));
        }
        // The app tells "credit ran out" apart from a failure by this reason, without fetching the job.
        Map<String, Object> params = error != null && error.startsWith(CREDIT_EXHAUSTED)
                ? Map.of("reason", CREDIT_EXHAUSTED) : Map.of();
        AiTripGenerationEvent event=event(job,status,status,job.getProgress(),"ai_trip."+status.toLowerCase(Locale.ROOT),params);
        mapper.insertEvent(event); sseService.publish(event);
    }
    private Activity toActivity(AiTripCommitRequest.Item i, UUID tripId, UUID userId) {
        Place p = i.getPlaceId()==null ? null : placeRepository.findById(i.getPlaceId()).filter(x -> x.getVisibilityStatus()==PlaceVisibilityStatus.ACTIVE).orElseThrow(() -> new BusinessException(ErrorConstant.INVALID_PARAMETERS,"Selected place is unavailable"));
        boolean transport="TRANSPORT".equals(i.getType());
        TransportMode mode=null; if (i.getTransportMode()!=null) try { mode=TransportMode.valueOf(i.getTransportMode()); } catch(Exception e){ throw new BusinessException(ErrorConstant.INVALID_PARAMETERS,"Invalid transport mode"); }
        // places.title is VARCHAR(500) but activities.name is VARCHAR(255): a long Google Maps
        // title (or a transport label built from it) must be truncated, not fail the whole commit.
        // The worker names the resolver that verified the location (GOONG or MAPBOX).
        boolean unresolvedWebCandidate = i.getCandidateId() != null && i.getCandidateId().startsWith("web:")
                && (i.getExternalPlaceResolution() == null || i.getExternalPlaceResolution().isBlank());
        String address = p != null && p.getAddress() != null && !p.getAddress().isBlank()
                ? p.getAddress() : unresolvedWebCandidate ? null : i.getAddress();
        BigDecimal latitude = p != null && p.getLatitude() != null ? p.getLatitude() : unresolvedWebCandidate ? null : i.getLatitude();
        BigDecimal longitude = p != null && p.getLongitude() != null ? p.getLongitude() : unresolvedWebCandidate ? null : i.getLongitude();
        return Activity.builder().id(UUID.randomUUID()).tripId(tripId).dayNumber(i.getDayNumber()).sortOrder(i.getSortOrder())
                .placeRefId(p==null?null:p.getId()).placeId(p==null?null:p.getPlaceId()).name(trunc(i.getName(),255))
                .address(trunc(address,500)).lat(latitude).lng(longitude)
                .endAddress(transport?trunc(i.getEndAddress(),500):null).endLat(transport?i.getEndLatitude():null).endLng(transport?i.getEndLongitude():null)
                .startTime(i.getStartTime()).endTime(i.getEndTime()).endDayNumber(i.getEndDayNumber()).category(transport?"transport":trunc(i.getCategory(),50))
                .transportMode(mode).durationToNext(trunc(i.getDurationToNext(),64)).durationValueToNext(i.getDurationValueToNext())
                .distanceToNext(trunc(i.getDistanceToNext(),64)).distanceValueToNext(i.getDistanceValueToNext())
                .description(i.getDescription()).notes(i.getNotes()).status(ActivityStatus.CONFIRMED).addedBy(userId)
                .optionGroupId(trunc(i.getOptionGroupId(), 128)).optionIndex(i.getOptionIndex()).relation(trunc(i.getRelation(), 32))
                .sourceSocialJobId(uuid(i.getSourceSocialJobId())).sourceSocialCandidateRef(trunc(i.getSourceSocialCandidateRef(), 128))
                .build();
    }
    /** Social candidate ref to the Mapbox id the video's place search found for it. */
    private static Map<String, String> socialMapboxIds(AiTripGenerateRequest request) {
        Map<String, String> ids = new HashMap<>();
        Object candidates = request.getSocialContext() == null ? null : request.getSocialContext().get("candidates");
        if (!(candidates instanceof List<?> rows)) return ids;
        for (Object row : rows) {
            if (row instanceof Map<?, ?> map && map.get("candidateId") instanceof String ref
                    && map.get("mapboxId") instanceof String mapboxId && !mapboxId.isBlank()) {
                ids.put(ref, mapboxId);
            }
        }
        return ids;
    }
    private String trunc(String s, int max) {
        if (s == null || s.length() <= max) return s;
        return s.substring(0, max - 1) + "…";
    }
    /**
     * The worker's city stays when they are a usable replacement for the requested destinations:
     * located, in date order, and exactly covering the requested dates. Anything else keeps the
     * request's own destinations, so a bad list can only lose the split, never the trip.
     */
    static List<AiTripDestinationRequest> plannedStays(AiTripGenerateRequest original, List<AiTripDestinationRequest> planned) {
        List<AiTripDestinationRequest> requested = original.getDestinations();
        if (planned == null || planned.isEmpty()) return requested;
        LocalDate start = requested.get(0).getStartDate();
        LocalDate end = requested.get(requested.size() - 1).getEndDate();
        LocalDate previousStart = null;
        for (AiTripDestinationRequest d : planned) {
            if (d.getLatitude() == null || d.getLongitude() == null || d.getStartDate() == null || d.getEndDate() == null
                    || d.getEndDate().isBefore(d.getStartDate()) || d.getStartDate().isBefore(start) || d.getEndDate().isAfter(end)
                    || (previousStart != null && d.getStartDate().isBefore(previousStart))) {
                log.warn("AI trip commit: planned stays ignored, {} is not a stay inside {}..{}", d.getName(), start, end);
                return requested;
            }
            previousStart = d.getStartDate();
        }
        if (!planned.get(0).getStartDate().equals(start) || !planned.get(planned.size() - 1).getEndDate().equals(end)) {
            log.warn("AI trip commit: planned stays ignored, they do not cover {}..{}", start, end);
            return requested;
        }
        return planned;
    }

    private void validateItems(AiTripGenerateRequest r, List<AiTripCommitRequest.Item> items) {
        int days = (int) ChronoUnit.DAYS.between(
                r.getDestinations().get(0).getStartDate(),
                r.getDestinations().get(r.getDestinations().size() - 1).getEndDate()) + 1;
        Map<Integer, LocalTime> ends = new HashMap<>();
        Map<Integer, Map<String, LocalTime>> optionEnds = new HashMap<>();
        for (var item : items) {
            if (item.getDayNumber() < 1 || item.getDayNumber() > days) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Activity day is outside trip");
            }
            if (item.getStartTime() != null && item.getEndTime() != null
                    && item.getEndDayNumber() == null && !item.getEndTime().isAfter(item.getStartTime())) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Invalid activity time");
            }
            String optionGroup = item.getOptionGroupId();
            if (optionGroup != null) optionGroup = optionGroup.trim();
            if (optionGroup != null && optionGroup.isBlank()) optionGroup = null;
            LocalTime optionEnd = optionGroup == null ? null
                    : optionEnds.computeIfAbsent(item.getDayNumber(), ignored -> new HashMap<>()).get(optionGroup);
            LocalTime previousEnd = ends.get(item.getDayNumber());
            if (previousEnd != null && item.getStartTime() != null
                    && item.getStartTime().isBefore(previousEnd)
                    && optionEnd == null) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Activities overlap");
            }
            if (item.getEndTime() != null) {
                LocalTime end = item.getEndTime();
                if (optionGroup != null) {
                    optionEnds.get(item.getDayNumber()).merge(optionGroup, end,
                            (left, right) -> left.isAfter(right) ? left : right);
                }
                LocalTime currentEnd = ends.get(item.getDayNumber());
                if (currentEnd == null || end.isAfter(currentEnd)) ends.put(item.getDayNumber(), end);
            }
            if ("PLACE_VISIT".equals(item.getType()) && item.getPlaceId() == null) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Place visit needs placeId");
            }
        }
    }
    private UUID uuid(String value) {
        if (value == null || value.isBlank()) return null;
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException ignored) { return null; }
    }
    private void validateRequest(AiTripGenerateRequest r) {
        if (r.getDestinations() == null || r.getDestinations().isEmpty()) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "At least one destination is required");
        }
        boolean social = r.getSocialContext() != null;
        for (var destination : r.getDestinations()) {
            if ((!social && (destination.getLatitude() == null || destination.getLongitude() == null))
                    || destination.getStartDate() == null || destination.getEndDate() == null) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Destination coordinates and dates are required");
            }
            if (destination.getEndDate().isBefore(destination.getStartDate())) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Destination end date must not be before its start date");
            }
        }
    }
    private AiTripGenerationJob owned(UUID id,UUID user){ AiTripGenerationJob j=mapper.findById(id); if(j==null||!j.getUserId().equals(user)) throw new BusinessException(ErrorConstant.INVALID_PARAMETERS,"AI job not found"); return j; }
    private void verifyAttempt(AiTripGenerationJob j,String a){ if(j==null||!Objects.equals(j.getAttemptId(),a)) throw new BusinessException(ErrorConstant.INVALID_PARAMETERS,"Stale AI job attempt"); }
    private boolean terminal(String s){return Set.of("COMPLETED","FAILED","CANCELLED").contains(s);}
    private AiTripGenerationEvent event(AiTripGenerationJob j,String stage,String status,int progress,String key,Map<String,Object> params){AiTripGenerationEvent e=new AiTripGenerationEvent();e.setJobId(j.getId());e.setAttemptId(j.getAttemptId());e.setStage(stage);e.setStatus(status);e.setProgress(progress);e.setMessageKey(key);e.setParams(json(params));return e;}
    private String normalizeLocale(String s){return s!=null&&s.toLowerCase().startsWith("vi")?"vi":"en";}
    private String aiDescription(Place p){return p.getAiDescription()==null||p.getAiDescription().isBlank()?null:p.getAiDescription();}
    private Object tree(String raw){try{return raw==null?null:objectMapper.readValue(raw,new TypeReference<Object>(){});}catch(Exception e){return null;}}
    private <T>T read(String raw,Class<T> type){try{return objectMapper.readValue(raw,type);}catch(Exception e){throw new IllegalStateException(e);}}
    private String json(Object x){try{return objectMapper.writeValueAsString(x);}catch(Exception e){throw new IllegalStateException(e);}}
    private String sha256(String x){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(x.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
