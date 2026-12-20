package com.ds.goroute.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/**
 * Several activities of one trip deleted, moved to one day, or put in a new order within one day,
 * in one transaction (E02-S02).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BulkActivityRequest {

    public enum Action { DELETE, MOVE, REORDER }

    @NotNull(message = "action is required")
    private Action action;

    @NotEmpty(message = "activityIds cannot be empty")
    @Size(max = 100, message = "At most 100 activities at once")
    private List<@NotNull UUID> activityIds;

    /**
     * MOVE: the day they all go to. REORDER: the day whose activities {@code activityIds} lists,
     * every one of them, in the new order.
     */
    @Min(value = 1, message = "toDayNumber must be at least 1")
    @Max(value = 400, message = "toDayNumber must be at most 400")
    private Integer toDayNumber;
}
