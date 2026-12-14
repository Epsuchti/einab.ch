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

/**
 * A verification date of a Bezirk, posted by an admin. Users released for the verification
 * ({@link User#getVerificationAllowedAt()}) book one place; the public description is the Bezirk's
 * ({@link Bezirk#verificationDescription}).
 */
@Entity
@Table(name = "verifications")
@Getter
@Setter
@NoArgsConstructor
public class Verification extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bezirk_id", nullable = false)
    private Bezirk bezirk;

    @Column(name = "start_date_time", nullable = false)
    private Instant startDateTime;

    @Column(length = 500)
    private String location;

    /** Link to the place on a map. */
    @Column(name = "location_url", length = 1000)
    private String locationUrl;

    /** How to find the place: entrance, floor, bell. Plain text. */
    @Column(name = "location_description", length = 2000)
    private String locationDescription;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_image_id")
    private VerificationImage locationImage;

    @Column(name = "max_participants", nullable = false)
    private int maxParticipants;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_id")
    private User createdBy;
}
