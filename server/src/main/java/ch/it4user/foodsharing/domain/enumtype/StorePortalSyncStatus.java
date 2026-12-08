package ch.it4user.foodsharing.domain.enumtype;

/** Where a pickup of a company portal stands on Foodsharing. */
public enum StorePortalSyncStatus {
    /** Changed in the portal, not yet sent to Foodsharing. */
    PENDING,
    /** Foodsharing shows the pickup as wanted. */
    SYNCED,
    /** Foodsharing has not opened the date for sign-ups yet; it is sent once it has. */
    WAITING_FOR_RELEASE,
    /** The time changed by less than 2 hours: the signed-in foodsavers were told and the pickup has a comment. */
    TIME_CHANGE_NOTIFIED,
    /** Foodsharing refused the change; retried with the next sync. */
    FAILED
}
