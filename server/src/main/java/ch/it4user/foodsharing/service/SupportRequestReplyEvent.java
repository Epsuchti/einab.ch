package ch.it4user.foodsharing.service;

import java.util.UUID;

/** Published after the reporter replied on the reply page; the admins are told once the reply is stored. */
public record SupportRequestReplyEvent(UUID supportRequestId, UUID commentId) {
}
