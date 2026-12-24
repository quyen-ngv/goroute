package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * A trip's shared fund: what went in, what it paid for and what is left, in total and per
 * person. {@code balance = contributed − refunded − spent}; a person's {@code spent} is their
 * shares of the expenses paid from the fund.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripFundResponse {
    private UUID id;
    private UUID tripId;
    private String name;
    private String currency;
    private WalletPersonResponse holder;
    private BigDecimal contributed;
    private BigDecimal refunded;
    private BigDecimal spent;
    private BigDecimal balance;
    /** Everyone of the trip (holder first), with zeros for who has not taken part yet. */
    private List<Member> members;
    /** Expenses paid from the fund. */
    private List<UUID> expenseIds;
    private WalletPersonResponse createdBy;
    private LocalDateTime createdAt;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Member {
        private WalletPersonResponse participant;
        private BigDecimal contributed;
        private BigDecimal refunded;
        private BigDecimal spent;
        private BigDecimal balance;
    }
}
