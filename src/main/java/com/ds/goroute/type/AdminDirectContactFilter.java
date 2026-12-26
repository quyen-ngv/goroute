package com.ds.goroute.type;

/**
 * Who an admin direct broadcast may reach, by when the sender last wrote to them 1:1.
 *
 * <p>Every value leaves out the people the current run has already messaged. That is what makes
 * it safe to start again after a restart stopped a run, so do not add an "anyone" value.
 */
public enum AdminDirectContactFilter {
    /** No 1:1 thread between the two yet. */
    NEVER,
    /** A 1:1 thread exists, and the sender has written nothing in it for the given days. */
    NOT_SINCE,
    /** Both of the above. */
    NEVER_OR_NOT_SINCE;

    public boolean requiresDays() {
        return this != NEVER;
    }
}
