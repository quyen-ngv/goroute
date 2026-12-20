package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Body of PATCH /v1/api/trips/{tripId}/wishlist/{itemId}. Only the fields sent change:
 * {@code note} (an empty text clears it), {@code backupForActivityId} (attach the item to an
 * activity as its backup), {@code detach = true} (back to a plain wish).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateTripWishlistItemRequest {

    @Size(max = 500, message = "note must be at most 500 characters")
    @ModeratedText(contentType = ModeratedContentType.ACTIVITY, visibility = ModerationVisibility.GROUP)
    private String note;

    private UUID backupForActivityId;

    private Boolean detach;
}
