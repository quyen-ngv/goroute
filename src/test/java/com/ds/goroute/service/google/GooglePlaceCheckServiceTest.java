package com.ds.goroute.service.google;

import com.ds.goroute.dto.request.ApplyGooglePlaceChecksRequest;
import com.ds.goroute.dto.response.GooglePlaceApplyResponse;
import com.ds.goroute.entity.GooglePlaceCheck;
import com.ds.goroute.entity.Place;
import com.ds.goroute.mapper.GooglePlaceCheckMapper;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.PlaceService;
import com.ds.goroute.service.PlaceTranslationService;
import com.ds.goroute.service.place.PlaceEditApplier;
import com.ds.goroute.thirdparty.scrape.GooglePlaceRecordResponse;
import com.ds.goroute.thirdparty.scrape.GooglePlaceRecordResponse.GooglePlace;
import com.ds.goroute.thirdparty.scrape.GooglePlaceRecordResponse.Status;
import com.ds.goroute.thirdparty.scrape.ScrapeServiceClient;
import com.ds.goroute.type.GooglePlaceCheckStatus;
import com.ds.goroute.type.PlaceEditField;
import com.ds.goroute.utils.JsonUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GooglePlaceCheckServiceTest {

    private static final UUID ADMIN = UUID.randomUUID();

    private final GooglePlaceCheckMapper mapper = mock(GooglePlaceCheckMapper.class);
    private final PlaceRepository places = mock(PlaceRepository.class);
    private final PlaceTranslationService translations = mock(PlaceTranslationService.class);
    private final PlaceService placeService = mock(PlaceService.class);
    private final ScrapeServiceClient scraper = mock(ScrapeServiceClient.class);
    private final ObjectMapper json = new ObjectMapper();
    private final PlaceEditApplier applier =
            new PlaceEditApplier(places, translations, mock(BusinessConfigService.class), json);
    private final GooglePlaceCheckService service = new GooglePlaceCheckService(mapper,
            new GooglePlaceDiff(applier, json), applier, places, translations, placeService, scraper,
            mock(PlatformTransactionManager.class));

    private Place place;

    @BeforeEach
    void setUp() {
        place = Place.builder().id(UUID.randomUUID()).placeId("ChIJabcdefghijk").title("Phở Thìn").phone("0901 111 111")
                .status("").latitude(new BigDecimal("21.0")).longitude(new BigDecimal("105.8")).build();
        when(places.findById(place.getId())).thenReturn(Optional.of(place));
        when(translations.findByPlaceIds(any())).thenReturn(Map.of());
    }

    @Test
    void aRefusalByGoogleStoresNothing() {
        when(scraper.googleRecord(anyString(), any())).thenReturn(new GooglePlaceRecordResponse(Status.BLOCKED, null));

        assertThat(service.check(place.getId()).getStatus()).isEqualTo("BLOCKED");
        verify(mapper, never()).upsert(any());
    }

    @Test
    void comparingStoresTheDifferencesAndLeavesThePlaceAlone() {
        when(scraper.googleRecord(anyString(), any())).thenReturn(record("0902 222 222", "FOREVER"));

        assertThat(service.check(place.getId()).getStatus()).isEqualTo("CHANGED");

        ArgumentCaptor<GooglePlaceCheck> stored = ArgumentCaptor.forClass(GooglePlaceCheck.class);
        verify(mapper).upsert(stored.capture());
        assertThat(stored.getValue().getChangedFields()).isEqualTo("BUSINESS_STATUS,PHONE");
        verify(places, never()).updatePhone(any(), any());
        verify(places, never()).updateStatusText(any(), any());
    }

    @Test
    void anIgnoredPlaceStaysIgnoredUntilGoogleChanges() {
        when(mapper.findByPlaceId(place.getId())).thenReturn(check(GooglePlaceCheckStatus.IGNORED, "0902 222 222"));
        when(scraper.googleRecord(anyString(), any())).thenReturn(record("0902 222 222", null));
        assertThat(service.check(place.getId()).getStatus()).isEqualTo("IGNORED");

        when(scraper.googleRecord(anyString(), any())).thenReturn(record("0903 333 333", null));
        assertThat(service.check(place.getId()).getStatus()).isEqualTo("CHANGED");
    }

    @Test
    void onlyTheChosenFieldIsWrittenAndItIsNotLocked() {
        GooglePlaceCheck check = GooglePlaceCheck.builder().placeId(place.getId()).status(GooglePlaceCheckStatus.CHANGED)
                .google(JsonUtils.toJson(record("0902 222 222", "FOREVER").place())).build();
        when(mapper.lockByPlaceId(place.getId())).thenReturn(check);
        when(mapper.findByPlaceId(place.getId())).thenReturn(check);

        GooglePlaceApplyResponse result = service.apply(ADMIN, request(false, PlaceEditField.PHONE));

        assertThat(result.failures()).isEmpty();
        verify(places).updatePhone(place.getId(), "0902 222 222");
        verify(places, never()).updateStatusText(any(), any());
        verify(places, never()).addLockedFields(any(), any());
        verify(placeService).reindexPlace(place.getId());
    }

    @Test
    void aLockedFieldNeedsToBeAskedFor() {
        GooglePlaceCheck check = check(GooglePlaceCheckStatus.CHANGED, "0902 222 222");
        when(mapper.lockByPlaceId(place.getId())).thenReturn(check);
        when(places.findLockedFields(place.getId())).thenReturn(List.of("PHONE"));

        service.apply(ADMIN, request(false, PlaceEditField.PHONE));
        verify(places, never()).updatePhone(any(), any());

        service.apply(ADMIN, request(true, PlaceEditField.PHONE));
        verify(places).updatePhone(eq(place.getId()), eq("0902 222 222"));
    }

    @Test
    void aPlaceNeverComparedIsReportedAndDoesNotStopTheOthers() {
        ApplyGooglePlaceChecksRequest request = request(false, PlaceEditField.PHONE);
        UUID unknown = UUID.randomUUID();
        when(mapper.lockByPlaceId(place.getId())).thenReturn(check(GooglePlaceCheckStatus.CHANGED, "0902 222 222"));
        request.setPlaceIds(List.of(unknown, place.getId()));

        assertThat(service.apply(ADMIN, request).failures()).singleElement()
                .satisfies(failure -> assertThat(failure.placeId()).isEqualTo(unknown));
        verify(places).updatePhone(place.getId(), "0902 222 222");
    }

    private ApplyGooglePlaceChecksRequest request(boolean includeLocked, PlaceEditField... fields) {
        ApplyGooglePlaceChecksRequest request = new ApplyGooglePlaceChecksRequest();
        request.setPlaceIds(List.of(place.getId()));
        request.setFields(Set.of(fields));
        request.setIncludeLocked(includeLocked);
        return request;
    }

    private GooglePlaceCheck check(GooglePlaceCheckStatus status, String phone) {
        return GooglePlaceCheck.builder().placeId(place.getId()).status(status)
                .google(JsonUtils.toJson(record(phone, null).place())).build();
    }

    private static GooglePlaceRecordResponse record(String phone, String closed) {
        return new GooglePlaceRecordResponse(Status.OK, new GooglePlace("ChIJabcdefghijk", "0x1:0x2", "Phở Thìn",
                "Phở Thìn", null, new BigDecimal("21.0"), new BigDecimal("105.8"), phone, List.of(), null, null,
                closed, null, null));
    }
}
