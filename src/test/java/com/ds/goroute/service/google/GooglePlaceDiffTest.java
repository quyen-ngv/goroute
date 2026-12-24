package com.ds.goroute.service.google;

import com.ds.goroute.dto.response.GooglePlaceCheckResponse.Change;
import com.ds.goroute.entity.Place;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.PlaceTranslationService;
import com.ds.goroute.service.place.PlaceEditApplier;
import com.ds.goroute.service.place.PlaceEditPlaceState;
import com.ds.goroute.thirdparty.scrape.GooglePlaceRecordResponse.GooglePlace;
import com.ds.goroute.type.PlaceEditField;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class GooglePlaceDiffTest {

    private static final List<String> DAYS =
            List.of("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday");

    private final ObjectMapper mapper = new ObjectMapper();
    private final GooglePlaceDiff diff = new GooglePlaceDiff(new PlaceEditApplier(mock(PlaceRepository.class),
            mock(PlaceTranslationService.class), mock(BusinessConfigService.class), mapper), mapper);

    @Test
    void sameFactsWrittenDifferentlyAreNoChange() {
        GooglePlace google = google("QUÁN ĂN  NGON", "18 P. Phan Bội Châu, Hà Nội, Vietnam", "+84 903 246 963", null,
                week("6:30\u202fAM–10\u202fPM"), List.of(), "21.02630", "105.84338");

        assertThat(diff.changes(state(""), List.of(), google)).isEmpty();
    }

    @Test
    void whatGoogleDoesNotShowIsKept() {
        GooglePlace google = google("Quán Ăn Ngon", null, null, null, null, null, "21.0263", "105.8434");

        assertThat(diff.changes(state(""), List.of(), google)).isEmpty();
    }

    @Test
    void everyDifferentFieldIsListedWithItsLock() {
        GooglePlace google = google("Quán Ngon Mới", "20 P. Phan Bội Châu", "024 3942 8162", "FOREVER",
                week("7 AM–9 PM"), List.of(), "21.0300", "105.8434");

        List<Change> changes = diff.changes(state(""), List.of("PHONE"), google);

        assertThat(changes).extracting(Change::getField).containsExactly(PlaceEditField.BUSINESS_STATUS,
                PlaceEditField.NAME, PlaceEditField.OPEN_HOURS, PlaceEditField.ADDRESS, PlaceEditField.LOCATION,
                PlaceEditField.PHONE);
        assertThat(changes).filteredOn(Change::isLocked).extracting(Change::getField)
                .containsExactly(PlaceEditField.PHONE);
        assertThat(changes.get(0).getGoogle().path("reason").asText()).isEqualTo("PERMANENTLY_CLOSED");
        assertThat(changes.get(4).getDistanceMeters()).isBetween(400, 420);
    }

    @Test
    void aPlaceMarkedClosedThatGoogleShowsOpenIsReopened() {
        GooglePlace google = google("Quán Ăn Ngon", null, null, null, null, null, "21.0263", "105.8434");

        assertThat(diff.changes(state("Temporarily closed"), List.of(), google)).singleElement()
                .satisfies(change -> assertThat(change.getGoogle().path("reason").asText()).isEqualTo("REOPENED"));
    }

    @Test
    void holidayHoursDoNotReplaceTheUsualDay() {
        Map<String, List<String>> week = week("6:30 AM–10 PM");
        week.put("Thursday", List.of("Closed"));
        GooglePlace holidayOnly = google("Quán Ăn Ngon", null, null, null, week, List.of("Thursday"), "21.0263", "105.8434");
        assertThat(diff.changes(state(""), List.of(), holidayOnly)).isEmpty();

        week.put("Monday", List.of("Closed"));
        List<Change> changes = diff.changes(state(""), List.of(), holidayOnly);
        assertThat(changes).singleElement().satisfies(change -> {
            assertThat(change.getGoogle().path("display").path("Monday").get(0).asText()).isEqualTo("Closed");
            assertThat(change.getGoogle().path("display").path("Thursday").get(0).asText()).isNotEqualTo("Closed");
        });
    }

    private PlaceEditPlaceState state(String status) {
        Place place = Place.builder()
                .id(UUID.randomUUID())
                .title("Quán Ăn Ngon")
                .address("18 P. Phan Bội Châu, Hà Nội")
                .phone("0903 246 963")
                .status(status)
                .latitude(new BigDecimal("21.0263"))
                .longitude(new BigDecimal("105.8434"))
                .openHours(mapper.valueToTree(week("6:30 AM–10 PM")).toString())
                .build();
        return new PlaceEditPlaceState(place, List.of(), "vi");
    }

    private static Map<String, List<String>> week(String hours) {
        Map<String, List<String>> week = new LinkedHashMap<>();
        DAYS.forEach(day -> week.put(day, List.of(hours)));
        return week;
    }

    private static GooglePlace google(String name, String address, String phone, String closed,
                                      Map<String, List<String>> hours, List<String> specialDays,
                                      String latitude, String longitude) {
        return new GooglePlace("ChIJabc", "0x1:0x2", name, name, address, new BigDecimal(latitude),
                new BigDecimal(longitude), phone, List.of("Restaurant"), null, null, closed, hours, specialDays);
    }
}
