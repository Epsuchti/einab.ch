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
 * An email address of the store staff that gets the chat messages of the responsible people. Only confirmed
 * addresses ({@link #confirmedAt}) get them; unconfirmed ones are deleted after 7 days.
 */
@Entity
@Table(name = "store_portal_email_subscriptions")
@Getter
@Setter
@NoArgsConstructor
public class StorePortalEmailSubscription extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "portal_id", nullable = false)
    private StorePortal portal;

    @Column(name = "email", nullable = false, length = 255)
    private String email;

    /** Language code of the emails (de, en, gws). */
    @Column(name = "language", nullable = false, length = 10)
    private String language;

    @Column(name = "confirm_token", nullable = false, length = 64)
    private String confirmToken;

    @Column(name = "unsubscribe_token", nullable = false, length = 64)
    private String unsubscribeToken;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;
}
