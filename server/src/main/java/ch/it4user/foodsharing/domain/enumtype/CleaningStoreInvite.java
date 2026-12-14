package ch.it4user.foodsharing.domain.enumtype;

/** When people are added to the team of the Bezirk's cleaning store. */
public enum CleaningStoreInvite {
    /** When the verification message is marked as sent, which releasing for the verification also does. */
    ON_RELEASE,
    /** When the person is verified in einab.ch. */
    ON_VERIFIED,
    NEVER
}
