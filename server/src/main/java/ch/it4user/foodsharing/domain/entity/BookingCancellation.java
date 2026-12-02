package ch.it4user.foodsharing.domain.entity;

import ch.it4user.foodsharing.domain.enumtype.EinAbCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.Instant;

/**
 * A booking the person cancelled themself, with their reason. The slot is freed on cancelling, so the EinAb details
 * are copied here and stay readable for the admins even when the EinAb is changed or deleted later.
 */
@Entity
@Table(name = "booking_cancellations")
@Getter
@Setter
@NoArgsConstructor
public class BookingCancellation extends BaseEntity {

    public static final int MAX_REASON_LENGTH = 1000;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_user_id", nullable = false)
    private User bookingUser;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bezirk_id")
    private Bezirk bezirk;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64)
    private EinAbCategory category;

    @Column(name = "einab_start_date_time", nullable = false)
    private Instant einAbStartDateTime;

    @Column(length = 500)
    private String location;

    @Column(name = "visit_fairteiler", nullable = false)
    private boolean visitFairteiler;

    @Column(name = "teacher_name")
    private String teacherName;

    @Column(name = "teacher_foodsharing_id", length = 64)
    private String teacherFoodsharingId;

    @Column(name = "booked_at")
    private Instant bookedAt;

    @Column(name = "cancelled_at", nullable = false)
    private Instant cancelledAt;

    @Column(nullable = false, length = MAX_REASON_LENGTH)
    private String reason;
}
