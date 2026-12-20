package com.ds.goroute.service;

import com.ds.goroute.dto.request.AiTripDestinationRequest;
import com.ds.goroute.dto.request.AiTripGenerateRequest;
import com.ds.goroute.entity.AiTripGenerationJob;
import com.ds.goroute.entity.LocationImage;
import com.ds.goroute.enums.LocationImageKind;
import com.ds.goroute.mapper.AiTripGenerationMapper;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.AppConfigRepository;
import com.ds.goroute.repository.LocationImageRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.service.placelookup.PlaceLookupProviders;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A destination picked as a whole country is planned through its travel regions. */
class AiTripCountryRegionsTest {

    private final AiTripGenerationMapper mapper = mock(AiTripGenerationMapper.class);
    private final PlaceRepository placeRepository = mock(PlaceRepository.class);
    private final LocationImageRepository locationImages = mock(LocationImageRepository.class);
    private AiTripGenerationService service;
    private final UUID jobId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new AiTripGenerationService(mapper, mock(AiTripQuotaService.class), mock(AiCreditService.class),
                placeRepository, mock(TripService.class), mock(ActivityRepository.class), new ObjectMapper(),
                mock(AiTripSseService.class), mock(AppConfigRepository.class), mock(NotificationService.class),
                new PlaceLookupProviders(List.of()));
        ReflectionTestUtils.setField(service, "locationImageRepository", locationImages);
        AiTripGenerationJob job = new AiTripGenerationJob();
        job.setId(jobId);
        job.setAttemptId("attempt-1");
        when(mapper.findById(jobId)).thenReturn(job);
    }

    @Test
    void aCountryListsItsRegionsWithTheirCatalogueSize() {
        UUID malaysia = UUID.randomUUID();
        LocationImage country = image(malaysia, LocationImageKind.COUNTRY, "Malaysia", "2.5", "112.5");
        LocationImage kualaLumpur = image(UUID.randomUUID(), LocationImageKind.REGION, "Kuala Lumpur", "3.139", "101.6869");
        when(locationImages.findById(malaysia)).thenReturn(Optional.of(country));
        when(locationImages.findRegionsOfCountry(malaysia)).thenReturn(List.of(kualaLumpur));
        when(placeRepository.countActiveForAiInArea(kualaLumpur)).thenReturn(912);

        List<Map<String, Object>> rows = service.countryRegions(jobId, "attempt-1", malaysia);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0))
                .containsEntry("locationImageId", kualaLumpur.getId())
                .containsEntry("name", "Kuala Lumpur")
                .containsEntry("placeCount", 912);
    }

    @Test
    void aRegionIsNotSplit() {
        UUID hanoi = UUID.randomUUID();
        when(locationImages.findById(hanoi))
                .thenReturn(Optional.of(image(hanoi, LocationImageKind.REGION, "Hà Nội", "21.03", "105.85")));

        assertThat(service.countryRegions(jobId, "attempt-1", hanoi)).isEmpty();
        verify(locationImages, never()).findRegionsOfCountry(hanoi);
    }

    @Test
    void plannedStaysReplaceTheCountryOnlyWhenTheyCoverItsDates() {
        AiTripGenerateRequest request = new AiTripGenerateRequest();
        request.setDestinations(List.of(stay("Malaysia", "2.5", "1", "5")));
        List<AiTripDestinationRequest> cities = List.of(stay("Kuala Lumpur", "3.139", "1", "3"), stay("Penang", "5.37", "4", "5"));

        assertThat(AiTripGenerationService.plannedStays(request, cities)).isEqualTo(cities);
        assertThat(AiTripGenerationService.plannedStays(request, null)).isEqualTo(request.getDestinations());
        // a gap at the end, a stay outside the trip, or a stay with no location keeps the country
        assertThat(AiTripGenerationService.plannedStays(request, List.of(stay("Kuala Lumpur", "3.139", "1", "3"))))
                .isEqualTo(request.getDestinations());
        assertThat(AiTripGenerationService.plannedStays(request, List.of(stay("Kuala Lumpur", "3.139", "1", "6"))))
                .isEqualTo(request.getDestinations());
        AiTripDestinationRequest unlocated = stay("Penang", "5.37", "1", "5");
        unlocated.setLatitude(null);
        assertThat(AiTripGenerationService.plannedStays(request, List.of(unlocated))).isEqualTo(request.getDestinations());
    }

    private static LocationImage image(UUID id, LocationImageKind kind, String name, String lat, String lng) {
        LocationImage image = new LocationImage();
        image.setId(id);
        image.setKind(kind);
        image.setFullAddress(name);
        image.setLatitude(new BigDecimal(lat));
        image.setLongitude(new BigDecimal(lng));
        image.setCoverageRadiusKm(BigDecimal.valueOf(30));
        image.setPriority(50);
        return image;
    }

    private static AiTripDestinationRequest stay(String name, String lat, String firstDay, String lastDay) {
        return AiTripDestinationRequest.builder().name(name)
                .latitude(new BigDecimal(lat)).longitude(new BigDecimal("101.0"))
                .startDate(LocalDate.of(2026, 12, Integer.parseInt(firstDay)))
                .endDate(LocalDate.of(2026, 12, Integer.parseInt(lastDay))).build();
    }
}
