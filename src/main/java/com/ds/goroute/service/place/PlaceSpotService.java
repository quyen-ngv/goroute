package com.ds.goroute.service.place;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.CheckPlaceSpotRequest;
import com.ds.goroute.dto.request.CreatePlaceSpotRequest;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.dto.response.PlaceSpotCheckResponse;
import com.ds.goroute.dto.response.PlaceSpotResponse;
import com.ds.goroute.entity.PlaceSpot;
import com.ds.goroute.entity.UserCheckin;
import com.ds.goroute.entity.Ward;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.PlaceSpotRepository;
import com.ds.goroute.repository.UserCheckinRepository;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.GeoService;
import com.ds.goroute.service.StorageService;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.PlaceSpotKind;
import com.ds.goroute.type.PlaceSpotStatus;
import com.ds.goroute.utils.JsonUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The app side of place spots (epic 09 S06): places Google Maps does not have. A spot never
 * writes into {@code places}; an operator decides it in the console (PlaceSpotAdminService).
 */
@Service
@RequiredArgsConstructor
public class PlaceSpotService {

    public static final int MAX_PAGE_SIZE = 50;
    public static final int MAX_PHOTOS = 10;
    public static final int DEFAULT_AREA_RADIUS_METERS = 300;
    /** Catalogue places shown to the user around a pin. */
    static final double CHECK_PLACE_RADIUS_METERS = 150;
    /** Other people's pending spots shown around a pin. */
    static final double CHECK_PENDING_RADIUS_METERS = 100;

    private final PlaceSpotRepository spotRepository;
    private final PlaceSpotSupport support;
    private final GeoService geoService;
    private final UserCheckinRepository checkinRepository;
    private final PlaceRepository placeRepository;
    private final BusinessConfigService config;
    private final StorageService storageService;
    private final BetaAccessService betaAccess;

    Clock clock = Clock.systemDefaultZone();

    @Transactional(readOnly = true)
    public PlaceSpotCheckResponse check(UUID userId, CheckPlaceSpotRequest request) {
        double latitude = request.getLatitude();
        double longitude = request.getLongitude();
        Optional<Ward> ward = geoService.resolveWard(BigDecimal.valueOf(latitude), BigDecimal.valueOf(longitude));
        return PlaceSpotCheckResponse.builder()
                .nearbyPlaces(support.nearbyPlaces(latitude, longitude, CHECK_PLACE_RADIUS_METERS,
                        request.getName(), true))
                .nearbyPending(support.nearbyPending(latitude, longitude, CHECK_PENDING_RADIUS_METERS, userId, null))
                .ward(ward.map(found -> new PlaceSpotCheckResponse.GeoName(found.getCode(), wardName(found)))
                        .orElse(null))
                .province(ward.filter(found -> found.getProvinceCode() != null)
                        .map(found -> new PlaceSpotCheckResponse.GeoName(found.getProvinceCode(),
                                found.getProvinceName()))
                        .orElse(null))
                .addressLabel(ward.map(PlaceSpotService::addressLabel).orElse(null))
                .remainingToday((int) Math.max(0, dailyLimit() - submittedToday(userId)))
                .enabled(isEnabled(userId))
                .build();
    }

    @Transactional
    public PlaceSpotResponse create(UUID userId, CreatePlaceSpotRequest request) {
        if (!isEnabled(userId)) {
            throw new BusinessException(ErrorConstant.PLACE_SPOT_DISABLED);
        }
        if (submittedToday(userId) >= dailyLimit()) {
            throw new BusinessException(ErrorConstant.PLACE_SPOT_DAILY_LIMIT);
        }
        if (request.getCheckinId() != null) {
            UserCheckin checkin = checkinRepository.findById(request.getCheckinId())
                    .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Check-in not found"));
            if (!userId.equals(checkin.getUserId())) {
                throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Not your check-in");
            }
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Optional<Ward> ward = geoService.resolveWard(BigDecimal.valueOf(request.getLatitude()),
                BigDecimal.valueOf(request.getLongitude()));
        String reviewText = blankToNull(request.getReviewText());
        PlaceSpot spot = PlaceSpot.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .name(request.getName().trim())
                .kind(request.getKind())
                .status(PlaceSpotStatus.PENDING)
                .latitude(request.getLatitude())
                .longitude(request.getLongitude())
                .radiusMeters(request.getKind() == PlaceSpotKind.AREA
                        ? (request.getRadiusMeters() == null ? DEFAULT_AREA_RADIUS_METERS : request.getRadiusMeters())
                        : null)
                .description(blankToNull(request.getDescription()))
                .overallRating(request.getOverallRating())
                // Kept even without a score; only a scored spot becomes a review on approval.
                .reviewText(reviewText)
                .photos(JsonUtils.toJson(storagePhotos(request.getPhotos())))
                .checkinId(request.getCheckinId())
                .wardCode(ward.map(Ward::getCode).orElse(null))
                .wardName(ward.map(PlaceSpotService::wardName).orElse(null))
                .provinceCode(ward.map(Ward::getProvinceCode).orElse(null))
                .provinceName(ward.map(Ward::getProvinceName).orElse(null))
                .addressLabel(ward.map(PlaceSpotService::addressLabel).orElse(null))
                .createdAt(now)
                .updatedAt(now)
                .build();
        spotRepository.insert(spot);
        return support.fill(PlaceSpotResponse.builder(), spot, null).build();
    }

    @Transactional(readOnly = true)
    public PageResponse<PlaceSpotResponse> mine(UUID userId, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(MAX_PAGE_SIZE, size));
        List<PlaceSpot> rows = spotRepository.findByUser(userId, safeSize, safePage * safeSize);
        Map<UUID, String> names = placeNames(placeRepository, rows);
        List<PlaceSpotResponse> items = rows.stream()
                .<PlaceSpotResponse>map(row -> support.fill(PlaceSpotResponse.builder(), row, names.get(row.getPlaceId())).build())
                .toList();
        return PageResponse.of(items, spotRepository.countByUser(userId), safePage, safeSize);
    }

    /** Only the author, only while PENDING: 404 missing, 403 someone else's, 409 already decided. */
    @Transactional
    public void cancel(UUID userId, UUID spotId) {
        PlaceSpot spot = spotRepository.findById(spotId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Spot not found"));
        if (!userId.equals(spot.getUserId())) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, "Not your spot");
        }
        if (spot.getStatus() != PlaceSpotStatus.PENDING
                || !spotRepository.cancel(spotId, userId, LocalDateTime.now(clock))) {
            throw new BusinessException(ErrorConstant.ALREADY_PROCESSED, "Only a pending spot can be cancelled");
        }
    }

    /** Rolling 24 hours, every spot sent (a cancelled one still counts). */
    long submittedToday(UUID userId) {
        return spotRepository.countSubmittedSince(userId, LocalDateTime.now(clock).minusHours(24));
    }

    /** The feature flag; beta users always pass. */
    boolean isEnabled(UUID userId) {
        return config.getBoolean(BusinessConfigKey.PLACE_SPOT_ENABLED) || betaAccess.isBetaUser(userId);
    }

    private int dailyLimit() {
        return config.getInt(BusinessConfigKey.PLACE_SPOT_MAX_SUBMISSIONS_PER_DAY);
    }

    private List<String> storagePhotos(List<String> photos) {
        if (photos == null) {
            return List.of();
        }
        return photos.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(photo -> storageService.extractObjectKey(photo) != null)
                .distinct()
                .limit(MAX_PHOTOS)
                .toList();
    }

    static Map<UUID, String> placeNames(PlaceRepository placeRepository, List<PlaceSpot> rows) {
        // A HashMap, never Map.of(): callers look up a pending spot's null placeId, which an
        // immutable map refuses with a NullPointerException.
        Map<UUID, String> names = new HashMap<>();
        List<UUID> ids = rows.stream().map(PlaceSpot::getPlaceId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return names;
        }
        placeRepository.findListSummaryByIds(ids, false).stream()
                .filter(place -> place.getTitle() != null)
                .forEach(place -> names.putIfAbsent(place.getId(), place.getTitle()));
        return names;
    }

    static String wardName(Ward ward) {
        return ward.getFullName() != null ? ward.getFullName() : ward.getName();
    }

    /** "Phường Láng, Hà Nội". */
    static String addressLabel(Ward ward) {
        String name = wardName(ward);
        return ward.getProvinceName() == null ? name : name + ", " + ward.getProvinceName();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
