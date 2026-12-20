package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Body of POST /v1/api/trips/{tripId}/wishlist. A catalogue place is named by {@code placeId}
 * and then needs nothing else (the server reads its name, address and point); any other place
 * needs a {@code name}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateTripWishlistItemRequest {

    /** A {@code places.id}; null for a map place or a place typed by hand. */
    private UUID placeId;

    @Size(max = 255)
    private String mapboxId;

    @Size(max = 255, message = "name must be at most 255 characters")
    @ModeratedText(contentType = ModeratedContentType.ACTIVITY, visibility = ModerationVisibility.GROUP)
    private String name;

    @Size(max = 500, message = "address must be at most 500 characters")
    @ModeratedText(contentType = ModeratedContentType.ACTIVITY, visibility = ModerationVisibility.GROUP)
    private String address;

    @DecimalMin("-90")
    @DecimalMax("90")
    private BigDecimal lat;

    @DecimalMin("-180")
    @DecimalMax("180")
    private BigDecimal lng;

    @Size(max = 50)
    private String category;

    @Size(max = 2000)
    private String photoUrl;

    @Size(max = 500, message = "note must be at most 500 characters")
    @ModeratedText(contentType = ModeratedContentType.ACTIVITY, visibility = ModerationVisibility.GROUP)
    private String note;

    /** Set to save the place as a backup option of this activity instead of a plain wish. */
    private UUID backupForActivityId;
}
