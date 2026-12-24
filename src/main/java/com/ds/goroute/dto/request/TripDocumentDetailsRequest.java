package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * What describes a trip document (E02-S09): the {@code metadata} part of the upload and the body
 * of PATCH. A PATCH sends the whole new state; a field left null is cleared, except {@code type}
 * and {@code visibility}, which keep their value.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripDocumentDetailsRequest {

    /** A {@code TripDocumentType} name; OTHER when absent on upload. */
    @Size(max = 30)
    private String type;

    @NotBlank(message = "title is required")
    @Size(max = 200, message = "title must be at most 200 characters")
    @ModeratedText(contentType = ModeratedContentType.ACTIVITY, visibility = ModerationVisibility.GROUP)
    private String title;

    @Size(max = 500, message = "note must be at most 500 characters")
    @ModeratedText(contentType = ModeratedContentType.ACTIVITY, visibility = ModerationVisibility.GROUP)
    private String note;

    /** yyyy-MM-dd, local at the destination. */
    @Pattern(regexp = "\\d{4}-\\d{2}-\\d{2}", message = "documentDate must be yyyy-MM-dd")
    private String documentDate;

    /** HH:mm, local at the destination. */
    @Pattern(regexp = "\\d{2}:\\d{2}", message = "documentTime must be HH:mm")
    private String documentTime;

    /** An activity of the trip (a lodging is one); wins over {@code dayNumber}. */
    private UUID activityId;

    @Min(1)
    @Max(400)
    private Integer dayNumber;

    /** PRIVATE (default) or TRIP; an ID_DOCUMENT is always PRIVATE. */
    @Size(max = 10)
    private String visibility;

    /** The file is a QR code or barcode shown at a gate. */
    private Boolean code;
}
