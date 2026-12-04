package ch.it4user.foodsharing.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.LocalDate;

@Entity
@Table(name = "booking_comments")
@Getter
@Setter
@NoArgsConstructor
public class BookingComment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_user_id", nullable = false)
    private User bookingUser;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "slot_id")
    private Slot slot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "teacher_id", nullable = false)
    private User teacher;

    @Column(nullable = false, length = 4000)
    private String comment;

    /** Written by an admin on the person, not tied to an EinAb; {@code teacher} is the admin who wrote it. */
    @Column(name = "admin_comment", nullable = false)
    private boolean adminComment;

    /** Admin comments only: the person is "waiting for user" until this day (inclusive). */
    @Column(name = "check_again_on")
    private LocalDate checkAgainOn;

    /** The reason an admin gave when marking the EinAb as "zählt nicht"; shown apart from the EinAb comments. */
    @Column(name = "not_counted_reason", nullable = false)
    private boolean notCountedReason;
}
