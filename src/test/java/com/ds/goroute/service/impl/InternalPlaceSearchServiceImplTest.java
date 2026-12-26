package com.ds.goroute.service.impl;

import com.ds.goroute.dto.request.InternalPlaceSearchRequest;
import com.ds.goroute.dto.response.InternalPlaceSearchResponse;
import com.ds.goroute.entity.Place;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.service.PlaceSearchIndexService;
import com.ds.goroute.service.placelookup.GoogleMapsPlace;
import com.ds.goroute.service.placelookup.GoogleMapsPlaceSearch;
import com.ds.goroute.service.placelookup.PlaceHit;
import com.ds.goroute.service.placelookup.PlaceLookupException;
import com.ds.goroute.service.placelookup.PlaceLookupProvider;
import com.ds.goroute.service.placelookup.PlaceLookupProviderType;
import com.ds.goroute.service.placelookup.PlaceLookupProviders;
import com.ds.goroute.service.placelookup.PlaceLookupQuery;
import com.ds.goroute.type.PlaceVisibilityStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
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

class InternalPlaceSearchServiceImplTest {

    private PlaceSearchIndexService index;
    private PlaceRepository places;
    private PlaceLookupProvider mapbox;
    private GoogleMapsPlaceSearch googleMaps;
    private InternalPlaceSearchServiceImpl service;

    @BeforeEach
    void setUp() {
        index = mock(PlaceSearchIndexService.class);
        places = mock(PlaceRepository.class);
        mapbox = mock(PlaceLookupProvider.class);
        when(mapbox.type()).thenReturn(PlaceLookupProviderType.MAPBOX);
        googleMaps = mock(GoogleMapsPlaceSearch.class);
        service = new InternalPlaceSearchServiceImpl(index, places, new PlaceLookupProviders(List.of(mapbox)),
                googleMaps);
    }

    @Test
    void answersFromTheCatalogueWithoutAskingMapbox() throws Exception {
        UUID id = UUID.randomUUID();
        when(index.searchPlaceIdsByName(eq("Hồ Gươm"), isNull(), eq(false), eq(0), anyInt())).thenReturn(List.of(id));
        when(places.findByIds(List.of(id))).thenReturn(List.of(place(id, "Hồ Gươm (Hồ Hoàn Kiếm)")));

        InternalPlaceSearchResponse response = service.search(request("Hồ Gươm Hà Nội", "Hồ Gươm"));

        assertThat(response.getProvider()).isEqualTo("CATALOG");
        assertThat(response.getCandidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.getCatalogPlaceId()).isEqualTo(id.toString());
            assertThat(candidate.getPlaceId()).isEqualTo("ChIJ1");
            assertThat(candidate.getMapboxId()).isNull();
        });
        verify(mapbox, never()).searchText(any());
    }

    @Test
    void asksMapboxWithTheFullQueryWhenNoCataloguePlaceHasTheName() throws Exception {
        UUID id = UUID.randomUUID();
        when(index.searchPlaceIdsByName(anyString(), isNull(), eq(false), eq(0), anyInt())).thenReturn(List.of(id));
        // Shares one word with the asked name only.
        when(places.findByIds(List.of(id))).thenReturn(List.of(place(id, "Chùa Một Cột")));
        when(mapbox.isAvailable()).thenReturn(true);
        when(mapbox.searchText(PlaceLookupQuery.text("Chùa Cầu Hội An", 3))).thenReturn(List.of(
                new PlaceHit(PlaceLookupProviderType.MAPBOX, "dXJuOm1ieHBvaTox", "Chùa Cầu", "Nguyễn Thị Minh Khai",
                        new BigDecimal("15.8772"), new BigDecimal("108.3260"), "temple", null)));

        InternalPlaceSearchResponse response = service.search(request("Chùa Cầu Hội An", "Chùa Cầu"));

        assertThat(response.getProvider()).isEqualTo("MAPBOX");
        assertThat(response.getCandidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.getMapboxId()).isEqualTo("dXJuOm1ieHBvaTox");
            assertThat(candidate.getCatalogPlaceId()).isNull();
            assertThat(candidate.getPlaceId()).isNull();
            assertThat(candidate.getLatitude()).isEqualByComparingTo("15.8772");
        });
    }

    @Test
    void refusesWithServiceUnavailableWhenMapboxIsNotConfigured() {
        when(mapbox.isAvailable()).thenReturn(false);

        assertThatThrownBy(() -> service.search(request("Pho Hoa", null)))
                .isInstanceOfSatisfying(BusinessException.class, e ->
                        assertThat(e.getError().getHttpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verify(mapbox, never()).searchText(any());
    }

    @Test
    void reportsBadGatewayWhenMapboxFails() {
        when(mapbox.isAvailable()).thenReturn(true);
        when(mapbox.searchText(any())).thenThrow(new PlaceLookupException("Mapbox search failed: 500"));

        assertThatThrownBy(() -> service.search(request("Pho Hoa", null)))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getError().getHttpStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(e.getMessage()).isEqualTo("Mapbox place search failed");
                });
    }

    @Test
    void aNameReadOneLetterOffIsTheCataloguePlaceInTheNamedCity() throws Exception {
        UUID id = UUID.randomUUID();
        when(index.searchPlaceIdsByName(eq("Trại Nắng BBQ"), isNull(), eq(false), eq(0), anyInt()))
                .thenReturn(List.of(id));
        when(places.findByIds(List.of(id))).thenReturn(List.of(
                place(id, "Trạm Nắng BBQ & More", "18 Đường Đống Đa, Xuân Hương - Đà Lạt, Lâm Đồng")));

        InternalPlaceSearchResponse response = service.search(InternalPlaceSearchRequest.builder()
                .query("Trại Nắng BBQ Đà Lạt").name("Trại Nắng BBQ").limit(3).areaHints(List.of("Đà Lạt")).build());

        assertThat(response.getProvider()).isEqualTo("CATALOG");
        assertThat(response.getCandidates()).singleElement()
                .satisfies(candidate -> assertThat(candidate.getCatalogPlaceId()).isEqualTo(id.toString()));
    }

    @Test
    void aNameOneLetterOffIsNotThePlaceWithoutAnAreaOrWithTooLittleElse() {
        assertThat(InternalPlaceSearchServiceImpl.sameName("Trại Nắng BBQ", "Trạm Nắng BBQ & More", false)).isFalse();
        assertThat(InternalPlaceSearchServiceImpl.sameName("Phở Thìn", "Phở Thịnh", true)).isFalse();
        assertThat(InternalPlaceSearchServiceImpl.sameName("Bánh mì Phượng", "Bánh mì Phượn Hội An", true)).isTrue();
    }

    @Test
    void aSameNamedCataloguePlaceOnAnotherStreetIsNotAnswered() throws Exception {
        UUID elsewhere = UUID.randomUUID();
        UUID here = UUID.randomUUID();
        when(index.searchPlaceIdsByName(anyString(), isNull(), eq(false), eq(0), anyInt()))
                .thenReturn(List.of(elsewhere, here));
        when(places.findByIds(List.of(elsewhere, here))).thenReturn(List.of(
                place(elsewhere, "Phở Hòa", "12 Đường Lê Lợi, Quận 1, Hồ Chí Minh"),
                place(here, "Phở Hòa Pasteur", "260C Pasteur, Quận 3, Hồ Chí Minh")));

        InternalPlaceSearchResponse response = service.search(InternalPlaceSearchRequest.builder()
                .query("Phở Hòa").name("Phở Hòa").limit(3).address("Số 260C đường Pasteur").build());

        assertThat(response.getCandidates()).singleElement()
                .satisfies(candidate -> assertThat(candidate.getCatalogPlaceId()).isEqualTo(here.toString()));
    }

    @Test
    void asksGoogleMapsBeforeMapboxAndKeepsOnlyTheNamedPlaceInTheNamedArea() throws Exception {
        when(index.searchPlaceIdsByName(anyString(), isNull(), eq(false), eq(0), anyInt())).thenReturn(List.of());
        when(googleMaps.search(eq("Quán Mộc Đà Lạt"), any(), any(), anyInt(), anyInt(), eq("vi"))).thenReturn(List.of(
                google("ChIJother", "Quán Mộc", "5 Trần Phú, Nha Trang, Khánh Hòa"),
                google("ChIJnear", "Tiệm Gỗ", "9 Hai Bà Trưng, Đà Lạt, Lâm Đồng"),
                google("ChIJhidden", "Quán Mộc 2", "1 Yersin, Đà Lạt, Lâm Đồng"),
                google("ChIJright", "Quán Mộc - Cơm niêu", "27 Yersin, Đà Lạt, Lâm Đồng")));
        when(places.findByPlaceId("ChIJhidden")).thenReturn(Place.builder().id(UUID.randomUUID())
                .visibilityStatus(PlaceVisibilityStatus.INACTIVE).build());

        InternalPlaceSearchResponse response = service.search(InternalPlaceSearchRequest.builder()
                .query("Quán Mộc Đà Lạt").name("Quán Mộc").limit(3).areaHints(List.of("Đà Lạt")).build());

        assertThat(response.getProvider()).isEqualTo("GOOGLE_MAPS");
        assertThat(response.getCandidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.getPlaceId()).isEqualTo("ChIJright");
            assertThat(candidate.getGoogleMapsLink()).isEqualTo("https://maps.google.com/?cid=1");
            assertThat(candidate.getCatalogPlaceId()).isNull();
            assertThat(candidate.getRank()).isEqualTo(1);
        });
        verify(mapbox, never()).searchText(any());
    }

    @Test
    void aCafeNamedAfterALandmarkAnswersOnlyWhenGoogleMapsHasNoLandmark() throws Exception {
        UUID cafe = UUID.randomUUID();
        when(index.searchPlaceIdsByName(anyString(), isNull(), eq(false), eq(0), anyInt())).thenReturn(List.of(cafe));
        when(places.findByIds(List.of(cafe))).thenReturn(List.of(place(cafe,
                "9981 Coffee - Wine Tapas | Cafe nhà thờ lớn Hà Nội", "2 P. Nhà Chung, Hoàn Kiếm, Hà Nội")));
        when(googleMaps.search(anyString(), any(), any(), anyInt(), anyInt(), eq("vi")))
                .thenReturn(List.of(google("ChIJchurch", "Nhà thờ Lớn Hà Nội", "40 P. Nhà Chung, Hoàn Kiếm, Hà Nội")))
                .thenReturn(List.of());
        InternalPlaceSearchRequest asked = InternalPlaceSearchRequest.builder()
                .query("Nhà Thờ Lớn Hà Nội 40 Nhà Chung").name("Nhà Thờ Lớn Hà Nội").limit(3)
                .address("40 Nhà Chung, Hoàn Kiếm").areaHints(List.of("Hà Nội")).build();

        assertThat(service.search(asked).getCandidates()).singleElement()
                .satisfies(candidate -> assertThat(candidate.getPlaceId()).isEqualTo("ChIJchurch"));
        assertThat(service.search(asked).getCandidates()).singleElement()
                .satisfies(candidate -> assertThat(candidate.getCatalogPlaceId()).isEqualTo(cafe.toString()));
        assertThat(InternalPlaceSearchServiceImpl.isNamedAfter("Quán Mộc", "Quán Mộc - Cơm niêu")).isFalse();
        assertThat(InternalPlaceSearchServiceImpl.isNamedAfter("Trạm Nắng", "Nhà hàng Trạm Nắng")).isFalse();
    }

    @Test
    void aGoogleMapsHitAlreadyInTheCatalogueIsAnsweredAsThatPlace() throws Exception {
        UUID id = UUID.randomUUID();
        when(index.searchPlaceIdsByName(anyString(), isNull(), eq(false), eq(0), anyInt())).thenReturn(List.of());
        when(googleMaps.search(anyString(), any(), any(), anyInt(), anyInt(), eq("vi"))).thenReturn(List.of(
                google("ChIJ1", "Quán Mộc", "27 Yersin, Đà Lạt, Lâm Đồng")));
        when(places.findByPlaceId("ChIJ1")).thenReturn(Place.builder().id(id).title("Mộc Restaurant").placeId("ChIJ1")
                .visibilityStatus(PlaceVisibilityStatus.ACTIVE)
                .latitude(new BigDecimal("11.94")).longitude(new BigDecimal("108.44")).build());

        InternalPlaceSearchResponse response = service.search(InternalPlaceSearchRequest.builder()
                .query("Quán Mộc Đà Lạt").name("Quán Mộc").limit(3).areaHints(List.of("Dalat")).skipCatalog(true).build());

        assertThat(response.getCandidates()).singleElement()
                .satisfies(candidate -> assertThat(candidate.getCatalogPlaceId()).isEqualTo(id.toString()));
    }

    @Test
    void googleMapsIsNotAskedWithoutAnAreaToCheckItsAnswerAgainst() throws Exception {
        when(index.searchPlaceIdsByName(anyString(), isNull(), eq(false), eq(0), anyInt())).thenReturn(List.of());
        when(mapbox.isAvailable()).thenReturn(true);
        when(mapbox.searchText(any())).thenReturn(List.of());

        service.search(request("Quán Mộc", "Quán Mộc"));

        verify(googleMaps, never()).search(any(), any(), any(), anyInt(), anyInt(), any());
    }

    @Test
    void mapboxAnswersVenuesNotWardsOrCities() throws Exception {
        when(index.searchPlaceIdsByName(anyString(), isNull(), eq(false), eq(0), anyInt())).thenReturn(List.of());
        when(mapbox.isAvailable()).thenReturn(true);
        when(mapbox.searchText(any())).thenReturn(List.of(
                mapboxHit("ward", "Giảng Võ", "neighborhood"),
                mapboxHit("city", "Hà Nội", "place"),
                mapboxHit("venue", "Toto Chan", "restaurant")));

        InternalPlaceSearchResponse venue = service.search(request("Toto Chan Giảng Võ Hà Nội", "Toto Chan"));
        InternalPlaceSearchResponse street = service.search(request("Giảng Võ Hà Nội", "Giảng Võ"));

        assertThat(venue.getCandidates()).extracting(InternalPlaceSearchResponse.Candidate::getMapboxId)
                .containsExactly("venue");
        assertThat(street.getCandidates()).extracting(InternalPlaceSearchResponse.Candidate::getMapboxId)
                .containsExactly("ward", "venue");
    }

    private static PlaceHit mapboxHit(String id, String name, String type) {
        return new PlaceHit(PlaceLookupProviderType.MAPBOX, id, name, "Hà Nội",
                new BigDecimal("21.03"), new BigDecimal("105.82"), type, null);
    }

    private static GoogleMapsPlace google(String placeId, String name, String address) {
        return new GoogleMapsPlace(placeId, name, address, new BigDecimal("11.94"), new BigDecimal("108.44"),
                "Restaurant", "https://maps.google.com/?cid=1", 120, new BigDecimal("4.5"));
    }

    private static Place place(UUID id, String title, String address) {
        return Place.builder().id(id).title(title).placeId("ChIJ1").address(address)
                .latitude(new BigDecimal("21.0287")).longitude(new BigDecimal("105.8524")).build();
    }

    private static Place place(UUID id, String title) {
        return Place.builder().id(id).title(title).placeId("ChIJ1")
                .latitude(new BigDecimal("21.0287")).longitude(new BigDecimal("105.8524")).build();
    }

    private static InternalPlaceSearchRequest request(String query, String name) {
        return InternalPlaceSearchRequest.builder().query(query).name(name).limit(3).build();
    }
}
