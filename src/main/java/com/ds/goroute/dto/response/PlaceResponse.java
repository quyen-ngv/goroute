package com.ds.goroute.dto.response;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PlaceResponse {
    private UUID id;
    private String placeId;
    private String locale;
    private String name;
    private String title;
    /** Name of the place's {@code vi} translation row (its name on signs); null when there is none. */
    private String originalName;
    private Map<String, PlaceTranslationResponse> translations;
    private String category;
    private String placeGroup;
    private List<String> subTypes;
    /** Other names the place is searched by; indexed, not a display name. */
    private List<String> searchAliases;
    private String address;
    private List<String> destinations;
    private BigDecimal latitude;
    private BigDecimal longitude;
    private Integer verificationRadiusMeters;
    /** GeoJSON geometry of the drawn verification area; only populated on single-place reads. */
    private JsonNode verificationGeometry;
    private String wardCode;
    /** Province the ward belongs to; only populated since the geo backfill fills the column. */
    private String provinceCode;
    /** Name of {@link #provinceCode}; only set by GET /places/search/grouped, to tell far places apart. */
    private String provinceName;
    private String phone;
    private String website;
    private String googleMapsLink;

    private Integer reviewCount;
    /** Trips that use the place (V225); recounted shortly after a trip changes. */
    private Integer tripUseCount;
    /** Check-ins on the place (V225); recounted shortly after a check-in. */
    private Integer checkinCount;
    /** True only in the trending list, on a place the console promoted (V302); absent otherwise. */
    private Boolean promoted;
    private BigDecimal reviewRating;
    private BigDecimal adjustedRating;
    private BigDecimal placeOverallScore;
    private Integer scoreSampleCount;
    private String scoreSource;
    private LocalDateTime lastScrapedAt;
    private Map<String, Integer> reviewsPerRating; // {"1": 53, "2": 12, ...}

    private String thumbnail;
    private List<PlaceImagesDto> images;
    private PlaceMenuDto menu;

    private String descriptions;
    private String aiDescription; // Curated for AI trip planning
    private JsonNode aiReferences; // Article/review source metadata read by AI
    private String visibilityStatus;
    /** OPEN, TEMPORARILY_CLOSED or PERMANENTLY_CLOSED, read from Google's status text (PlaceBusinessStatus). */
    private String businessStatus;
    private String priceRange;

    private Map<String, List<String>> openHours; // {"Monday": ["9 AM - 5 PM"], ...}
    private Map<String, List<String>> regular; // Regular opening hours
    private Map<String, Map<String, Integer>> popularTimes; // {"Monday": {"6": 0, "7": 17, ...}, ...}
    private List<PlaceAboutDto> about;
    private JsonNode attributes;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // Distance from search location (in km)
    private Double distance;

    // Optional: include reviews
    private List<PlaceReviewResponse> reviews;

    private List<FoodTagResponse> foodTags;
    private List<PlaceSocialVideoResponse> socialVideos;
}
