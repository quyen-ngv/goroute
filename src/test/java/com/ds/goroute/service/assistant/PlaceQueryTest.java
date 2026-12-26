package com.ds.goroute.service.assistant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlaceQueryTest {

    @Test
    void aKindAndFillerBecomeATypeFilterWithNoNameWords() {
        PlaceQuery query = PlaceQuery.of("quán cà phê dễ gặp gỡ bạn mới", null, null);

        assertThat(query.words()).isNull();
        assertThat(query.subTypes()).containsExactly("CAFE");
        assertThat(query.groups()).containsExactly("FOOD_AND_DRINK");
    }

    @Test
    void aDishStaysAsNameWordsBesideItsKind() {
        PlaceQuery query = PlaceQuery.of("quán bún chả cá ngon", null, null);

        assertThat(query.words()).isEqualTo("bún chả cá");
        assertThat(query.subTypes()).isNull();
    }

    @Test
    void askingForSomewhereToSleepSearchesAccommodationOnly() {
        PlaceQuery query = PlaceQuery.of("khách sạn gần biển Mỹ Khê", null, null);

        assertThat(query.words()).isEqualTo("mỹ khê");
        assertThat(query.subTypes()).isNull();
        assertThat(query.groups()).containsExactly("ACCOMMODATION");
        assertThat(PlaceQuery.of(null, List.of("BEACH"), "stay").groups()).containsExactly("ACCOMMODATION");
    }

    @Test
    void theLongestKindPhraseWins() {
        PlaceQuery query = PlaceQuery.of("quán board game", null, null);

        assertThat(query.words()).isNull();
        assertThat(query.subTypes()).containsExactly("ENTERTAINMENT");
        assertThat(query.groups()).containsExactly("ATTRACTIONS");
    }

    @Test
    void typesChosenByTheModelAreKeptAndKindWordsDropped() {
        PlaceQuery query = PlaceQuery.of("cafe sách", List.of("cafe", "nonsense"), "food");

        assertThat(query.words()).isEqualTo("sách");
        assertThat(query.subTypes()).containsExactly("CAFE");
        assertThat(query.groups()).containsExactly("FOOD_AND_DRINK");
    }

    @Test
    void kindsOfBothFamiliesLeaveTheGroupOpen() {
        PlaceQuery query = PlaceQuery.of("bảo tàng và cà phê", null, null);

        assertThat(query.subTypes()).containsExactlyInAnyOrder("MUSEUM", "CAFE");
        assertThat(query.groups()).isNull();
    }

    @Test
    void theTypesWinOverAKindThatWouldFilterThemOut() {
        PlaceQuery query = PlaceQuery.of(null, List.of("SEAFOOD", "MARKET"), "food");

        assertThat(query.subTypes()).containsExactly("SEAFOOD", "MARKET");
        assertThat(query.groups()).isNull();
    }

    @Test
    void aMorningFishMarketIsAMarketButChoMinhIsNot() {
        assertThat(PlaceQuery.of("chợ cá buổi sáng", null, null).subTypes()).containsExactly("MARKET");
        assertThat(PlaceQuery.of("cho mình quán phở", null, null).subTypes()).isNull();
    }

    @Test
    void aPlainNameIsSearchedAsIs() {
        PlaceQuery query = PlaceQuery.of("Cộng", null, null);

        assertThat(query.words()).isEqualTo("cộng");
        assertThat(query.subTypes()).isNull();
        assertThat(query.groups()).isNull();
    }

    /** Names the search used to cut to a fragment (prod 2026-12). */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Đại Nội | đại nội",
            "Cầu Đất | cầu đất",
            "Trà Sư | trà sư",
            "rừng tràm Trà Sư | tràm trà sư",
            "Óc Eo | óc eo",
            "Nhà thờ Lớn | nhà thờ lớn",
            "Chill'n House | chill'n house",
            "cầu Rồng | cầu rồng",
            "Hải Sản Bé Mặn | hải sản bé mặn",
    })
    void aProperNameIsKeptWhole(String asked, String words) {
        PlaceQuery query = PlaceQuery.of(asked, null, null);

        assertThat(query.words()).isEqualTo(words);
    }

    @Test
    void aNameHoldingAKindWordGetsNoTypeFromIt() {
        assertThat(PlaceQuery.of("Trà Sư", null, null).subTypes()).isNull();
        assertThat(PlaceQuery.of("Óc Eo", null, null).subTypes()).isNull();
        assertThat(PlaceQuery.of("Cầu Đất", null, "sight").groups()).containsExactly("ATTRACTIONS");
    }

    /** Kind-only and vibe-only requests still become a type filter with no name words. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "quán cà phê yên tĩnh | CAFE",
            "quan ca phe yen tinh | CAFE",
            "cafe | CAFE",
            "trà sữa gần đây | TEA",
            "quán ốc ngon | SEAFOOD",
            "hai san | SEAFOOD",
            "bảo tàng | MUSEUM",
            "chùa đẹp | SPIRITUAL",
            "bãi biển đẹp | BEACH",
            "chợ đêm | MARKET",
            "rooftop bar | BAR",
            "nhà thờ | SPIRITUAL",
    })
    void aKindAloneIsStillATypeFilter(String asked, String subType) {
        PlaceQuery query = PlaceQuery.of(asked, null, null);

        assertThat(query.words()).isNull();
        assertThat(query.subTypes()).containsExactly(subType);
    }

    @Test
    void aTypeFromTheModelKeepsOtherKindWordsInTheName() {
        PlaceQuery query = PlaceQuery.of("chùa cầu", List.of("HERITAGE"), "sight");

        assertThat(query.words()).isEqualTo("chùa cầu");
        assertThat(query.subTypes()).containsExactly("HERITAGE");
    }
}
