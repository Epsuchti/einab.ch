package ch.it4user.foodsharing.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A user's place at a verification date. Cancelling deletes the booking. */
@Entity
@Table(name = "verification_bookings")
@Getter
@Setter
@NoArgsConstructor
public class VerificationBooking extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "verification_id", nullable = false)
    private Verification verification;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "booked_at", nullable = false)
    private Instant bookedAt;

    /** Recorded by an admin after the date: true attended (the user got verified), false missed, null not recorded yet. */
    @Column(name = "attended")
    private Boolean attended;

    /** Counts as the user's one verification: not marked as missed. A missed verification may be booked again. */
    public boolean blocksAnotherBooking() {
        return !Boolean.FALSE.equals(attended);
    }
}
