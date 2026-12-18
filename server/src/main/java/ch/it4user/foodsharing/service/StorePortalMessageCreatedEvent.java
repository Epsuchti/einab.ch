package ch.it4user.foodsharing.service;

import java.util.UUID;

/** A chat message of a company portal was saved; {@link StorePortalChatNotificationService} tells the other side after the commit. */
public record StorePortalMessageCreatedEvent(UUID messageId) {}
