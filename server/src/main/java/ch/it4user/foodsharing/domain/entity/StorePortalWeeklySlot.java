package ch.it4user.foodsharing.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A regular pickup of a company portal: every week on {@link #weekday} at {@link #startTime} (Swiss time). */
@Entity
@Table(name = "store_portal_weekly_slots")
@Getter
@Setter
@NoArgsConstructor
public class StorePortalWeeklySlot extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "portal_id", nullable = false)
    private StorePortal portal;

    /** ISO weekday: 1 = Monday ... 7 = Sunday. */
    @Column(name = "weekday", nullable = false)
    private int weekday;

    /** "HH:mm", Swiss time. */
    @Column(name = "start_time", nullable = false, length = 5)
    private String startTime;

    @Column(name = "total_slots", nullable = false)
    private int totalSlots;

    @Column(name = "description", length = 100)
    private String description;

    /** Set on the slots of a planned weekly plan: it replaces the current one from this day on. Null: current plan. */
    @Column(name = "valid_from")
    private LocalDate validFrom;
}
