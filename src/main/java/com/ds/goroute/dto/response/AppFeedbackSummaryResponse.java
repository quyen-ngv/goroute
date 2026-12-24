package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** GET /v1/api/admin/app-feedback/summary: the last {@code days} days of feedback at a glance. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppFeedbackSummaryResponse {
    private int days;
    private long total;
    private long ratingCount;
    /** NULL when nothing in the window carries a rating. */
    private Double averageRating;
    private long newCount;
    /** Most used first. */
    private List<Bucket> tags;
    /** "1".."5", only the star counts that occur. */
    private List<Bucket> ratings;
    private List<Bucket> types;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Bucket {
        private String key;
        private long count;
    }
}
