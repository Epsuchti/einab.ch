package ch.it4user.foodsharing.domain.entity;

import ch.it4user.foodsharing.domain.enumtype.SlotStatus;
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

@Entity
@Table(name = "slots")
@Getter
@Setter
@NoArgsConstructor
public class Slot extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "einab_id", nullable = false)
    private EinAb einAb;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "teacher_id", nullable = false)
    private User teacher;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private SlotStatus status = SlotStatus.AVAILABLE;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_user_id")
    private User bookingUser;

    @Column
    private Instant bookedAt;

    @Column
    private Instant doneAt;

    /** When the teacher was reminded to write a comment for this booking; set once, so the reminder is sent only once. */
    @Column(name = "comment_reminder_sent_at")
    private Instant commentReminderSentAt;

    /**
     * Whether the booked person visited the Fairteiler, as recorded by the EinAb-Geber:in or an admin after the EinAb.
     * {@code null} means as planned for the EinAb ({@link EinAb#isVisitFairteiler()}).
     */
    @Column(name = "fairteiler_visited")
    private Boolean fairteilerVisited;

    /**
     * Booked before every Bezirk had its own categories: counts although the person already has an EinAb in the same
     * category that counts only once, so nobody lost progress with that change.
     */
    @Column(name = "counts_again", nullable = false)
    private boolean countsAgain;

    /** Whether the booked person visits (or visited) the Fairteiler: the recorded value, else the EinAb's plan. */
    public boolean visitsFairteiler() {
        return fairteilerVisited != null ? fairteilerVisited : einAb.isVisitFairteiler();
    }

}
