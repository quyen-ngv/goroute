package com.ds.goroute.service.placelookup;

import com.ds.goroute.repository.MapResponseCacheRepository;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.thirdparty.scrape.ScrapePlaceSearchResponse;
import com.ds.goroute.thirdparty.scrape.ScrapeServiceClient;
import com.ds.goroute.type.BusinessConfigKey;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GoogleMapsPlaceSearchTest {

    private static final BigDecimal LAT = new BigDecimal("21.03");
    private static final BigDecimal LNG = new BigDecimal("105.85");

    private ScrapeServiceClient scrapeClient;
    private MapResponseCacheRepository cache;
    private BusinessConfigService config;
    private GoogleMapsPlaceSearch search;

    @BeforeEach
    void setUp() {
        scrapeClient = mock(ScrapeServiceClient.class);
        cache = mock(MapResponseCacheRepository.class);
        config = mock(BusinessConfigService.class);
        when(config.getBoolean(BusinessConfigKey.MAP_PROVIDER_GOOGLE_MAPS_LOOKUP_ENABLED)).thenReturn(true);
        when(cache.find(anyString(), any())).thenReturn(Optional.empty());
        search = new GoogleMapsPlaceSearch(scrapeClient, cache, config, new ObjectMapper());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Bún chả Hương Liên | Bún Chả Hương Liên - Lê Văn Hưu",
            "Manzi Exhibition Space | Manzi Exhibition Space",
            "Ăn trưa tại Cơm Gà Bà Buội | Cơm Gà Bà Buội",
            "Chùa Cầu | Chùa Cầu",
    })
    @DisplayName("Should accept the same venue under a longer or shorter name")
    void sameVenue(String asked, String found) {
        assertThat(GoogleMapsPlaceSearch.sameVenue(asked, found)).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Ăn trưa | Quán Ăn Trưa Cô Ba",
            "Quán cà phê | Quán Cà Phê Tùng",
            "Thời gian tự do | Thời Gian Cafe",
            "Nghỉ ngơi tại khách sạn | Khách sạn Mường Thanh",
            "Chợ Đà Lạt | Quảng trường Lâm Viên",
            "Ăn tối | Ăn Tối",
    })
    @DisplayName("Should reject generic stop titles and different venues")
    void differentVenue(String asked, String found) {
        assertThat(GoogleMapsPlaceSearch.sameVenue(asked, found)).isFalse();
    }

    @Test
    @DisplayName("Should return the scraper's places with their Google place id")
    void returnsPlaces() {
        ScrapePlaceSearchResponse.Candidate candidate = new ScrapePlaceSearchResponse.Candidate();
        candidate.setPlaceId("ChIJabc");
        candidate.setTitle("Manzi Exhibition Space");
        candidate.setAddress("2 ngõ Hàng Bún");
        candidate.setLatitude(new BigDecimal("21.0418"));
        candidate.setLongitude(new BigDecimal("105.8452"));
        candidate.setGoogleMapsLink("https://www.google.com/maps/search/?api=1&query=Manzi&query_place_id=ChIJabc");
        candidate.setReviewText("1.234");
        candidate.setRatingText("4,7");
        ScrapePlaceSearchResponse response = new ScrapePlaceSearchResponse();
        response.setCandidates(List.of(candidate));
        when(scrapeClient.searchPlacesNear(anyString(), any(), any(), anyInt(), anyInt())).thenReturn(response);

        List<GoogleMapsPlace> places = search.search("Manzi", LAT, LNG, 30_000, 5);

        assertThat(places).singleElement().satisfies(place -> {
            assertThat(place.placeId()).isEqualTo("ChIJabc");
            assertThat(place.address()).isEqualTo("2 ngõ Hàng Bún");
            assertThat(place.reviewCount()).isEqualTo(1234);
            assertThat(place.rating()).isEqualByComparingTo("4.7");
        });
    }

    @Test
    @DisplayName("Should answer an empty list, not an error, when the scraper fails")
    void neverThrows() {
        when(scrapeClient.searchPlacesNear(anyString(), any(), any(), anyInt(), anyInt()))
                .thenThrow(new IllegalStateException("scraper down"));

        assertThat(search.search("Manzi", LAT, LNG, 30_000, 5)).isEmpty();
    }

    @Test
    @DisplayName("Should not call the scraper when the lookup is switched off")
    void switchedOff() {
        when(config.getBoolean(BusinessConfigKey.MAP_PROVIDER_GOOGLE_MAPS_LOOKUP_ENABLED)).thenReturn(false);

        assertThat(search.search("Manzi", LAT, LNG, 30_000, 5)).isEmpty();
        verify(scrapeClient, never()).searchPlacesNear(anyString(), any(), any(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("Should ask Google in the app language, English being the default search")
    void language() {
        ScrapePlaceSearchResponse response = new ScrapePlaceSearchResponse();
        response.setCandidates(List.of());
        when(scrapeClient.searchPlacesNear(anyString(), any(), any(), anyInt(), anyInt(), eq("vi"))).thenReturn(response);

        search.search("Chợ đêm", LAT, LNG, 30_000, 5, "vi");

        verify(scrapeClient).searchPlacesNear(anyString(), any(), any(), anyInt(), anyInt(), eq("vi"));
        assertThat(GoogleMapsPlaceSearch.googleLanguage("en")).isNull();
        assertThat(GoogleMapsPlaceSearch.googleLanguage("zh-Hant")).isEqualTo("zh-TW");
        assertThat(GoogleMapsPlaceSearch.googleLanguage("zh")).isEqualTo("zh-CN");
        assertThat(GoogleMapsPlaceSearch.googleLanguage("vi_VN")).isEqualTo("vi");
    }

    @Test
    @DisplayName("Should map a 50 km radius to a city-wide zoom")
    void zoom() {
        assertThat(GoogleMapsPlaceSearch.zoomFor(50_000)).isBetween(9, 11);
        assertThat(GoogleMapsPlaceSearch.zoomFor(2_000)).isBetween(14, 16);
    }
}
