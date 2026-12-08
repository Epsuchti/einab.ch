package ch.it4user.foodsharing.domain.entity;

import ch.it4user.foodsharing.domain.enumtype.StorePortalAction;
import ch.it4user.foodsharing.domain.enumtype.StorePortalActor;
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

/** One entry of the activity log of a company portal. Holds no names of foodsavers, only how many were affected. */
@Entity
@Table(name = "store_portal_activities")
@Getter
@Setter
@NoArgsConstructor
public class StorePortalActivity extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "portal_id", nullable = false)
    private StorePortal portal;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor", nullable = false, length = 20)
    private StorePortalActor actor;

    @Column(name = "actor_name", length = 255)
    private String actorName;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 40)
    private StorePortalAction action;

    @Column(name = "pickup_date")
    private Instant pickupDate;

    @Column(name = "new_pickup_date")
    private Instant newPickupDate;

    @Column(name = "total_slots")
    private Integer totalSlots;

    @Column(name = "affected_count")
    private Integer affectedCount;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "details", length = 2000)
    private String details;
}
