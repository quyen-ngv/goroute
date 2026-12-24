package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Create or change a trip's shared fund. On create {@code holder} and {@code currency} are
 * required; on update every field is optional and an absent one stays as it is.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripFundRequest {
    /** Who keeps the fund's money: a user or a guest member of the trip. */
    @Valid
    private LedgerParticipantRequest holder;

    /** ISO 4217; changes only while the fund has no entries and no expenses. */
    @Size(min = 3, max = 3)
    private String currency;

    @Size(max = 100)
    @ModeratedText(contentType = ModeratedContentType.EXPENSE, visibility = ModerationVisibility.GROUP)
    private String name;
}
