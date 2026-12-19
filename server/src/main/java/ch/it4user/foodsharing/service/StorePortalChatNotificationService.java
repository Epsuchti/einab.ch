package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.FoodsharingAdminConnection;
import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalEmailSubscription;
import ch.it4user.foodsharing.domain.entity.StorePortalMessage;
import ch.it4user.foodsharing.domain.entity.StorePortalOwnerNotification;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.domain.enumtype.StorePortalActor;
import ch.it4user.foodsharing.repository.FoodsharingAdminConnectionRepository;
import ch.it4user.foodsharing.repository.StorePortalEmailSubscriptionRepository;
import ch.it4user.foodsharing.repository.StorePortalMessageRepository;
import ch.it4user.foodsharing.repository.StorePortalOwnerNotificationRepository;
import ch.it4user.foodsharing.repository.StorePortalRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells the other side of a company portal chat about a new message, right away and without batching. A message of
 * the store staff goes to the responsible people (Foodsharing message, optionally Telegram): the creator unless they
 * switched it off, and the other store managers or Botschafter:innen who switched it on. A message of a responsible
 * person goes to the confirmed email addresses of the store staff. Sending runs after the commit on its own thread,
 * so a failure never slows down or fails posting the message; failures are only logged.
 */
@Service
public class StorePortalChatNotificationService {
    private static final Logger log = LoggerFactory.getLogger(StorePortalChatNotificationService.class);
    static final int MAX_TEXT_LENGTH = 500;

    private final StorePortalMessageRepository messageRepository;
    private final StorePortalRepository portalRepository;
    private final StorePortalOwnerNotificationRepository ownerNotificationRepository;
    private final StorePortalEmailSubscriptionRepository emailSubscriptionRepository;
    private final FoodsharingAdminConnectionRepository connectionRepository;
    private final FoodsharingStoreAccessService storeAccessService;
    private final FoodsharingMessageService foodsharingMessageService;
    private final FoodsharingPickupAutomationService telegramService;
    private final EmailService emailService;
    private final MessageTemplateService messageTemplates;
    private final NotificationTemplateService notificationTemplates;
    private final AppProperties appProperties;
    private final TransactionTemplate readOnlyTransaction;
    private final TransactionTemplate transaction;
    private final Duration unconfirmedRetention;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "store-portal-chat-notifications");
        thread.setDaemon(true);
        return thread;
    });

    public StorePortalChatNotificationService(StorePortalMessageRepository messageRepository,
                                              StorePortalRepository portalRepository,
                                              StorePortalOwnerNotificationRepository ownerNotificationRepository,
                                              StorePortalEmailSubscriptionRepository emailSubscriptionRepository,
                                              FoodsharingAdminConnectionRepository connectionRepository,
                                              FoodsharingStoreAccessService storeAccessService,
                                              FoodsharingMessageService foodsharingMessageService,
                                              FoodsharingPickupAutomationService telegramService,
                                              EmailService emailService,
                                              MessageTemplateService messageTemplates,
                                              NotificationTemplateService notificationTemplates,
                                              AppProperties appProperties,
                                              PlatformTransactionManager transactionManager,
                                              @Value("${app.store-portal.unconfirmed-email-retention-hours:168}") long unconfirmedRetentionHours) {
        this.messageRepository = messageRepository;
        this.portalRepository = portalRepository;
        this.ownerNotificationRepository = ownerNotificationRepository;
        this.emailSubscriptionRepository = emailSubscriptionRepository;
        this.connectionRepository = connectionRepository;
        this.storeAccessService = storeAccessService;
        this.foodsharingMessageService = foodsharingMessageService;
        this.telegramService = telegramService;
        this.emailService = emailService;
        this.messageTemplates = messageTemplates;
        this.notificationTemplates = notificationTemplates;
        this.appProperties = appProperties;
        this.transaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
        this.unconfirmedRetention = Duration.ofHours(unconfirmedRetentionHours);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageCreated(StorePortalMessageCreatedEvent event) {
        executor.submit(() -> {
            try {
                notifyAbout(event.messageId());
            } catch (RuntimeException exception) {
                log.warn("Chat notifications for store portal message {} failed: {}", event.messageId(), exception.getMessage());
            }
        });
    }

    /** Changes made directly on Foodsharing: the responsible people are told, like about a chat message of the store. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onFoodsharingDifference(StorePortalFoodsharingDifferenceEvent event) {
        if (event.differences().isEmpty()) return;
        executor.submit(() -> {
            try {
                notifyAboutDifferences(event);
            } catch (RuntimeException exception) {
                log.warn("Difference notifications for store portal {} failed: {}", event.portalId(), exception.getMessage());
            }
        });
    }

    /** Daily: unconfirmed email addresses of the store staff are deleted after 7 days. */
    @Scheduled(cron = "0 50 3 * * *", zone = "Europe/Zurich")
    public void deleteUnconfirmedEmailSubscriptions() {
        Integer deleted = transaction.execute(status -> emailSubscriptionRepository.deleteUnconfirmedBefore(Instant.now().minus(unconfirmedRetention)));
        if (deleted != null && deleted > 0) {
            log.info("Deleted {} unconfirmed store portal email subscription(s)", deleted);
        }
    }

    // ---------------------------------------------------------------- sending

    private record OwnerRecipient(UUID userId, String foodsharingId, LanguageCode language, String bezirkSlug, String telegramChatId,
                                  FoodsharingAdminConnection connection, boolean creator) {}

    private record EmailRecipient(String email, LanguageCode language, String unsubscribeToken) {}

    private record Plan(StorePortalActor author, UUID portalId, long storeId, String storeName, String token, String authorName,
                        String text, List<OwnerRecipient> owners, List<EmailRecipient> emails) {}

    private void notifyAbout(UUID messageId) {
        Plan plan = readOnlyTransaction.execute(status -> messageRepository.findById(messageId).map(this::plan).orElse(null));
        if (plan == null) return;
        if (plan.author() == StorePortalActor.STORE) {
            for (OwnerRecipient recipient : plan.owners()) {
                notifyOwner(plan, recipient);
            }
        } else if (plan.author() == StorePortalActor.OWNER && plan.token() != null) {
            for (EmailRecipient recipient : plan.emails()) {
                notifyStaff(plan, recipient);
            }
        }
    }

    /** Loads everything the sending needs, so no database transaction stays open while messages go out. */
    private Plan plan(StorePortalMessage message) {
        StorePortal portal = message.getPortal();
        String text = truncate(message.getBody());
        List<OwnerRecipient> owners = new ArrayList<>();
        List<EmailRecipient> emails = new ArrayList<>();
        if (message.getAuthor() == StorePortalActor.STORE) {
            owners.addAll(ownerRecipients(portal));
        } else if (message.getAuthor() == StorePortalActor.OWNER) {
            for (StorePortalEmailSubscription subscription : emailSubscriptionRepository.findAllByPortalAndConfirmedAtIsNotNullOrderByEmailAsc(portal)) {
                emails.add(new EmailRecipient(subscription.getEmail(), LanguageCode.fromCode(subscription.getLanguage()), subscription.getUnsubscribeToken()));
            }
        }
        return new Plan(message.getAuthor(), portal.getId(), portal.getStoreId(), portal.getStoreName(), portal.getToken(),
                message.getAuthorName(), text, owners, emails);
    }

    /** The responsible people to tell: the creator unless they switched it off, and the others who switched it on. */
    private List<OwnerRecipient> ownerRecipients(StorePortal portal) {
        List<OwnerRecipient> owners = new ArrayList<>();
        Map<UUID, StorePortalOwnerNotification> settings = new LinkedHashMap<>();
        for (StorePortalOwnerNotification setting : ownerNotificationRepository.findAllByPortal(portal)) {
            settings.put(setting.getUser().getId(), setting);
        }
        User creator = portal.getOwner();
        StorePortalOwnerNotification creatorSetting = settings.remove(creator.getId());
        if (creatorSetting == null || creatorSetting.isEnabled()) {
            owners.add(ownerRecipient(creator, creatorSetting, true));
        }
        for (StorePortalOwnerNotification setting : settings.values()) {
            if (setting.isEnabled()) owners.add(ownerRecipient(setting.getUser(), setting, false));
        }
        return owners;
    }

    private OwnerRecipient ownerRecipient(User user, StorePortalOwnerNotification setting, boolean creator) {
        FoodsharingAdminConnection connection = connectionRepository.findByAdminUser(user).orElse(null);
        return new OwnerRecipient(user.getId(), user.getFoodsharingId(),
                user.getPreferredLanguage() == null ? LanguageCode.DE : user.getPreferredLanguage(),
                user.getBezirk() == null ? null : user.getBezirk().getSlug(),
                setting == null ? null : blankToNull(setting.getTelegramChatId()), connection, creator);
    }

    private void notifyOwner(Plan plan, OwnerRecipient recipient) {
        try {
            // Other store managers and Botschafter:innen only while they still have access to the store.
            if (!recipient.creator() && (recipient.connection() == null
                    || !storeAccessService.cachedCanManageStore(recipient.connection(), plan.storeId()))) {
                log.info("Store portal {} chat notification skipped for user {}: no access to the store any more", plan.portalId(), recipient.userId());
                return;
            }
            String subject = messageTemplates.storePortalNewMessageSubject(recipient.language(), plan.storeName());
            String body = messageTemplates.storePortalOwnerNotificationBody(recipient.language(), plan.storeName(), plan.authorName(), plan.text(),
                    ownerChatUrl(recipient.bezirkSlug(), plan.portalId()));
            if (recipient.foodsharingId() != null && !recipient.foodsharingId().isBlank()) {
                try {
                    foodsharingMessageService.send(recipient.foodsharingId(), subject, body);
                } catch (RuntimeException exception) {
                    log.warn("Store portal {} chat notification to user {} by Foodsharing message failed: {}", plan.portalId(), recipient.userId(), exception.getMessage());
                }
            }
            if (recipient.telegramChatId() != null && telegramService.hasTelegramBot(recipient.connection())) {
                try {
                    telegramService.sendTelegram(recipient.connection(), recipient.telegramChatId(), subject + "\n\n" + body);
                } catch (RuntimeException exception) {
                    log.warn("Store portal {} chat notification to user {} by Telegram failed: {}", plan.portalId(), recipient.userId(), exception.getMessage());
                }
            }
        } catch (RuntimeException exception) {
            log.warn("Store portal {} chat notification to user {} failed: {}", plan.portalId(), recipient.userId(), exception.getMessage());
        }
    }

    private record DifferencePlan(UUID portalId, long storeId, String storeName, List<OwnerRecipient> owners) {}

    private void notifyAboutDifferences(StorePortalFoodsharingDifferenceEvent event) {
        DifferencePlan plan = readOnlyTransaction.execute(status -> portalRepository.findById(event.portalId())
                .map(portal -> new DifferencePlan(portal.getId(), portal.getStoreId(), portal.getStoreName(), ownerRecipients(portal)))
                .orElse(null));
        if (plan == null) return;
        for (OwnerRecipient recipient : plan.owners()) {
            try {
                if (!recipient.creator() && (recipient.connection() == null
                        || !storeAccessService.cachedCanManageStore(recipient.connection(), plan.storeId()))) {
                    continue;
                }
                String subject = messageTemplates.storePortalDifferenceSubject(recipient.language(), plan.storeName());
                String body = messageTemplates.storePortalDifferenceBody(recipient.language(), plan.storeName(), event.differences(),
                        ownerPortalUrl(recipient.bezirkSlug(), plan.portalId()));
                if (recipient.foodsharingId() != null && !recipient.foodsharingId().isBlank()) {
                    try {
                        foodsharingMessageService.send(recipient.foodsharingId(), subject, body);
                    } catch (RuntimeException exception) {
                        log.warn("Store portal {} difference notification to user {} by Foodsharing message failed: {}", plan.portalId(), recipient.userId(), exception.getMessage());
                    }
                }
                if (recipient.telegramChatId() != null && telegramService.hasTelegramBot(recipient.connection())) {
                    try {
                        telegramService.sendTelegram(recipient.connection(), recipient.telegramChatId(), subject + "\n\n" + body);
                    } catch (RuntimeException exception) {
                        log.warn("Store portal {} difference notification to user {} by Telegram failed: {}", plan.portalId(), recipient.userId(), exception.getMessage());
                    }
                }
            } catch (RuntimeException exception) {
                log.warn("Store portal {} difference notification to user {} failed: {}", plan.portalId(), recipient.userId(), exception.getMessage());
            }
        }
    }

    private void notifyStaff(Plan plan, EmailRecipient recipient) {
        try {
            String unsubscribeUrl = emailPageUrl("unsubscribe", recipient.unsubscribeToken());
            String subject = messageTemplates.storePortalNewMessageSubject(recipient.language(), plan.storeName());
            String body = messageTemplates.storePortalStaffNotificationBody(recipient.language(), plan.storeName(), plan.authorName(), plan.text(),
                    baseUrl() + "/firmenportal/" + plan.token() + "?tab=chat", unsubscribeUrl);
            // The page link stays in the body; the header points at the server endpoint for one-click unsubscribe.
            emailService.sendToAddress(recipient.email(), subject, body, notificationTemplates.toHtml(body),
                    baseUrl() + "/api/public/store-portal-email/one-click/" + recipient.unsubscribeToken());
        } catch (RuntimeException exception) {
            log.warn("Store portal {} chat notification email failed: {}", plan.portalId(), exception.getMessage());
        }
    }

    /**
     * Confirmation email for a new address of the store staff (double opt-in). Sent on the notification thread, so
     * the response time of the subscribe request does not tell whether an email went out.
     */
    public void sendConfirmation(String email, LanguageCode language, String storeName, String confirmToken) {
        executor.submit(() -> {
            try {
                String subject = messageTemplates.storePortalConfirmSubject(language, storeName);
                String body = messageTemplates.storePortalConfirmBody(language, storeName, emailPageUrl("confirm", confirmToken));
                emailService.sendToAddress(email, subject, body, notificationTemplates.toHtml(body), null);
            } catch (RuntimeException exception) {
                log.warn("Store portal confirmation email failed: {}", exception.getMessage());
            }
        });
    }

    private String ownerChatUrl(String bezirkSlug, UUID portalId) {
        return bezirkSlug == null ? baseUrl() + "/" : baseUrl() + "/bezirke/" + bezirkSlug + "/store-portals/" + portalId + "?tab=chat";
    }

    private String ownerPortalUrl(String bezirkSlug, UUID portalId) {
        return bezirkSlug == null ? baseUrl() + "/" : baseUrl() + "/bezirke/" + bezirkSlug + "/store-portals/" + portalId;
    }

    private String emailPageUrl(String action, String token) {
        return baseUrl() + "/firmenportal-email?" + action + "=" + token;
    }

    private String baseUrl() {
        return appProperties.getFrontend().getBaseUrl().replaceFirst("/+$", "");
    }

    static String truncate(String text) {
        if (text == null) return "";
        String trimmed = text.trim();
        return trimmed.length() <= MAX_TEXT_LENGTH ? trimmed : trimmed.substring(0, MAX_TEXT_LENGTH).trim() + "…";
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
