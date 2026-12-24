package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * {@code GET /trips/{tripId}/fund}: whether the viewer may use the fund at all
 * (LEDGER.SHARED_FUND_ENABLED or a beta user), whether they may set it up (owner or editor),
 * and the fund, null when the trip has none.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripFundStateResponse {
    private Boolean enabled;
    private Boolean canManage;
    private TripFundResponse fund;
}
