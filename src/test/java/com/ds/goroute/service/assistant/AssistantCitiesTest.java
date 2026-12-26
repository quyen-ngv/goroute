package com.ds.goroute.service.assistant;

import com.ds.goroute.entity.LocationImage;
import com.ds.goroute.repository.LocationImageRepository;
import com.ds.goroute.service.placelookup.PlaceHit;
import com.ds.goroute.service.placelookup.PlaceLookupProviderType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Asked city (folded, as the tool sends it to the matcher) against the area the trigram match returned. */
class AssistantCitiesTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "da lat | Đà Lạt",
            "dalat | Đà Lạt",
            "sa pa | Sapa",
            "nha trag | Nha Trang",
            "hoi an | Hội An",
            "chau doc | An Giang (Châu Đốc)",
            "binh ba | Cam Ranh - Bình Ba",
            "thanh pho da nang | Đà Nẵng",
            "ho chi minh | Hồ Chí Minh",
    })
    void theSameCityIsAccepted(String asked, String area) {
        assertThat(AssistantCities.sameCity(asked, area)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Hồ Chí Minh", "TP. Hồ Chí Minh", "TP.HCM", "TPHCM", "Thành phố Hồ Chí Minh",
            "Ho Chi Minh City", "HCMC", "Saigon", "Sài Gòn, Việt Nam"})
    void everyNameOfHoChiMinhCityIsTheCataloguesSaiGon(String asked) {
        LocationImage saiGon = LocationImage.builder().id(UUID.randomUUID()).fullAddress("Sài Gòn").build();
        LocationImageRepository areas = mock(LocationImageRepository.class);
        when(areas.findBestMatch("sai gon")).thenReturn(Optional.of(saiGon));
        when(areas.findById(saiGon.getId())).thenReturn(Optional.of(saiGon));

        assertThat(AssistantCities.find(areas, asked)).contains(saiGon);
    }

    @Test
    void theMapsAreaIsTheOneOfThatNameOrItsNameInAnotherLanguage() {
        assertThat(AssistantCities.pick("Vinh", List.of(area("Vịnh Chesapeake"), area("Vinh")))).map(PlaceHit::name)
                .contains("Vinh");
        assertThat(AssistantCities.pick("Vinh", List.of(area("Vịnh Chesapeake")))).isEmpty();
        assertThat(AssistantCities.pick("Japan", List.of(area("Nhật Bản")))).isPresent();
        assertThat(AssistantCities.pick("Turpan", List.of(area("Turfan")))).isPresent();
        assertThat(AssistantCities.pick("Quận 3, Hồ Chí Minh", List.of(area("Minh Châu")))).isEmpty();
    }

    @Test
    void anUnknownDistrictFallsBackToTheCityNamedAfterTheComma() {
        LocationImage saiGon = LocationImage.builder().id(UUID.randomUUID()).fullAddress("Sài Gòn").build();
        LocationImageRepository areas = mock(LocationImageRepository.class);
        when(areas.findBestMatch("sai gon")).thenReturn(Optional.of(saiGon));
        when(areas.findById(saiGon.getId())).thenReturn(Optional.of(saiGon));

        assertThat(AssistantCities.findWider(areas, "Quận 3, Hồ Chí Minh")).contains(saiGon);
        assertThat(AssistantCities.findWider(areas, "Quận 3")).isEmpty();
    }

    private static PlaceHit area(String name) {
        return new PlaceHit(PlaceLookupProviderType.MAPBOX, name, name, null, BigDecimal.ONE, BigDecimal.ONE, "place", null);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "bang coc | Cao Bằng",
            "sapporo | Sapa",
            "tri ton | Quảng Trị",
            "binh ba | Ninh Bình",
            "ha tien | Hà Tĩnh",
            "tokyo | Kon Tum",
            "ha noi | Hà Nam",
    })
    void aLookAlikeIsRefused(String asked, String area) {
        assertThat(AssistantCities.sameCity(asked, area)).isFalse();
    }
}
