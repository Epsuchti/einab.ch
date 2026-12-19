package ch.it4user.foodsharing.domain.entity;

import ch.it4user.foodsharing.domain.enumtype.StorePortalFoodsharingDifference;
import ch.it4user.foodsharing.domain.enumtype.StorePortalSyncStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One pickup in the calendar of a company portal. {@link #pickupDate} is what the store wants,
 * {@link #foodsharingDate} the pickup on Foodsharing that belongs to it; the sync brings Foodsharing in line.
 */
@Entity
@Table(name = "store_portal_pickups")
@Getter
@Setter
@NoArgsConstructor
public class StorePortalPickup extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "portal_id", nullable = false)
    private StorePortal portal;

    @Column(name = "pickup_date", nullable = false)
    private Instant pickupDate;

    /** The occurrence of the weekly slots this pickup came from; null for pickups the store added. */
    @Column(name = "schedule_date")
    private Instant scheduleDate;

    /** The pickup on Foodsharing that belongs to this row; null while there is none. */
    @Column(name = "foodsharing_date")
    private Instant foodsharingDate;

    /** The regular pickup at {@link #scheduleDate} was cancelled on Foodsharing (moved or removed). */
    @Column(name = "schedule_cancelled", nullable = false)
    private boolean scheduleCancelled;

    @Column(name = "total_slots", nullable = false)
    private int totalSlots;

    @Column(name = "description", length = 100)
    private String description;

    @Column(name = "removed", nullable = false)
    private boolean removed;

    /** Changed by the store, so a change of the weekly slots leaves it as it is. */
    @Column(name = "manually_changed", nullable = false)
    private boolean manuallyChanged;

    /** Reason given by the store, passed on to the foodsavers who are affected. */
    @Column(name = "note", length = 500)
    private String note;

    /** Foodsavers signed in on Foodsharing, as last seen. Only the number is kept: the portal shows no names. */
    @Column(name = "booked_slots", nullable = false)
    private int bookedSlots;

    /** Foodsharing user ids already told about a small time change (comma-separated). */
    @Column(name = "notified_user_ids", length = 2000)
    private String notifiedUserIds;

    @Enumerated(EnumType.STRING)
    @Column(name = "sync_status", nullable = false, length = 30)
    private StorePortalSyncStatus syncStatus = StorePortalSyncStatus.PENDING;

    @Column(name = "sync_message", length = 2000)
    private String syncMessage;

    @Column(name = "synced_at")
    private Instant syncedAt;

    /** Changed directly on Foodsharing; shown in red until the store decides. */
    @Enumerated(EnumType.STRING)
    @Column(name = "foodsharing_difference", length = 30)
    private StorePortalFoodsharingDifference foodsharingDifference;

    /** Who made it on Foodsharing, when its store log says so. */
    @Column(name = "foodsharing_difference_by", length = 255)
    private String foodsharingDifferenceBy;

    @Column(name = "foodsharing_difference_at")
    private Instant foodsharingDifferenceAt;
}
