package com.ds.goroute.type;

/**
 * The reason the author is told when moderation hides, rejects or removes their content.
 *
 * <p>Deliberately coarser than {@link ModerationCategory}: the category is the operator's
 * classification for the queue and the metrics, the reason is the one line the author reads
 * (app key {@code moderation.reasons.<NAME>}). Every takedown carries one; an operator picks it
 * in the console, an automatic takedown derives it from the category.
 */
public enum TakedownReason {
    /** Spam, advertising, scams, off-platform deals. */
    SPAM,
    /** Sexual, violent or otherwise shocking content, drugs and weapons, political provocation. */
    OFFENSIVE,
    /** False, misleading or unrelated to the place or trip it was posted on. */
    MISLEADING,
    /** Copyrighted material or a photo that belongs to somebody else. */
    COPYRIGHT,
    /** Somebody's personal data: phone numbers, addresses, faces without consent. */
    PERSONAL_DATA,
    /** Hate speech, hate symbols, harassment. */
    HATE_HARASSMENT,
    /** Anything else; the operator's note says what. */
    OTHER;

    /** The reason an automatic or category-only takedown reports. {@code null} reads as OTHER. */
    public static TakedownReason fromCategory(ModerationCategory category) {
        if (category == null) {
            return OTHER;
        }
        return switch (category) {
            case SPAM, SCAM -> SPAM;
            case SEXUAL, VIOLENCE, DRUGS_WEAPONS, POLITICAL -> OFFENSIVE;
            case HATE_SPEECH, HATE_SYMBOL, HARASSMENT -> HATE_HARASSMENT;
            case PERSONAL_DATA -> PERSONAL_DATA;
            case COPYRIGHT -> COPYRIGHT;
        };
    }

    /** The explicit choice when there is one, otherwise what the category implies. */
    public static TakedownReason resolve(TakedownReason chosen, ModerationCategory category) {
        return chosen != null ? chosen : fromCategory(category);
    }
}
