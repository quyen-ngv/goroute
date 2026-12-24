package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Totals of a window of feedback (the console summary). */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AppFeedbackRatingStats {
    private long total;
    private long ratingCount;
    /** NULL when no row in the window has a rating. */
    private Double averageRating;
    private long newCount;
}
