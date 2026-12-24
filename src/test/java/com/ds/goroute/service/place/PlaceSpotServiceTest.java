package com.ds.goroute.service.place;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.CreatePlaceSpotRequest;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.dto.response.PlaceSpotResponse;
import com.ds.goroute.entity.PlaceSpot;
import com.ds.goroute.entity.UserCheckin;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The sending rules of place spots (epic 09 S06): daily limit, check-in ownership, cancel. */
class PlaceSpotServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");

    private final PlaceSpotRepository spots = mock(PlaceSpotRepository.class);
    private final GeoService geo = mock(GeoService.class);
    private final UserCheckinRepository checkins = mock(UserCheckinRepository.class);
    private final PlaceRepository places = mock(PlaceRepository.class);
    private final BusinessConfigService config = mock(BusinessConfigService.class);
    private final StorageService storage = mock(StorageService.class);
    private final BetaAccessService beta = mock(BetaAccessService.class);

    private final PlaceSpotService service = new PlaceSpotService(spots, new PlaceSpotSupport(spots), geo,
            checkins, places, config, storage, beta);

    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service.clock = Clock.fixed(NOW, ZoneOffset.UTC);
        when(config.getInt(BusinessConfigKey.PLACE_SPOT_MAX_SUBMISSIONS_PER_DAY)).thenReturn(200);
        when(config.getBoolean(BusinessConfigKey.PLACE_SPOT_ENABLED)).thenReturn(true);
        when(geo.resolveWard(any(), any())).thenReturn(Optional.empty());
    }

    @Test
    void flagOffRefusesEveryoneButBetaUsers() {
        when(config.getBoolean(BusinessConfigKey.PLACE_SPOT_ENABLED)).thenReturn(false);

        assertThatThrownBy(() -> service.create(userId, request(PlaceSpotKind.ALLEY)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.PLACE_SPOT_DISABLED));
        verify(spots, never()).insert(any());

        when(beta.isBetaUser(userId)).thenReturn(true);
        service.create(userId, request(PlaceSpotKind.ALLEY));
        verify(spots).insert(any());
    }

    @Test
    void refusesTheSpotOverTheDailyLimitWith429Code() {
        when(spots.countSubmittedSince(eq(userId), any())).thenReturn(200L);

        assertThatThrownBy(() -> service.create(userId, request(PlaceSpotKind.ALLEY)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.PLACE_SPOT_DAILY_LIMIT));
        verify(spots, never()).insert(any());
    }

    @Test
    void countsTheLimitOverTheLast24Hours() {
        when(spots.countSubmittedSince(eq(userId), any())).thenReturn(199L);

        service.create(userId, request(PlaceSpotKind.ALLEY));

        ArgumentCaptor<LocalDateTime> since = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(spots).countSubmittedSince(eq(userId), since.capture());
        assertThat(since.getValue()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC).minusHours(24));
        verify(spots).insert(any());
    }

    @Test
    void refusesSomeoneElsesCheckinWith403() {
        UUID checkinId = UUID.randomUUID();
        when(checkins.findById(checkinId)).thenReturn(Optional.of(UserCheckin.builder()
                .id(checkinId).userId(UUID.randomUUID()).build()));
        CreatePlaceSpotRequest request = request(PlaceSpotKind.VIEWPOINT);
        request.setCheckinId(checkinId);

        assertThatThrownBy(() -> service.create(userId, request))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.FORBIDDEN_ERROR));
        verify(spots, never()).insert(any());
    }

    @Test
    void keepsOwnCheckinRadiusOnlyForAreasAndStoragePhotosOnly() {
        UUID checkinId = UUID.randomUUID();
        when(checkins.findById(checkinId)).thenReturn(Optional.of(UserCheckin.builder()
                .id(checkinId).userId(userId).build()));
        when(storage.extractObjectKey("https://cdn.ondetour.vn/a.webp")).thenReturn("a.webp");
        when(storage.extractObjectKey("https://evil.example/b.jpg")).thenReturn(null);
        CreatePlaceSpotRequest area = request(PlaceSpotKind.AREA);
        area.setCheckinId(checkinId);
        area.setPhotos(List.of("https://cdn.ondetour.vn/a.webp", "https://evil.example/b.jpg"));

        PlaceSpotResponse created = service.create(userId, area);
        CreatePlaceSpotRequest alley = request(PlaceSpotKind.ALLEY);
        alley.setRadiusMeters(800);
        PlaceSpotResponse createdAlley = service.create(userId, alley);

        assertThat(created.getStatus()).isEqualTo(PlaceSpotStatus.PENDING);
        assertThat(created.getRadiusMeters()).isEqualTo(PlaceSpotService.DEFAULT_AREA_RADIUS_METERS);
        assertThat(created.getPhotos()).containsExactly("https://cdn.ondetour.vn/a.webp");
        assertThat(createdAlley.getRadiusMeters()).isNull();
    }

    @Test
    void listsPendingSpotsThatHaveNoPlaceYet() {
        PlaceSpot spot = spot(userId, PlaceSpotStatus.PENDING);
        when(spots.findByUser(userId, 20, 0)).thenReturn(List.of(spot));
        when(spots.countByUser(userId)).thenReturn(1L);

        PageResponse<PlaceSpotResponse> page = service.mine(userId, 0, 20);

        assertThat(page.getItems()).extracting(PlaceSpotResponse::getId).containsExactly(spot.getId());
        assertThat(page.getItems().get(0).getPlaceName()).isNull();
    }

    @Test
    void cancelsOwnPendingSpot() {
        PlaceSpot spot = spot(userId, PlaceSpotStatus.PENDING);
        when(spots.findById(spot.getId())).thenReturn(Optional.of(spot));
        when(spots.cancel(eq(spot.getId()), eq(userId), any())).thenReturn(true);

        service.cancel(userId, spot.getId());

        verify(spots).cancel(eq(spot.getId()), eq(userId), any());
    }

    @Test
    void refusesToCancelSomeoneElsesSpotWith403() {
        PlaceSpot spot = spot(UUID.randomUUID(), PlaceSpotStatus.PENDING);
        when(spots.findById(spot.getId())).thenReturn(Optional.of(spot));

        assertThatThrownBy(() -> service.cancel(userId, spot.getId()))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.FORBIDDEN_ERROR));
        verify(spots, never()).cancel(any(), any(), any());
    }

    @Test
    void refusesToCancelADecidedSpot() {
        PlaceSpot spot = spot(userId, PlaceSpotStatus.APPROVED);
        when(spots.findById(spot.getId())).thenReturn(Optional.of(spot));

        assertThatThrownBy(() -> service.cancel(userId, spot.getId()))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.ALREADY_PROCESSED));
        verify(spots, never()).cancel(any(), any(), any());
    }

    @Test
    void refusesToCancelWhenTheConditionalUpdateLosesTheRace() {
        PlaceSpot spot = spot(userId, PlaceSpotStatus.PENDING);
        when(spots.findById(spot.getId())).thenReturn(Optional.of(spot));
        when(spots.cancel(eq(spot.getId()), eq(userId), any())).thenReturn(false);

        assertThatThrownBy(() -> service.cancel(userId, spot.getId()))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.ALREADY_PROCESSED));
    }

    @Test
    void reportsNotFoundForAMissingSpot() {
        UUID id = UUID.randomUUID();
        when(spots.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancel(userId, id))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.NOT_FOUND));
    }

    private static CreatePlaceSpotRequest request(PlaceSpotKind kind) {
        return CreatePlaceSpotRequest.builder()
                .name("  Ngõ Tạm Thương ")
                .kind(kind)
                .latitude(21.03)
                .longitude(105.85)
                .build();
    }

    private static PlaceSpot spot(UUID owner, PlaceSpotStatus status) {
        return PlaceSpot.builder()
                .id(UUID.randomUUID())
                .userId(owner)
                .name("Ngõ Tạm Thương")
                .kind(PlaceSpotKind.ALLEY)
                .status(status)
                .latitude(21.03)
                .longitude(105.85)
                .build();
    }
}
