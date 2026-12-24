package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One person the author tagged as having been on a check-in with them ("Đi cùng", V315).
 *
 * <p>The row belongs to both: the author sets the whole list when posting or editing, and the
 * tagged person may delete their own row ("Gỡ tôi khỏi bài này").
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserCheckinCompanion {

    private UUID checkinId;

    /** The tagged person. */
    private UUID userId;

    /** The author who tagged them. */
    private UUID taggedBy;

    private LocalDateTime createdAt;
}
