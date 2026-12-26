package com.ds.goroute.service.assistant;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Scores, counts and vote breakdowns below are real catalogue rows (prod sample, 2026-12-26). */
class ReviewConfidenceTest {

    private static ReviewConfidence of(String rating, int reviews, String votes, Integer trips, Integer checkins) {
        return ReviewConfidence.of(new BigDecimal(rating), reviews, votes, trips, checkins);
    }

    @Test
    void aPerfectScoreFromAHundredReviewsReadsLower() {
        ReviewConfidence result = of("5.0", 102, null, 4, 0);

        assertThat(result.steady()).isEqualByComparingTo("4.74");
        assertThat(result.conf()).isEqualTo("low");
        assertThat(result.why()).containsExactly("nearly_all_5_star", "high_score_small_sample");
    }

    @Test
    void aBusyPlaceWithAnOrdinarySpreadIsReliable() {
        ReviewConfidence result = of("4.5", 1679, "{\"1\": 23, \"2\": 27, \"3\": 121, \"4\": 377, \"5\": 1131}", 31, 1);

        assertThat(result.steady()).isEqualByComparingTo("4.49");
        assertThat(result.conf()).isNull();
        assertThat(result.why()).isEmpty();
        assertThat(of("4.5", 258, "{\"1\": 18, \"2\": 4, \"3\": 7, \"4\": 41, \"5\": 188}", 17, 0).conf()).isNull();
    }

    @Test
    void nearlyOnlyFiveStarsOnASmallSampleIsLow() {
        ReviewConfidence result = of("4.9", 151, "{\"3\": 2, \"4\": 7, \"5\": 142}", 13, 0);

        assertThat(result.steady()).isEqualByComparingTo("4.73");
        assertThat(result.conf()).isEqualTo("low");
        assertThat(result.why()).containsExactly("nearly_all_5_star", "high_score_small_sample");
    }

    @Test
    void noAppTravellerIsSaidOnlyBesideAnotherReason() {
        assertThat(of("4.9", 177, "{\"1\": 1, \"2\": 1, \"3\": 2, \"4\": 8, \"5\": 165}", 0, 0).why())
                .containsExactly("nearly_all_5_star", "high_score_small_sample", "no_app_travellers_yet");
        assertThat(of("4.4", 812, "{\"1\": 32, \"2\": 19, \"3\": 74, \"4\": 171, \"5\": 516}", 0, 0).conf()).isNull();
        // A map place has no app counts at all: nothing is said about travellers.
        assertThat(of("5.0", 129, null, null, null).why()).containsExactly("nearly_all_5_star", "high_score_small_sample");
    }

    @Test
    void fewReviewsAreLowWhateverTheScore() {
        assertThat(of("4.8", 16, "{\"3\": 1, \"4\": 2, \"5\": 13}", 12, 1))
                .satisfies(result -> {
                    assertThat(result.conf()).isEqualTo("low");
                    assertThat(result.why()).containsExactly("few_reviews", "high_score_small_sample");
                    assertThat(result.fiveStarShare()).isNull();
                });
        assertThat(of("4.4", 25, "{\"1\": 1, \"3\": 3, \"4\": 5, \"5\": 16}", 7, 0).why()).containsExactly("few_reviews");
    }

    @Test
    void thirtyVotesAllFiveStarsAreLow() {
        assertThat(of("5.0", 30, null, 5, 1).conf()).isEqualTo("low");
        assertThat(of("5.0", 30, "{\"5\": 30}", 5, 1).why()).containsExactly("nearly_all_5_star", "high_score_small_sample");
    }

    @Test
    void loveItOrHateItIsPolarised() {
        ReviewConfidence result = of("4.6", 81, "{\"1\": 6, \"2\": 1, \"4\": 6, \"5\": 68}", 8, 0);

        assertThat(result.conf()).isEqualTo("medium");
        assertThat(result.why()).containsExactly("polarised");
    }

    @Test
    void aFifthOfLowStarsIsFlagged() {
        ReviewConfidence result = of("4.0", 899, "{\"1\": 163, \"2\": 27, \"3\": 39, \"4\": 96, \"5\": 574}", 8, 0);

        assertThat(result.steady()).isEqualByComparingTo("4.02");
        assertThat(result.conf()).isEqualTo("medium");
        assertThat(result.why()).containsExactly("many_low_star");
        assertThat(of("3.7", 59, "{\"1\": 15, \"2\": 1, \"3\": 2, \"4\": 8, \"5\": 33}", 4, 0).why())
                .containsExactly("many_low_star");
    }

    @Test
    void aBreakdownThatDisagreesWithTheScoreIsIgnored() {
        // 4.0 on the listing, yet votes that average 4.9: stale data, not a signal.
        ReviewConfidence result = of("4.0", 402, "{\"1\": 3, \"2\": 2, \"3\": 3, \"4\": 5, \"5\": 389}", 2, 0);

        assertThat(result.conf()).isNull();
        assertThat(result.fiveStarShare()).isNull();
    }

    @Test
    void aPlaceWithoutAScoreSaysNothing() {
        assertThat(ReviewConfidence.of(null, 40, null, 0, 0).steady()).isNull();
        assertThat(ReviewConfidence.of(new BigDecimal("4.5"), 0, null, 0, 0).conf()).isNull();
        Map<String, Object> row = new LinkedHashMap<>();
        ReviewConfidence.of(new BigDecimal("4.5"), null, null, 0, 0).putInto(row);
        assertThat(row).isEmpty();
    }
}
