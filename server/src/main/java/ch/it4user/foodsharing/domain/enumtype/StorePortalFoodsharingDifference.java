package ch.it4user.foodsharing.domain.enumtype;

/** A pickup that was changed directly on Foodsharing, so it differs from the company portal. */
public enum StorePortalFoodsharingDifference {
    /** The store deleted the pickup in the portal, and it was opened again on Foodsharing. */
    REOPENED_ON_FOODSHARING,
    /** The pickup was added on Foodsharing; the portal took it over. */
    ADDED_ON_FOODSHARING,
    /** The pickup was deleted on Foodsharing; the portal does not open it again until the store decides. */
    REMOVED_ON_FOODSHARING
}
