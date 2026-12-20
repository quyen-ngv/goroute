package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** How many activities a bulk delete or move changed. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BulkActivityResponse {
    private int changed;
}
