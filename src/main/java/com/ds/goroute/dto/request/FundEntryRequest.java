package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;
import com.ds.goroute.type.SettlementMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Money into the fund from a member ("nộp quỹ"), or out of it back to a member ("hoàn quỹ"). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FundEntryRequest {
    @NotNull(message = "Who is required")
    @Valid
    private LedgerParticipantRequest member;

    /** In the fund's currency. */
    @NotNull(message = "Amount is required")
    @Positive(message = "Amount must be positive")
    private BigDecimal amount;

    /** CONTRIBUTION (default) or REFUND. */
    private String type;

    /** Absent means CASH. */
    private SettlementMethod method;

    @Size(max = 500)
    @ModeratedText(contentType = ModeratedContentType.EXPENSE, visibility = ModerationVisibility.GROUP)
    private String note;

    /** Absent means now. */
    private LocalDateTime paidAt;
}
