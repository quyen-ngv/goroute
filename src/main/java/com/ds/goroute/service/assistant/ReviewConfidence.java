package com.ds.goroute.service.assistant;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How far a place's Google score can be relied on, from what the place row already holds: the
 * score, the review count, the votes per star and how many app travellers used the place.
 *
 * <p>It says "this number tells little about quality", never why: a venue that asks every table
 * for five stars and a venue with bought reviews look the same here. The AI (Pengoo, the trip
 * planner) reads it; nothing is stored and the app shows none of it.
 *
 * @param steady        the score pulled towards {@link #PRIOR_MEAN} while reviews are few; null
 *                      without a score or a review
 * @param conf          "low" or "medium"; null when the score is reliable or there is none
 * @param why           the reasons for {@code conf}; empty without one
 * @param fiveStarShare share of 5-star votes, null without a usable vote breakdown
 * @param lowStarShare  share of 1- and 2-star votes, null without a usable vote breakdown
 */
public record ReviewConfidence(BigDecimal steady, String conf, List<String> why,
                               Double fiveStarShare, Double lowStarShare) {

    static final double PRIOR_MEAN = 4.3;
    static final int PRIOR_REVIEWS = 60;
    /** Fewer votes than this, or a mean this far from the score, and the breakdown is ignored. */
    static final int MIN_BREAKDOWN_VOTES = 20;
    static final double MAX_BREAKDOWN_DRIFT = 0.3;

    private static final ReviewConfidence UNKNOWN = new ReviewConfidence(null, null, List.of(), null, null);
    private static final Pattern STAR_VOTES = Pattern.compile("\"([1-5])\"\\s*:\\s*(\\d{1,9})");
    /** The reasons that lower the confidence by themselves; two of them, or too few reviews, make it low. */
    private static final List<String> STRONG = List.of(
            "nearly_all_5_star", "polarised", "few_reviews", "high_score_small_sample");

    /**
     * @param votesPerStarJson {@code places.reviews_per_rating} ({"1": 53, …, "5": 900}), or null
     * @param trips            app trips that plan the place; null (with {@code checkins}) for a
     *                         place outside the catalogue, where app use says nothing
     */
    public static ReviewConfidence of(BigDecimal rating, Integer reviewCount, String votesPerStarJson,
                                      Integer trips, Integer checkins) {
        if (rating == null || reviewCount == null || reviewCount <= 0 || rating.signum() <= 0) return UNKNOWN;
        double score = rating.doubleValue();
        int reviews = reviewCount;
        BigDecimal steady = BigDecimal.valueOf((PRIOR_REVIEWS * PRIOR_MEAN + reviews * score) / (PRIOR_REVIEWS + reviews))
                .setScale(2, RoundingMode.HALF_UP);

        List<String> why = new ArrayList<>();
        Double fiveStar = null;
        Double lowStar = null;
        long[] votes = votesPerStar(votesPerStarJson);
        long total = votes[1] + votes[2] + votes[3] + votes[4] + votes[5];
        if (total >= MIN_BREAKDOWN_VOTES) {
            double mean = (votes[1] + 2.0 * votes[2] + 3.0 * votes[3] + 4.0 * votes[4] + 5.0 * votes[5]) / total;
            if (Math.abs(mean - score) <= MAX_BREAKDOWN_DRIFT) {
                fiveStar = (double) votes[5] / total;
                lowStar = (double) (votes[1] + votes[2]) / total;
                double middle = (double) (votes[2] + votes[3] + votes[4]) / total;
                if (fiveStar >= 0.93 && total >= 100 || fiveStar >= 0.97) why.add("nearly_all_5_star");
                if (fiveStar >= 0.70 && middle < 0.10 && lowStar >= 0.08) why.add("polarised");
                if (lowStar >= 0.20) why.add("many_low_star");
            }
        }
        // A flat 5.0 needs no breakdown to say so: thirty people and not one 4-star vote.
        if (score >= 4.95 && reviews >= MIN_BREAKDOWN_VOTES && !why.contains("nearly_all_5_star")) why.add("nearly_all_5_star");
        if (reviews < 30) why.add("few_reviews");
        if (score >= 4.8 && reviews < 200) why.add("high_score_small_sample");

        long strong = why.stream().filter(STRONG::contains).count();
        String conf = why.contains("few_reviews") || strong >= 2 ? "low" : why.isEmpty() ? null : "medium";
        if (conf == null) return new ReviewConfidence(steady, null, List.of(), fiveStar, lowStar);
        if (trips != null && checkins != null && trips == 0 && checkins == 0) why.add("no_app_travellers_yet");
        return new ReviewConfidence(steady, conf, List.copyOf(why), fiveStar, lowStar);
    }

    /** Adds {@code conf} and {@code why} to a row the AI reads; nothing when the score is reliable. */
    public void putInto(Map<String, Object> row) {
        if (conf == null) return;
        row.put("conf", conf);
        row.put("why", why);
    }

    private static long[] votesPerStar(String json) {
        long[] votes = new long[6];
        if (json == null) return votes;
        Matcher matcher = STAR_VOTES.matcher(json);
        while (matcher.find()) votes[Integer.parseInt(matcher.group(1))] = Long.parseLong(matcher.group(2));
        return votes;
    }
}
