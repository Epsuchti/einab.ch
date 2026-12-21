package ch.it4user.foodsharing.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The sync found changes made directly on Foodsharing that differ from the company portal; published once per sync. */
public record StorePortalFoodsharingDifferenceEvent(UUID portalId, List<Difference> differences) {

    public enum Kind {
        /** A pickup the store deleted was opened again on Foodsharing. */
        PICKUP_REOPENED,
        /** A pickup was added on Foodsharing. */
        PICKUP_ADDED,
        /** A pickup was deleted on Foodsharing. */
        PICKUP_REMOVED,
        /** The weekly pickups were changed on Foodsharing. */
        WEEKLY_PLAN_CHANGED,
        /** Foodsharing's booking window is 0: weekly pickups are switched off there. */
        REGULAR_PICKUPS_OFF
    }

    /** {@code date} is the pickup's time (null for the weekly plan); {@code by} who did it, when Foodsharing's log says. */
    public record Difference(Kind kind, Instant date, String by) {}
}
