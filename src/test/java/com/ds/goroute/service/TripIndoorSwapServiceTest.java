package com.ds.goroute.service;

import com.ds.goroute.dto.response.PlaceResponse;
import com.ds.goroute.dto.response.TripIndoorSwapResponse;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Place;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.PlaceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TripIndoorSwapServiceTest {

    private static final UUID TRIP = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();

    @Mock private TripAccessGuard tripAccessGuard;
    @Mock private ActivityRepository activities;
    @Mock private PlaceRepository places;
    @Mock private PlaceService placeService;
    @InjectMocks private TripIndoorSwapService service;

    @Test
    void onlyOutdoorStopsOfTheDayGetIndoorPlacesNotYetInTheTrip() {
        Place beach = place("BEACH");
        Place museum = place("MUSEUM", "PARK");
        Activity swim = stop(1, beach, "Tắm biển");
        when(activities.findByTripId(TRIP)).thenReturn(List.of(stop(1, museum, "Bảo tàng"), swim, stop(2, beach, "Ngày khác")));
        when(places.findByIds(anyList())).thenReturn(List.of(beach, museum));
        PlaceResponse planned = hit(museum.getId(), "MUSEUM");
        PlaceResponse park = hit(UUID.randomUUID(), "ENTERTAINMENT", "PARK");
        PlaceResponse mall = hit(UUID.randomUUID(), "SHOPPING");
        when(placeService.searchPlaces(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                anyBoolean(), any(), anyInt(), anyInt())).thenReturn(List.of(planned, park, mall));

        List<TripIndoorSwapResponse> swaps = service.suggest(TRIP, 1, USER);

        assertThat(swaps).singleElement().satisfies(swap -> {
            assertThat(swap.activityId()).isEqualTo(swim.getId());
            assertThat(swap.places()).extracting(TripIndoorSwapResponse.IndoorPlace::id).containsExactly(mall.getId());
        });
    }

    private static Place place(String... subTypes) {
        Place place = new Place();
        place.setId(UUID.randomUUID());
        place.setSubTypes(subTypes);
        place.setLatitude(new BigDecimal("16.05"));
        place.setLongitude(new BigDecimal("108.24"));
        return place;
    }

    private static Activity stop(int day, Place place, String name) {
        return Activity.builder().id(UUID.randomUUID()).tripId(TRIP).dayNumber(day).placeRefId(place.getId())
                .name(name).startTime(LocalTime.of(9, 0)).build();
    }

    private static PlaceResponse hit(UUID id, String... subTypes) {
        return PlaceResponse.builder().id(id).title("Chỗ").subTypes(List.of(subTypes)).build();
    }
}
