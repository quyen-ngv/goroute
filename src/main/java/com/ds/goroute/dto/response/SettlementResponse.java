package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** One payment between two people (epic 05 §8.4). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SettlementResponse {
    private UUID id;
    private UUID tripId;
    private WalletPersonResponse from;
    private WalletPersonResponse to;
    private BigDecimal amount;
    private String currency;
    private String method;
    private String note;
    private LocalDateTime paidAt;
    private BigDecimal originalAmount;
    private String originalCurrency;
    private WalletPersonResponse createdBy;
    private LocalDateTime createdAt;
    private Boolean deleted;
    /** PAYMENT, SHARE_MARK, FUND_CONTRIBUTION, FUND_REFUND or FUND_HANDOVER (V314). */
    private String kind;
    /** The trip fund a FUND_* settlement belongs to. */
    private UUID fundId;
    /** The share an old build's "mark as paid" stands for (SHARE_MARK). */
    private UUID splitId;
    /** Last edit through PUT /settlements/{id}; null when never edited. */
    private LocalDateTime editedAt;
    /**
     * For a deleted one: whether restore is allowed. False for a "mark as paid" whose share no
     * longer exists, changed amount or was marked paid again since.
     */
    private Boolean restorable;
}
