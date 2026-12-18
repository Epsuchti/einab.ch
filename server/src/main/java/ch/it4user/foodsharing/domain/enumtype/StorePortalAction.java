package ch.it4user.foodsharing.domain.enumtype;

/** Entries of the activity log of a company portal. */
public enum StorePortalAction {
    PORTAL_CREATED,
    LINK_CREATED,
    LINK_REVOKED,
    WEEKLY_SLOTS_CHANGED,
    /** A weekly plan was planned from a later day. */
    WEEKLY_SLOTS_PLANNED,
    /** The planned weekly plan was dropped. */
    WEEKLY_PLAN_DISCARDED,
    /** Sync: the planned weekly plan's first day came; it is now Foodsharing's regular pickups. */
    WEEKLY_PLAN_APPLIED,
    PICKUP_ADDED,
    PICKUP_CHANGED,
    PICKUP_REMOVED,
    PICKUP_RESTORED,
    /** Sync: foodsavers were signed out of a moved or removed pickup and got the reason. */
    FOODSAVERS_SIGNED_OUT,
    /** Sync: foodsavers were told about a time change of less than 2 hours. */
    FOODSAVERS_NOTIFIED,
    /** Sync: Foodsharing refused a change. */
    SYNC_FAILED,
    /** The weekly plan was hidden from the store staff on the link. */
    WEEKLY_PLAN_HIDDEN,
    /** The weekly plan is shown to the store staff on the link again. */
    WEEKLY_PLAN_SHOWN
}
