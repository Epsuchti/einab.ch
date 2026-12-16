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

/**
 * Whether a responsible person of a portal is told about new chat messages of the store staff. Without a row the
 * creator of the portal is told and everyone else is not.
 */
@Entity
@Table(name = "store_portal_owner_notifications")
@Getter
@Setter
@NoArgsConstructor
public class StorePortalOwnerNotification extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "portal_id", nullable = false)
    private StorePortal portal;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /** Extra Telegram chat, sent with the bot token of the person's Foodsharing connection; null: none. */
    @Column(name = "telegram_chat_id", length = 64)
    private String telegramChatId;
}
