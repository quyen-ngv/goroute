package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** How many feedback rows share one value (a tag, a star count, a type) in the console summary. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AppFeedbackBucket {
    private String key;
    private long count;
}
