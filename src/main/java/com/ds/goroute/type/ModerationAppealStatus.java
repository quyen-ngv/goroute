package com.ds.goroute.type;

/**
 * One appeal per takedown (V316 {@code moderation_appeals}). PENDING until an operator
 * decides: RESTORED brings the content back, UPHELD keeps it hidden with a final note.
 */
public enum ModerationAppealStatus {
    PENDING,
    RESTORED,
    UPHELD
}
