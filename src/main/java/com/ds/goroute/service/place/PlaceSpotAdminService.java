package com.ds.goroute.service.place;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.ApprovePlaceSpotRequest;
import com.ds.goroute.dto.response.AdminPlaceSpotResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlaceSpot;
import com.ds.goroute.entity.User;
import com.ds.goroute.entity.UserCheckin;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.PlaceContributorRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.PlaceSpotRepository;
import com.ds.goroute.repository.UserCheckinRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.CheckinClusterAdminService;
import com.ds.goroute.service.GeoService;
import com.ds.goroute.service.NotificationService;
import com.ds.goroute.service.PlaceService;
import com.ds.goroute.service.ReviewScoringService;
import com.ds.goroute.service.StarService;
import com.ds.goroute.service.checkin.CheckinReviewConverter;
import com.ds.goroute.service.checkin.LocationKeyFactory;
import com.ds.goroute.type.NotificationType;
import com.ds.goroute.type.PlaceSpotKind;
import com.ds.goroute.type.PlaceSpotStatus;
import com.ds.goroute.type.PlaceVisibilityStatus;
import com.ds.goroute.utils.JsonUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Console review of place spots (epic 09 S06). Approval creates the place the same way a
 * check-in cluster Promote does (CheckinClusterAdminServiceImpl): a {@code places} row with its
 * own namespace, visibility ACTIVE, ward from GeoService, and the source check-in's cluster
 * attached through {@link CheckinClusterAdminService#attachLocationToPlace}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlaceSpotAdminService {

    /** places.place_id of a place created from a spot. */
    public static final String SPOT_PLACE_NAMESPACE = "goroute:spot:";
    public static final String STAR_TYPE = "PLACE_SPOT";
    public static final int MAX_PAGE_SIZE = 100;
    static final double DETAIL_PLACE_RADIUS_METERS = 300;
    static final double DETAIL_PENDING_RADIUS_METERS = 200;

    private final PlaceSpotRepository spotRepository;
    private final PlaceSpotSupport support;
    private final PlaceRepository placeRepository;
    private final UserRepository userRepository;
    private final UserCheckinRepository checkinRepository;
    private final PlaceContributorRepository contributorRepository;
    private final CheckinClusterAdminService clusterService;
    private final CheckinReviewConverter reviewConverter;
    private final ReviewScoringService scoringService;
    private final LocationKeyFactory locationKeyFactory;
    private final GeoService geoService;
    private final StarService starService;
    private final NotificationService notificationService;
    private final PlaceService placeService;

    Clock clock = Clock.systemDefaultZone();

    @Transactional(readOnly = true)
    public PageResponse<AdminPlaceSpotResponse> list(PlaceSpotStatus status, PlaceSpotKind kind, String q,
                                                     int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(MAX_PAGE_SIZE, size));
        String query = q == null || q.isBlank() ? null : q.trim();
        List<PlaceSpot> rows = spotRepository.findAdminPage(status, kind, query, safeSize, safePage * safeSize);
        Map<UUID, String> placeNames = PlaceSpotService.placeNames(placeRepository, rows);
        Map<UUID, User> users = users(rows);
        List<AdminPlaceSpotResponse> items = rows.stream()
                .<AdminPlaceSpotResponse>map(row -> response(row, placeNames.get(row.getPlaceId()), users.get(row.getUserId())).build())
                .toList();
        return PageResponse.of(items, spotRepository.countAdmin(status, kind, query), safePage, safeSize);
    }

    @Transactional(readOnly = true)
    public AdminPlaceSpotResponse detail(UUID spotId) {
        PlaceSpot spot = spotRepository.findById(spotId).orElseThrow(PlaceSpotAdminService::notFound);
        Map<UUID, String> placeNames = PlaceSpotService.placeNames(placeRepository, List.of(spot));
        User user = userRepository.findById(spot.getUserId()).orElse(null);
        String locationKey = locationKey(spot);
        return response(spot, placeNames.get(spot.getPlaceId()), user)
                .nearbyPlaces(support.nearbyPlaces(spot.getLatitude(), spot.getLongitude(),
                        DETAIL_PLACE_RADIUS_METERS, spot.getName(), false))
                .nearbyPending(support.nearbyPending(spot.getLatitude(), spot.getLongitude(),
                        DETAIL_PENDING_RADIUS_METERS, null, spot.getId()))
                .clusterCheckinCount(locationKey == null ? 0L : spotRepository.countCheckinsWithLocationKey(locationKey))
                .build();
    }

    /** Creates the place "goroute:spot:{id}" and credits the submitter. */
    @Transactional
    public AdminPlaceSpotResponse approve(UUID operatorId, UUID spotId, ApprovePlaceSpotRequest request) {
        ApprovePlaceSpotRequest edits = request == null ? new ApprovePlaceSpotRequest() : request;
        PlaceSpot spot = requirePending(spotRepository.lock(spotId).orElseThrow(PlaceSpotAdminService::notFound));
        PlaceSpotKind kind = edits.getKind() == null ? spot.getKind() : edits.getKind();
        String name = edits.getName() == null || edits.getName().isBlank() ? spot.getName() : edits.getName().trim();
        double latitude = edits.getLatitude() == null ? spot.getLatitude() : edits.getLatitude();
        double longitude = edits.getLongitude() == null ? spot.getLongitude() : edits.getLongitude();
        List<String> photos = PlaceSpotSupport.photos(spot);
        LocalDateTime now = LocalDateTime.now(clock);
        UUID newPlaceId = UUID.randomUUID();
        // The conditional UPDATE comes first: of two concurrent clicks only one gets past it,
        // so the place, the review, the credit and the Star are written once.
        decide(spot, PlaceSpotStatus.APPROVED, newPlaceId, null, operatorId, now);

        Place place = Place.builder()
                .id(newPlaceId)
                .placeId(SPOT_PLACE_NAMESPACE + spot.getId())
                .title(name)
                .placeGroup(edits.getGroup() == null ? kind.defaultGroup() : edits.getGroup())
                .category(kind.categoryLabel())
                .address(edits.getAddress() == null || edits.getAddress().isBlank()
                        ? spot.getAddressLabel() : edits.getAddress().trim())
                .latitude(BigDecimal.valueOf(latitude))
                .longitude(BigDecimal.valueOf(longitude))
                .verificationRadiusMeters(kind == PlaceSpotKind.AREA ? spot.getRadiusMeters() : null)
                .descriptions(spot.getDescription())
                .thumbnail(photos.isEmpty() ? null : photos.get(0))
                .images(photos.isEmpty() ? null : JsonUtils.toJson(photos.stream()
                        .map(url -> Map.of("title", "", "image", url)).toList()))
                .visibilityStatus(PlaceVisibilityStatus.ACTIVE)
                .reviewCount(0)
                .createdAt(now)
                .updatedAt(now)
                .build();
        placeRepository.insert(place);
        geoService.assignPlaceWard(place.getId());

        attachToPlace(spot, place.getId());
        afterCommit(place.getId(), () -> notifySubmitter(spot, place.getId(), name, true, null, operatorId));
        return detail(spotId);
    }

    /** Attaches the spot to a place already in the catalogue. */
    @Transactional
    public AdminPlaceSpotResponse merge(UUID operatorId, UUID spotId, UUID placeId) {
        PlaceSpot spot = requirePending(spotRepository.lock(spotId).orElseThrow(PlaceSpotAdminService::notFound));
        Place place = placeRepository.findById(placeId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.PLACE_NOT_FOUND, "Place not found"));
        decide(spot, PlaceSpotStatus.MERGED, placeId, null, operatorId, LocalDateTime.now(clock));
        attachToPlace(spot, placeId);
        afterCommit(placeId, () -> notifySubmitter(spot, placeId, place.getTitle(), true, null, operatorId));
        return detail(spotId);
    }

    @Transactional
    public AdminPlaceSpotResponse reject(UUID operatorId, UUID spotId, String reason) {
        PlaceSpot spot = requirePending(spotRepository.lock(spotId).orElseThrow(PlaceSpotAdminService::notFound));
        String trimmed = reason == null || reason.isBlank() ? null : reason.trim();
        decide(spot, PlaceSpotStatus.REJECTED, null, trimmed, operatorId, LocalDateTime.now(clock));
        afterCommit(null, () -> notifySubmitter(spot, null, spot.getName(), false, trimmed, operatorId));
        return detail(spotId);
    }

    /**
     * What approval and merge share: the source check-in's cluster goes to the place (the same
     * step as a cluster Promote), the submitter's score becomes their review -- after the
     * cluster, so their latest opinion wins -- and they are credited and rewarded once.
     */
    private void attachToPlace(PlaceSpot spot, UUID placeId) {
        String locationKey = locationKey(spot);
        if (locationKey != null) {
            clusterService.attachLocationToPlace(locationKey, placeId);
        }
        if (spot.getOverallRating() != null) {
            UserCheckin asRated = UserCheckin.builder()
                    .userId(spot.getUserId())
                    .overallRating(spot.getOverallRating())
                    .caption(spot.getReviewText())
                    .latitude(BigDecimal.valueOf(spot.getLatitude()))
                    .longitude(BigDecimal.valueOf(spot.getLongitude()))
                    .createdAt(spot.getCreatedAt())
                    .build();
            reviewConverter.convert(asRated, placeId, PlaceSpotSupport.photos(spot));
            scoringService.recalculatePlaceScores(placeId);
        }
        contributorRepository.credit(placeId, spot.getUserId());
        starService.grant(spot.getUserId(), 1, STAR_TYPE, "place_spot:" + spot.getId(),
                "Your new place spot was approved");
    }

    /**
     * The cluster key of the spot: its source check-in's key when it has one, otherwise the key a
     * check-in at the pin would get. Null when the source check-in already has a place ("p:").
     */
    String locationKey(PlaceSpot spot) {
        if (spot.getCheckinId() != null) {
            Optional<UserCheckin> checkin = checkinRepository.findById(spot.getCheckinId());
            if (checkin.isPresent() && checkin.get().getLocationKey() != null) {
                String key = checkin.get().getLocationKey();
                return key.startsWith("p:") ? null : key;
            }
        }
        return locationKeyFactory.forCoordinates(BigDecimal.valueOf(spot.getLatitude()),
                BigDecimal.valueOf(spot.getLongitude()));
    }

    private void decide(PlaceSpot spot, PlaceSpotStatus status, UUID placeId, String reason, UUID operatorId,
                        LocalDateTime now) {
        if (!spotRepository.decide(spot.getId(), status, placeId, reason, operatorId, now)) {
            throw new BusinessException(ErrorConstant.ALREADY_PROCESSED, "Only a pending spot can be decided");
        }
    }

    /**
     * After commit, each on its own: the new or changed place reaches the search index (the
     * 5-minute hash sync would get there too, this makes it immediate) and the submitter is told.
     */
    private void afterCommit(UUID placeId, Runnable notify) {
        List<Runnable> steps = List.of(
                () -> {
                    if (placeId != null) {
                        placeService.reindexPlace(placeId);
                        placeService.evictSearchCache();
                    }
                },
                notify);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            steps.forEach(PlaceSpotAdminService::runLogged);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                steps.forEach(PlaceSpotAdminService::runLogged);
            }
        });
    }

    private void notifySubmitter(PlaceSpot spot, UUID placeId, String placeName, boolean accepted, String reason,
                                 UUID operatorId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("spotId", spot.getId().toString());
        if (placeId != null) {
            data.put("placeId", placeId.toString());
            data.put("deepLink", "/place/" + placeId);
        }
        String title = accepted ? "Địa điểm bạn gửi đã được thêm" : "Địa điểm bạn gửi chưa được thêm";
        String body = accepted
                ? "\"" + placeName + "\" giờ đã có trên OnDetour. Cảm ơn bạn đã đóng góp!"
                : "\"" + placeName + "\" chưa được thêm vào danh mục"
                        + (reason == null ? "." : ": " + reason);
        notificationService.createNotification(spot.getUserId(), null, NotificationType.ADMIN_MESSAGE, title, body,
                data, operatorId);
    }

    private static void runLogged(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException exception) {
            log.warn("After-decision step of a place spot failed: {}", exception.getMessage(), exception);
        }
    }

    private AdminPlaceSpotResponse.AdminPlaceSpotResponseBuilder<?, ?> response(PlaceSpot spot, String placeName,
                                                                               User user) {
        AdminPlaceSpotResponse.AdminPlaceSpotResponseBuilder<?, ?> builder = support.fill(
                AdminPlaceSpotResponse.builder(), spot, placeName);
        return builder.userId(spot.getUserId())
                .userDisplayName(user == null ? null : user.getFullName())
                .username(user == null ? null : user.getUsername())
                .avatarUrl(user == null ? null : user.getAvatarUrl())
                .checkinId(spot.getCheckinId());
    }

    private Map<UUID, User> users(List<PlaceSpot> rows) {
        List<UUID> ids = rows.stream().map(PlaceSpot::getUserId).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userRepository.findByIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorConstant.NOT_FOUND, "Spot not found");
    }

    private static PlaceSpot requirePending(PlaceSpot spot) {
        if (spot.getStatus() != PlaceSpotStatus.PENDING) {
            throw new BusinessException(ErrorConstant.ALREADY_PROCESSED, "Only a pending spot can be decided");
        }
        return spot;
    }
}
