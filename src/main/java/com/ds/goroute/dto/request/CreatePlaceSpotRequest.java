package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;
import com.ds.goroute.type.PlaceSpotKind;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/** POST /v1/api/place-spots: a place Google Maps does not have (epic 09, S06). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreatePlaceSpotRequest {

    @NotBlank
    @Size(min = 2, max = 120)
    @ModeratedText(contentType = ModeratedContentType.USER_PLACE, visibility = ModerationVisibility.PUBLIC)
    private String name;

    @NotNull
    private PlaceSpotKind kind;

    @NotNull
    @DecimalMin("-90") @DecimalMax("90")
    private Double latitude;

    @NotNull
    @DecimalMin("-180") @DecimalMax("180")
    private Double longitude;

    /** AREA only (default 300); ignored for every other kind. */
    @Min(50) @Max(5000)
    private Integer radiusMeters;

    @Size(max = 1000)
    @ModeratedText(contentType = ModeratedContentType.USER_PLACE, visibility = ModerationVisibility.PUBLIC)
    private String description;

    @Min(1) @Max(5)
    private Integer overallRating;

    @Size(max = 2000)
    @ModeratedText(contentType = ModeratedContentType.USER_PLACE, visibility = ModerationVisibility.PUBLIC)
    private String reviewText;

    /** Storage URLs only; anything else is dropped. */
    @Size(max = 10)
    private List<String> photos;

    /** The caller's own check-in the spot came from. */
    private UUID checkinId;
}
