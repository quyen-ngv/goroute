package com.ds.goroute.dto.request;

import com.ds.goroute.type.AdminDirectContactFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** Who writes, and who they write to. The send adds the content. */
@Data
public class AdminDirectBroadcastPreviewRequest {

    /** Account the message is sent from, as it appears in the recipients' inbox. */
    @NotBlank
    @Size(max = 100)
    private String senderUsername;

    /** Same segments as an announcement; {@code onlyWithDevice} defaults to false here. */
    @NotNull(message = "Audience is required")
    @Valid
    private AdminNotificationAudienceRequest audience;

    @NotNull(message = "Contact filter is required")
    private AdminDirectContactFilter contactFilter;

    /** Days since the sender last wrote to the person; required by the {@code NOT_SINCE} filters. */
    @Min(value = 1, message = "notMessagedDays must be at least 1")
    @Max(value = 3650, message = "notMessagedDays must not exceed 3650")
    private Integer notMessagedDays;
}
