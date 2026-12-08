package ch.it4user.foodsharing.domain.enumtype;

/** Entries of the activity log of a company portal. */
public enum StorePortalAction {
    PORTAL_CREATED,
    LINK_CREATED,
    LINK_REVOKED,
    WEEKLY_SLOTS_CHANGED,
    PICKUP_ADDED,
    PICKUP_CHANGED,
    PICKUP_REMOVED,
    PICKUP_RESTORED,
    /** Sync: foodsavers were signed out of a moved or removed pickup and got the reason. */
    FOODSAVERS_SIGNED_OUT,
    /** Sync: foodsavers were told about a time change of less than 2 hours. */
    FOODSAVERS_NOTIFIED,
    /** Sync: Foodsharing refused a change. */
    SYNC_FAILED
}
