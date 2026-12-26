package com.ds.goroute.entity;

import com.ds.goroute.type.ExpenseCategory;
import com.ds.goroute.type.PaymentSource;
import com.ds.goroute.type.SplitMethod;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Expense {
    private UUID id;
    private UUID tripId;
    private UUID activityId;
    private BigDecimal amount;
    private String currency;
    private BigDecimal exchangeRate;
    private BigDecimal amountInTripCurrency;
    private ExpenseCategory category;
    private String description;
    private UUID paidBy;
    private String paidByGuestName; // Treat as both username and fullName
    private UUID paidByGuestMemberId; // Reference to trip_members.id for guest payer
    private String receiptUrl;
    private String[] photoUrls;
    /** The day the money was spent, which is not always the day the row was written. */
    private LocalDateTime expenseDate;
    /** Null on rows written before V268 or by an old app build. */
    private SplitMethod splitMethod;
    /** Paid from the trip fund (V314): its payer row is the fund's holder at the time. */
    private UUID fundId;
    /** Cash, card, e-wallet... (V326). Null when the person did not say. */
    private PaymentSource paymentSource;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
