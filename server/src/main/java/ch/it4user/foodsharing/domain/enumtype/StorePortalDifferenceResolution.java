package ch.it4user.foodsharing.domain.enumtype;

/** How the store settles a difference made on Foodsharing. */
public enum StorePortalDifferenceResolution {
    /** The portal stays as it is; Foodsharing is set back to it. */
    KEEP_PORTAL,
    /** The portal takes what Foodsharing has. */
    ACCEPT_FOODSHARING
}
