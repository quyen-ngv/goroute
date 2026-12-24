package com.ds.goroute.service.place;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlaceSpot;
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
import com.ds.goroute.type.PlaceGroup;
import com.ds.goroute.type.PlaceSpotKind;
import com.ds.goroute.type.PlaceSpotStatus;
import com.ds.goroute.type.PlaceVisibilityStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Console decisions on place spots (epic 09 S06): only from PENDING, credited once. */
class PlaceSpotAdminServiceTest {

    private final PlaceSpotRepository spots = mock(PlaceSpotRepository.class);
    private final PlaceRepository places = mock(PlaceRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final UserCheckinRepository checkins = mock(UserCheckinRepository.class);
    private final PlaceContributorRepository contributors = mock(PlaceContributorRepository.class);
    private final CheckinClusterAdminService clusters = mock(CheckinClusterAdminService.class);
    private final CheckinReviewConverter reviews = mock(CheckinReviewConverter.class);
    private final ReviewScoringService scoring = mock(ReviewScoringService.class);
    private final LocationKeyFactory keys = mock(LocationKeyFactory.class);
    private final GeoService geo = mock(GeoService.class);
    private final StarService stars = mock(StarService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final PlaceService placeService = mock(PlaceService.class);

    private final PlaceSpotAdminService service = new PlaceSpotAdminService(spots, new PlaceSpotSupport(spots),
            places, users, checkins, contributors, clusters, reviews, scoring, keys, geo, stars, notifications,
            placeService);

    private final UUID operatorId = UUID.randomUUID();
    private final UUID submitterId = UUID.randomUUID();
    private PlaceSpot spot;

    @BeforeEach
    void setUp() {
        spot = PlaceSpot.builder()
                .id(UUID.randomUUID())
                .userId(submitterId)
                .name("Ngõ Tạm Thương")
                .kind(PlaceSpotKind.ALLEY)
                .status(PlaceSpotStatus.PENDING)
                .latitude(21.03)
                .longitude(105.85)
                .overallRating(5)
                .reviewText("Ngõ nhỏ rất đẹp")
                .photos("[\"https://cdn.ondetour.vn/a.webp\"]")
                .addressLabel("Phường Hoàn Kiếm, Hà Nội")
                .build();
        when(spots.lock(spot.getId())).thenReturn(Optional.of(spot));
        when(spots.findById(spot.getId())).thenReturn(Optional.of(spot));
        when(spots.decide(eq(spot.getId()), any(), any(), any(), any(), any())).thenReturn(true);
        when(keys.forCoordinates(any(), any())).thenReturn("g:cell");
    }

    @Test
    void approvalCreatesTheSpotPlaceAndCreditsTheSubmitterOnce() {
        service.approve(operatorId, spot.getId(), null);

        ArgumentCaptor<Place> created = ArgumentCaptor.forClass(Place.class);
        verify(places).insert(created.capture());
        Place place = created.getValue();
        assertThat(place.getPlaceId()).isEqualTo("goroute:spot:" + spot.getId());
        assertThat(place.getTitle()).isEqualTo("Ngõ Tạm Thương");
        assertThat(place.getPlaceGroup()).isEqualTo(PlaceGroup.ATTRACTIONS);
        assertThat(place.getVisibilityStatus()).isEqualTo(PlaceVisibilityStatus.ACTIVE);
        assertThat(place.getThumbnail()).isEqualTo("https://cdn.ondetour.vn/a.webp");
        assertThat(place.getAddress()).isEqualTo("Phường Hoàn Kiếm, Hà Nội");

        verify(spots).decide(eq(spot.getId()), eq(PlaceSpotStatus.APPROVED), eq(place.getId()), isNull(),
                eq(operatorId), any());
        verify(geo).assignPlaceWard(place.getId());
        verify(clusters).attachLocationToPlace("g:cell", place.getId());
        verify(reviews).convert(any(UserCheckin.class), eq(place.getId()), eq(List.of("https://cdn.ondetour.vn/a.webp")));
        verify(contributors).credit(place.getId(), submitterId);
        verify(stars).grant(eq(submitterId), eq(1), eq(PlaceSpotAdminService.STAR_TYPE),
                eq("place_spot:" + spot.getId()), anyString());
        // No transaction in a unit test: the after-commit steps run at once.
        verify(placeService).reindexPlace(place.getId());
        verify(notifications).createNotification(eq(submitterId), isNull(), eq(NotificationType.ADMIN_MESSAGE),
                anyString(), anyString(), any(), eq(operatorId));
    }

    @Test
    void approvalUsesTheSourceCheckinsCluster() {
        UUID checkinId = UUID.randomUUID();
        spot.setCheckinId(checkinId);
        when(checkins.findById(checkinId)).thenReturn(Optional.of(UserCheckin.builder()
                .id(checkinId).userId(submitterId).locationKey("g:source").build()));

        service.approve(operatorId, spot.getId(), null);

        verify(clusters).attachLocationToPlace(eq("g:source"), any());
    }

    @Test
    void approvalRefusesADecidedSpot() {
        spot.setStatus(PlaceSpotStatus.REJECTED);

        assertThatThrownBy(() -> service.approve(operatorId, spot.getId(), null))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.ALREADY_PROCESSED));
        verify(places, never()).insert(any());
        verify(stars, never()).grant(any(), anyInt(), any(), any(), any());
    }

    @Test
    void aLostConditionalUpdateWritesNothing() {
        when(spots.decide(eq(spot.getId()), any(), any(), any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.approve(operatorId, spot.getId(), null))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.ALREADY_PROCESSED));
        verify(places, never()).insert(any());
        verify(contributors, never()).credit(any(), any());
        verify(stars, never()).grant(any(), anyInt(), any(), any(), any());
    }

    @Test
    void mergeAttachesToTheExistingPlace() {
        UUID placeId = UUID.randomUUID();
        when(places.findById(placeId)).thenReturn(Optional.of(Place.builder().id(placeId).title("Phố cổ").build()));

        service.merge(operatorId, spot.getId(), placeId);

        verify(spots).decide(eq(spot.getId()), eq(PlaceSpotStatus.MERGED), eq(placeId), isNull(), eq(operatorId), any());
        verify(places, never()).insert(any());
        verify(contributors).credit(placeId, submitterId);
        verify(stars).grant(eq(submitterId), eq(1), eq(PlaceSpotAdminService.STAR_TYPE),
                eq("place_spot:" + spot.getId()), anyString());
    }

    @Test
    void mergeRefusesAMissingPlace() {
        UUID placeId = UUID.randomUUID();
        when(places.findById(placeId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.merge(operatorId, spot.getId(), placeId))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.PLACE_NOT_FOUND));
        verify(spots, never()).decide(any(), any(), any(), any(), any(), any());
    }

    @Test
    void mergeRefusesACancelledSpot() {
        spot.setStatus(PlaceSpotStatus.CANCELLED);

        assertThatThrownBy(() -> service.merge(operatorId, spot.getId(), UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.ALREADY_PROCESSED));
        verify(stars, never()).grant(any(), anyInt(), any(), any(), any());
    }

    @Test
    void rejectionStoresTheReasonAndCreditsNothing() {
        service.reject(operatorId, spot.getId(), "  Trùng địa điểm  ");

        verify(spots).decide(eq(spot.getId()), eq(PlaceSpotStatus.REJECTED), isNull(), eq("Trùng địa điểm"),
                eq(operatorId), any());
        verify(contributors, never()).credit(any(), any());
        verify(stars, never()).grant(any(), anyInt(), any(), any(), any());
        verify(notifications).createNotification(eq(submitterId), isNull(), eq(NotificationType.ADMIN_MESSAGE),
                anyString(), anyString(), any(), eq(operatorId));
    }

    @Test
    void rejectionRefusesAnApprovedSpot() {
        spot.setStatus(PlaceSpotStatus.APPROVED);

        assertThatThrownBy(() -> service.reject(operatorId, spot.getId(), null))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getError().getCode())
                        .isEqualTo(ErrorConstant.ALREADY_PROCESSED));
        verify(spots, never()).decide(any(), any(), any(), any(), any(), any());
    }
}
