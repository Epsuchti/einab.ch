package ch.it4user.foodsharing.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A company portal: the staff of a Foodsharing store manage its pickups through a secret link that carries {@link #token}.
 * The changes are sent to Foodsharing with the Foodsharing account of {@link #owner}, a store manager.
 */
@Entity
@Table(name = "store_portals")
@Getter
@Setter
@NoArgsConstructor
public class StorePortal extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_user_id", nullable = false)
    private User owner;

    @Column(name = "store_id", nullable = false)
    private long storeId;

    @Column(name = "store_name", length = 255)
    private String storeName;

    /** Secret of the portal link; null when the link was revoked. */
    @Column(name = "token", length = 64)
    private String token;

    @Column(name = "token_created_at")
    private Instant tokenCreatedAt;

    /** How long before a pickup Foodsharing opens it for sign-ups (store setting), as last read. */
    @Column(name = "calendar_interval_seconds")
    private Long calendarIntervalSeconds;

    /** Last day the calendar was generated for from the weekly slots. */
    @Column(name = "generated_until")
    private LocalDate generatedUntil;

    /** When {@link #calendarIntervalSeconds} was last read from Foodsharing. */
    @Column(name = "calendar_interval_checked_at")
    private Instant calendarIntervalCheckedAt;

    @Column(name = "last_sync_at")
    private Instant lastSyncAt;

    /** When the portal next has work on Foodsharing (a date opens, a retry, the daily check); null means now. */
    /** First day (Swiss time) of the planned weekly plan, whose slots have this {@code validFrom}; null: none planned. */
    @Column(name = "planned_weekly_slots_from")
    private java.time.LocalDate plannedWeeklySlotsFrom;

    @Column(name = "next_sync_at")
    private Instant nextSyncAt;

    @Column(name = "last_sync_error", length = 2000)
    private String lastSyncError;

    @Column(name = "last_portal_access_at")
    private Instant lastPortalAccessAt;

    /** Until when the responsible person has read the chat. */
    @Column(name = "owner_read_messages_at")
    private Instant ownerReadMessagesAt;

    /** Until when the store staff have read the chat. */
    @Column(name = "store_read_messages_at")
    private Instant storeReadMessagesAt;

    /** The store staff on the link do not see or change the weekly plan; people signed in with access still do. */
    @Column(name = "weekly_plan_hidden_for_store", nullable = false)
    private boolean weeklyPlanHiddenForStore;

    /** Additional information (Markdown) of the responsible people, shown at the top of the portal; null when none. */
    @Column(name = "info_text", length = 32600)
    private String infoText;

    /** Foodsharing's weekly pickups when they were changed there and differ from the portal's; null when not. */
    @Column(name = "foodsharing_weekly_plan", length = 32600)
    private String foodsharingWeeklyPlan;

    /** Foodsharing's weekly pickups as last seen; a difference is flagged only when Foodsharing changes them. */
    @Column(name = "foodsharing_weekly_plan_seen", length = 32600)
    private String foodsharingWeeklyPlanSeen;

    /** Who changed the weekly pickups on Foodsharing, when its store log says so. */
    @Column(name = "foodsharing_weekly_plan_by", length = 255)
    private String foodsharingWeeklyPlanBy;

    @Column(name = "foodsharing_weekly_plan_at")
    private Instant foodsharingWeeklyPlanAt;

    /** Foodsharing's booking window is 0: weekly pickups are switched off there, so none are created. */
    @Column(name = "regular_pickups_off", nullable = false)
    private boolean regularPickupsOff;
}
