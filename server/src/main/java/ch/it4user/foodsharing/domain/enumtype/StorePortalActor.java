package ch.it4user.foodsharing.domain.enumtype;

/** Who did something in a company portal. */
public enum StorePortalActor {
    /** The store staff, through the portal link. */
    STORE,
    /** The responsible person (store manager on Foodsharing) who owns the portal. */
    OWNER,
    /** The sync with Foodsharing. */
    SYSTEM
}
