package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.FoodsharingAdminConnection;
import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalActivity;
import ch.it4user.foodsharing.domain.entity.StorePortalEmailSubscription;
import ch.it4user.foodsharing.domain.entity.StorePortalOwnerNotification;
import ch.it4user.foodsharing.domain.entity.StorePortalMessage;
import ch.it4user.foodsharing.domain.entity.StorePortalPickup;
import ch.it4user.foodsharing.domain.entity.StorePortalWeeklySlot;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.domain.enumtype.StorePortalAction;
import ch.it4user.foodsharing.domain.enumtype.StorePortalDifferenceResolution;
import ch.it4user.foodsharing.domain.enumtype.StorePortalFoodsharingDifference;
import ch.it4user.foodsharing.domain.enumtype.StorePortalActor;
import ch.it4user.foodsharing.domain.enumtype.StorePortalSyncStatus;
import ch.it4user.foodsharing.domain.enumtype.UserPermission;
import ch.it4user.foodsharing.repository.FoodsharingAdminConnectionRepository;
import ch.it4user.foodsharing.repository.StorePortalActivityRepository;
import ch.it4user.foodsharing.repository.StorePortalEmailSubscriptionRepository;
import ch.it4user.foodsharing.repository.StorePortalMessageRepository;
import ch.it4user.foodsharing.repository.StorePortalOwnerNotificationRepository;
import ch.it4user.foodsharing.repository.StorePortalPickupRepository;
import ch.it4user.foodsharing.repository.StorePortalRepository;
import ch.it4user.foodsharing.repository.StorePortalWeeklySlotRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Company portals: a responsible person (store manager on Foodsharing, with {@link UserPermission#CAN_MANAGE_STORE_PORTALS})
 * opens a portal for a store and hands its secret link to the store staff, who then manage the pickups. Every change
 * is written to the activity log, which both sides see, and both sides can write to each other in a chat.
 * {@link StorePortalSyncService} sends the changes to Foodsharing.
 */
@Service
public class StorePortalService {
    private static final Logger log = LoggerFactory.getLogger(StorePortalService.class);

    private final StorePortalRepository portalRepository;
    private final StorePortalWeeklySlotRepository weeklySlotRepository;
    private final StorePortalPickupRepository pickupRepository;
    private final StorePortalActivityRepository activityRepository;
    private final StorePortalMessageRepository messageRepository;
    private final FoodsharingAdminConnectionRepository connectionRepository;
    private final FoodsharingPickupApiClient client;
    private final CryptoService cryptoService;
    private final CurrentActorService currentActorService;
    private final StorePortalSyncService syncService;
    private final StorePortalActivityLog activityLog;
    private final FoodsharingStoreAccessService storeAccessService;
    private final TransactionTemplate transaction;
    private final TransactionTemplate readOnlyTransaction;
    private final StorePortalOwnerNotificationRepository ownerNotificationRepository;
    private final StorePortalEmailSubscriptionRepository emailSubscriptionRepository;
    private final StorePortalChatNotificationService chatNotificationService;
    private final FoodsharingPickupAutomationService telegramService;
    private final ApplicationEventPublisher eventPublisher;

    /** At most this many email addresses of the store staff per portal. */
    static final int MAX_EMAIL_SUBSCRIPTIONS = 10;
    /** At most this many confirmation emails per portal and hour (new and repeated ones), against mail loops. */
    private final int maxConfirmationsPerHour;
    /** When the recent confirmation emails per portal went out (in memory; a restart only resets the limit). */
    private final Map<UUID, java.util.Deque<Instant>> recentConfirmations = new java.util.concurrent.ConcurrentHashMap<>();

    public StorePortalService(StorePortalRepository portalRepository, StorePortalWeeklySlotRepository weeklySlotRepository,
                              StorePortalPickupRepository pickupRepository, StorePortalActivityRepository activityRepository,
                              StorePortalMessageRepository messageRepository, FoodsharingAdminConnectionRepository connectionRepository,
                              FoodsharingPickupApiClient client, CryptoService cryptoService, CurrentActorService currentActorService,
                              StorePortalSyncService syncService, StorePortalActivityLog activityLog,
                              FoodsharingStoreAccessService storeAccessService, PlatformTransactionManager transactionManager,
                              StorePortalOwnerNotificationRepository ownerNotificationRepository,
                              StorePortalEmailSubscriptionRepository emailSubscriptionRepository,
                              StorePortalChatNotificationService chatNotificationService,
                              FoodsharingPickupAutomationService telegramService, ApplicationEventPublisher eventPublisher,
                              @org.springframework.beans.factory.annotation.Value("${app.store-portal.max-confirmation-emails-per-hour:20}") int maxConfirmationsPerHour) {
        this.maxConfirmationsPerHour = maxConfirmationsPerHour;
        this.ownerNotificationRepository = ownerNotificationRepository;
        this.emailSubscriptionRepository = emailSubscriptionRepository;
        this.chatNotificationService = chatNotificationService;
        this.telegramService = telegramService;
        this.eventPublisher = eventPublisher;
        this.portalRepository = portalRepository;
        this.weeklySlotRepository = weeklySlotRepository;
        this.pickupRepository = pickupRepository;
        this.activityRepository = activityRepository;
        this.messageRepository = messageRepository;
        this.connectionRepository = connectionRepository;
        this.client = client;
        this.cryptoService = cryptoService;
        this.currentActorService = currentActorService;
        this.syncService = syncService;
        this.activityLog = activityLog;
        this.storeAccessService = storeAccessService;
        this.transaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
    }

    // ---------------------------------------------------------------- responsible person

    public record StoreView(long storeId, String storeName, boolean managing, SummaryView portal) {}
    public record OverviewView(boolean connected, String foodsharingEmail, String storesError, List<StoreView> stores) {}
    public record SummaryView(UUID id, long storeId, String storeName, String token, Instant tokenCreatedAt, Instant lastSyncAt,
                              String lastSyncError, Instant lastPortalAccessAt, long unreadMessages, long pendingChanges, Instant createdAt,
                              String ownerName, boolean ownedByMe) {}

    public OverviewView overview() {
        User owner = requireOwner();
        return transaction.execute(status -> {
            FoodsharingAdminConnection connection = connectionRepository.findByAdminUser(owner).orElse(null);
            Map<Long, StoreView> stores = new LinkedHashMap<>();
            String storesError = null;
            if (connection != null) {
                try {
                    List<FoodsharingPickupModels.Store> managed = storeAccessService.loadManagedStores(connection);
                    // A portal another store manager created is shared: every store manager with the permission sees it.
                    managed.forEach(store -> stores.put(store.id(), new StoreView(store.id(), store.name(), true,
                            portalRepository.findByStoreId(store.id()).map(portal -> summary(portal, owner)).orElse(null))));
                    // Botschafter:innen see the portals of their region's stores (only those that exist; they do not create them here).
                    Set<Long> regionStoreIds = new HashSet<>(storeAccessService.cachedAmbassadorStoreIds(connection));
                    regionStoreIds.removeAll(stores.keySet());
                    if (!regionStoreIds.isEmpty()) {
                        for (StorePortal portal : portalRepository.findAllByStoreIdIn(regionStoreIds)) {
                            if (storeAccessService.cachedMayEditStore(connection, portal.getStoreId())) {
                                stores.put(portal.getStoreId(), new StoreView(portal.getStoreId(), portal.getStoreName(), false, summary(portal, owner)));
                            }
                        }
                    }
                } catch (RuntimeException exception) {
                    storesError = StorePortalSyncService.describe(exception);
                    log.warn("Stores of {} could not be read for the company portals: {}", connection.getFoodsharingEmail(), storesError);
                }
            }
            for (StorePortal portal : portalRepository.findAllByOwnerOrderByStoreNameAsc(owner)) {
                StoreView store = stores.get(portal.getStoreId());
                stores.put(portal.getStoreId(), new StoreView(portal.getStoreId(),
                        store != null ? store.storeName() : portal.getStoreName(), store != null, summary(portal, owner)));
            }
            return new OverviewView(connection != null, connection == null ? null : connection.getFoodsharingEmail(), storesError, List.copyOf(stores.values()));
        });
    }

    /** Saves the Foodsharing account of the user; it is the same one the automations use. */
    public OverviewView connect(String email, String password) {
        User owner = requireOwner();
        FoodsharingPickupApiClient.Session session = client.login(email.trim(), password);
        transaction.executeWithoutResult(status -> {
            FoodsharingAdminConnection connection = connectionRepository.findByAdminUser(owner).orElseGet(FoodsharingAdminConnection::new);
            connection.setAdminUser(owner);
            connection.setFoodsharingEmail(email.trim());
            connection.setFoodsharingPasswordCiphertext(cryptoService.encrypt(password));
            connection.setFoodsharingUserId(session.foodsharingUserId());
            connection.setSessionCookieCiphertext(cryptoService.encrypt(session.cookie()));
            connection.setCsrfTokenCiphertext(cryptoService.encrypt(session.csrf()));
            connection.setAuthenticatedAt(Instant.now());
            connectionRepository.save(connection);
            // The cached stores belong to the previous account of this connection.
            storeAccessService.forget(connection);
        });
        log.info("Foodsharing account saved for company portals user={} foodsharingUserId={}", owner.getId(), session.foodsharingUserId());
        return overview();
    }

    public void disconnect() {
        User owner = requireOwner();
        if (owner.isCanUseAutomations()) {
            // The automations own this account and clean up their data when it is removed there.
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED,
                    List.of("The Foodsharing account is also used by your automations. Remove it on the automation page."));
        }
        transaction.executeWithoutResult(status -> connectionRepository.findByAdminUser(owner).ifPresent(connection -> {
            storeAccessService.forget(connection);
            connectionRepository.delete(connection);
        }));
    }

    public SummaryView create(long storeId) {
        User owner = requireOwner();
        SummaryView created = transaction.execute(status -> {
            FoodsharingAdminConnection connection = connectionRepository.findByAdminUser(owner)
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_FOODSHARING_NOT_CONNECTED));
            FoodsharingPickupModels.Store store = storeAccessService.loadManagedStores(connection).stream()
                    .filter(candidate -> candidate.id() == storeId)
                    .findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_STORE_NOT_MANAGED));
            if (portalRepository.findByStoreId(storeId).isPresent()) {
                throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.STORE_PORTAL_ALREADY_EXISTS);
            }
            // Weekly pickups with 0 places are none (the portal needs at least 1).
            List<FoodsharingPickupApiClient.RegularPickupSlot> regular = client.regularPickups(connection, storeId).stream()
                    .filter(slot -> slot.totalSlots() > 0).toList();
            StorePortal portal = new StorePortal();
            portal.setOwner(owner);
            portal.setStoreId(storeId);
            portal.setStoreName(store.name());
            portal.setToken(newToken());
            portal.setTokenCreatedAt(Instant.now());
            portalRepository.save(portal);
            for (FoodsharingPickupApiClient.RegularPickupSlot slot : regular) {
                StorePortalWeeklySlot weeklySlot = new StorePortalWeeklySlot();
                weeklySlot.setPortal(portal);
                weeklySlot.setWeekday(slot.isoWeekday());
                weeklySlot.setStartTime(slot.startTime());
                weeklySlot.setTotalSlots(slot.totalSlots());
                weeklySlot.setDescription(StorePortalSyncService.truncate(StorePortalSyncService.emptyToNull(slot.description()), 100));
                weeklySlotRepository.save(weeklySlot);
            }
            weeklySlotRepository.flush();
            syncService.extendCalendar(portal, LocalDate.now(StorePortalSyncService.ZONE));
            activityLog.entry(portal, StorePortalActor.OWNER, StorePortalAction.PORTAL_CREATED).actorName(owner.getName())
                    .details(regular.size() + " wöchentliche Abholungen von Foodsharing übernommen").save();
            activityLog.entry(portal, StorePortalActor.OWNER, StorePortalAction.LINK_CREATED).actorName(owner.getName()).save();
            log.info("Company portal created store={} owner={}", storeId, owner.getId());
            return summary(portal, owner);
        });
        syncService.syncSoon(created.id());
        return created;
    }

    public SummaryView renewToken(UUID portalId) {
        return ownerChange(portalId, (portal, owner) -> {
            portal.setToken(newToken());
            portal.setTokenCreatedAt(Instant.now());
            int removed = emailSubscriptionRepository.deleteAllByPortal(portal);
            activityLog.entry(portal, StorePortalActor.OWNER, StorePortalAction.LINK_CREATED).actorName(owner.getName())
                    .details("Der bisherige Link funktioniert nicht mehr." + emailSubscriptionsRemovedNote(removed)).save();
            return summary(portal, owner);
        });
    }

    public SummaryView revokeToken(UUID portalId) {
        return ownerChange(portalId, (portal, owner) -> {
            portal.setToken(null);
            portal.setTokenCreatedAt(null);
            int removed = emailSubscriptionRepository.deleteAllByPortal(portal);
            activityLog.entry(portal, StorePortalActor.OWNER, StorePortalAction.LINK_REVOKED).actorName(owner.getName())
                    .details(removed > 0 ? emailSubscriptionsRemovedNote(removed).trim() : null).save();
            return summary(portal, owner);
        });
    }

    /**
     * Email addresses of the store staff are removed with the link: otherwise people who were cut off would get the
     * new link by email.
     */
    private static String emailSubscriptionsRemovedNote(int removed) {
        if (removed <= 0) return "";
        return removed == 1 ? " 1 E-Mail-Adresse für Chat-Benachrichtigungen wurde entfernt."
                : " " + removed + " E-Mail-Adressen für Chat-Benachrichtigungen wurden entfernt.";
    }

    /** Hides the weekly plan from the store staff on the link (they keep changing single pickups), or shows it again. */
    public DetailView setWeeklyPlanHiddenForStore(UUID portalId, boolean hidden) {
        return ownerChange(portalId, (portal, owner) -> {
            if (portal.isWeeklyPlanHiddenForStore() != hidden) {
                portal.setWeeklyPlanHiddenForStore(hidden);
                activityLog.entry(portal, StorePortalActor.OWNER, hidden ? StorePortalAction.WEEKLY_PLAN_HIDDEN : StorePortalAction.WEEKLY_PLAN_SHOWN)
                        .actorName(owner.getName()).save();
            }
            return detail(portal, StorePortalActor.OWNER, false);
        });
    }

    private static final int MAX_INFO_TEXT_LENGTH = 32600;

    /** Saves the additional information (Markdown) shown at the top of the portal; blank removes it. */
    public DetailView setInfoText(UUID portalId, String text) {
        String infoText = text == null || text.isBlank() ? null : text.strip();
        if (infoText != null && infoText.length() > MAX_INFO_TEXT_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("infoText"));
        }
        return ownerChange(portalId, (portal, owner) -> {
            if (!java.util.Objects.equals(portal.getInfoText(), infoText)) {
                portal.setInfoText(infoText);
                activityLog.entry(portal, StorePortalActor.OWNER, StorePortalAction.INFO_TEXT_CHANGED).actorName(owner.getName()).save();
            }
            return detail(portal, StorePortalActor.OWNER, false);
        });
    }

    // ---------------------------------------------------------------- chat notifications of the responsible people

    public record OwnerNotificationView(boolean enabled, String telegramChatId, boolean telegramAvailable,
                                        List<FoodsharingPickupAutomationService.TelegramChatView> telegramChats) {}

    public record EmailSubscriptionView(UUID id, String email, Instant confirmedAt) {}

    /** The signed-in person's chat notification for the portal; without a saved choice on for the creator only. */
    public OwnerNotificationView myNotification(UUID portalId) {
        User user = requireOwner();
        requireOwnedPortalId(portalId);
        record Loaded(boolean enabled, String telegramChatId, FoodsharingAdminConnection connection) {}
        Loaded loaded = transaction.execute(status -> {
            StorePortal portal = portalRepository.findById(portalId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
            Optional<StorePortalOwnerNotification> setting = ownerNotificationRepository.findByPortalAndUser(portal, user);
            boolean enabled = setting.map(StorePortalOwnerNotification::isEnabled).orElse(portal.getOwner().getId().equals(user.getId()));
            return new Loaded(enabled, setting.map(StorePortalOwnerNotification::getTelegramChatId).orElse(null),
                    connectionRepository.findByAdminUser(user).orElse(null));
        });
        boolean telegramAvailable = telegramService.hasTelegramBot(loaded.connection());
        List<FoodsharingPickupAutomationService.TelegramChatView> chats = new ArrayList<>();
        if (telegramAvailable) {
            try {
                chats.addAll(telegramService.telegramChats(loaded.connection()));
            } catch (RuntimeException exception) {
                log.warn("Telegram chats of user {} could not be read: {}", user.getId(), exception.getMessage());
            }
            // Telegram only lists chats with recent updates; the saved one stays selectable.
            if (loaded.telegramChatId() != null && chats.stream().noneMatch(chat -> chat.id().equals(loaded.telegramChatId()))) {
                chats.add(0, new FoodsharingPickupAutomationService.TelegramChatView(loaded.telegramChatId(), loaded.telegramChatId(), ""));
            }
        }
        return new OwnerNotificationView(loaded.enabled(), loaded.telegramChatId(), telegramAvailable, chats);
    }

    /** Saves the signed-in person's chat notification; a Telegram chat only when a bot token is saved on their connection. */
    public OwnerNotificationView saveMyNotification(UUID portalId, boolean enabled, String telegramChatId) {
        User user = requireOwner();
        requireOwnedPortalId(portalId);
        String chatId = StorePortalSyncService.emptyToNull(telegramChatId);
        if (chatId != null && chatId.length() > 64) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("telegramChatId"));
        }
        transaction.executeWithoutResult(status -> {
            StorePortal portal = portalRepository.findById(portalId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
            if (chatId != null && !telegramService.hasTelegramBot(connectionRepository.findByAdminUser(user).orElse(null))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("Telegram bot token is not configured."));
            }
            StorePortalOwnerNotification setting = ownerNotificationRepository.findByPortalAndUser(portal, user).orElseGet(() -> {
                StorePortalOwnerNotification created = new StorePortalOwnerNotification();
                created.setPortal(portal);
                created.setUser(user);
                return created;
            });
            setting.setEnabled(enabled);
            setting.setTelegramChatId(chatId);
            ownerNotificationRepository.save(setting);
        });
        return myNotification(portalId);
    }

    /** The confirmed email addresses of the store staff that get the chat messages. */
    public List<EmailSubscriptionView> emailSubscriptions(UUID portalId) {
        requireOwnedPortalId(portalId);
        return transaction.execute(status -> {
            StorePortal portal = portalRepository.findById(portalId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
            return emailSubscriptionRepository.findAllByPortalAndConfirmedAtIsNotNullOrderByEmailAsc(portal).stream()
                    .map(subscription -> new EmailSubscriptionView(subscription.getId(), subscription.getEmail(), subscription.getConfirmedAt()))
                    .toList();
        });
    }

    public void deleteEmailSubscription(UUID portalId, UUID subscriptionId) {
        requireOwnedPortalId(portalId);
        transaction.executeWithoutResult(status -> {
            StorePortalEmailSubscription subscription = emailSubscriptionRepository.findById(subscriptionId)
                    .filter(candidate -> candidate.getPortal().getId().equals(portalId))
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
            emailSubscriptionRepository.delete(subscription);
        });
    }

    public void delete(UUID portalId) {
        requireOwnedPortalId(portalId);
        // Brings Foodsharing up to date first, so only changes waiting for their date to open are lost.
        syncService.sync(portalId);
        ownerChange(portalId, (portal, owner) -> {
            log.info("Company portal deleted store={} owner={} by={}", portal.getStoreId(), portal.getOwner().getId(), owner.getId());
            portalRepository.delete(portal);
            return null;
        });
    }

    /** The portal for the responsible person; the chat counts as read when it is open. Never waits for a running sync. */
    public DetailView ownerDetail(UUID portalId, boolean chatOpen) {
        requireOwnedPortalId(portalId);
        return view(portalId, chatOpen, StorePortalActor.OWNER);
    }

    public DetailView ownerMessage(UUID portalId, String body) {
        return ownerChange(portalId, (portal, owner) -> {
            saveMessage(portal, StorePortalActor.OWNER, owner.getName(), body);
            return detail(portal, StorePortalActor.OWNER, true);
        });
    }

    public DetailView ownerSync(UUID portalId) {
        requireOwnedPortalId(portalId);
        syncService.sync(portalId);
        return ownerDetail(portalId, false);
    }

    private <T> T ownerChange(UUID portalId, java.util.function.BiFunction<StorePortal, User, T> change) {
        User owner = requireOwner();
        requireOwnedPortalId(portalId);
        return syncService.withPortalLock(portalId, () -> transaction.execute(status -> {
            StorePortal portal = portalRepository.findById(portalId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
            return change.apply(portal, owner);
        }));
    }

    /**
     * The person who created the portal, another store manager of the store on Foodsharing, or a Botschafter:in of the
     * store's region whom Foodsharing lets edit the store (read with their own Foodsharing account): all see the portal
     * and can do the same.
     */
    private void requireOwnedPortalId(UUID portalId) {
        User user = requireOwner();
        record Access(boolean owner, long storeId) {}
        Access access = transaction.execute(status -> portalRepository.findById(portalId)
                .map(portal -> new Access(portal.getOwner().getId().equals(user.getId()), portal.getStoreId())).orElse(null));
        if (access == null || (!access.owner() && !canManageStore(user, access.storeId()))) {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND);
        }
    }

    /**
     * Store manager or Botschafter:in with edit rights, from the shared store caches (the portal overview refreshes
     * them); false without a saved Foodsharing account. Only asked for people who did not create the portal.
     */
    private boolean canManageStore(User user, long storeId) {
        FoodsharingAdminConnection connection = transaction.execute(status -> connectionRepository.findByAdminUser(user).orElse(null));
        return connection != null && storeAccessService.cachedCanManageStore(connection, storeId);
    }

    private User requireOwner() {
        return currentActorService.requirePermission(UserPermission.CAN_MANAGE_STORE_PORTALS);
    }

    // ---------------------------------------------------------------- store staff (secret link)

    /** The portal for the store staff; the chat counts as read when it is open. Never waits for a running sync. */
    public DetailView storeDetail(String token, boolean chatOpen) {
        return view(requirePortalIdByToken(token), chatOpen, StorePortalActor.STORE);
    }

    /**
     * Shows the portal. While a sync holds the portal (e.g. Foodsharing answers slowly), the page still loads, just
     * without marking anything as read, instead of waiting for the sync and failing.
     */
    private DetailView view(UUID portalId, boolean chatOpen, StorePortalActor viewer) {
        Optional<DetailView> locked = syncService.withPortalLockIfFree(portalId, () -> transaction.execute(status -> {
            StorePortal portal = portalRepository.findById(portalId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, viewer == StorePortalActor.STORE ? ApiErrorCode.STORE_PORTAL_LINK_INVALID : ApiErrorCode.RESOURCE_NOT_FOUND));
            if (viewer == StorePortalActor.STORE) portal.setLastPortalAccessAt(Instant.now());
            syncService.refreshIfStale(portal);
            return detail(portal, viewer, chatOpen);
        }));
        if (locked.isPresent()) return locked.get();
        return readOnlyTransaction.execute(status -> {
            StorePortal portal = portalRepository.findById(portalId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, viewer == StorePortalActor.STORE ? ApiErrorCode.STORE_PORTAL_LINK_INVALID : ApiErrorCode.RESOURCE_NOT_FOUND));
            return detail(portal, viewer, false);
        });
    }

    /**
     * Saves the weekly plan: at once, or with {@code validFrom} after today as a planned plan that applies from that
     * day on (replacing one planned before).
     */
    public DetailView saveWeeklySlots(Editor editor, List<FoodsharingPickupApiClient.RegularPickupSlot> slots, LocalDate validFrom) {
        List<FoodsharingPickupApiClient.RegularPickupSlot> normalized = validateWeeklySlots(slots);
        LocalDate today = LocalDate.now(StorePortalSyncService.ZONE);
        if (validFrom != null && validFrom.isAfter(today.plusYears(1))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_INVALID_SCHEDULE);
        }
        boolean planned = validFrom != null && validFrom.isAfter(today);
        return calendarChange(editor, (portal, by) -> {
            requireWeeklyPlanVisible(portal, by);
            if (planned) {
                syncService.planWeeklySlots(portal, validFrom, normalized);
                activityLog.entry(portal, by.actor(), StorePortalAction.WEEKLY_SLOTS_PLANNED).actorName(by.name())
                        .details("Ab " + PLAN_DAY.format(validFrom) + ": " + describeWeeklySlots(normalized)).save();
            } else {
                syncService.replaceWeeklySlots(portal, normalized);
                activityLog.entry(portal, by.actor(), StorePortalAction.WEEKLY_SLOTS_CHANGED).actorName(by.name())
                        .details(describeWeeklySlots(normalized)).save();
            }
            return null;
        });
    }

    /** Drops the planned weekly plan; its days follow the current plan again. */
    public DetailView discardPlannedWeeklySlots(Editor editor) {
        return calendarChange(editor, (portal, by) -> {
            requireWeeklyPlanVisible(portal, by);
            LocalDate from = portal.getPlannedWeeklySlotsFrom();
            if (syncService.discardPlannedPlan(portal)) {
                activityLog.entry(portal, by.actor(), StorePortalAction.WEEKLY_PLAN_DISCARDED).actorName(by.name())
                        .details(PLAN_DAY.format(from)).save();
            }
            return null;
        });
    }

    /** The store staff on the link may not change a weekly plan the responsible people hid from them. */
    private static void requireWeeklyPlanVisible(StorePortal portal, ChangedBy by) {
        if (by.actor() == StorePortalActor.STORE && portal.isWeeklyPlanHiddenForStore()) {
            throw new ApiException(HttpStatus.FORBIDDEN, ApiErrorCode.STORE_PORTAL_WEEKLY_PLAN_HIDDEN);
        }
    }

    private static final java.time.format.DateTimeFormatter PLAN_DAY = java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy");

    public DetailView addPickup(Editor editor, Instant date, int totalSlots, String description, String reason) {
        Instant pickupDate = validatePickup(date, totalSlots, description);
        return calendarChange(editor, (portal, by) -> {
            requireFreeTime(portal, pickupDate, null);
            StorePortalPickup pickup = new StorePortalPickup();
            pickup.setPortal(portal);
            pickup.setPickupDate(pickupDate);
            pickup.setTotalSlots(totalSlots);
            pickup.setDescription(StorePortalSyncService.emptyToNull(description));
            pickup.setNote(StorePortalSyncService.emptyToNull(reason));
            pickup.setManuallyChanged(true);
            pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
            pickupRepository.save(pickup);
            activityLog.entry(portal, by.actor(), StorePortalAction.PICKUP_ADDED).actorName(by.name())
                    .pickupDate(pickupDate).totalSlots(totalSlots).reason(reason).details(StorePortalSyncService.emptyToNull(description)).save();
            return null;
        });
    }

    public DetailView updatePickup(Editor editor, UUID pickupId, Instant date, int totalSlots, String description, String reason) {
        Instant pickupDate = validatePickup(date, totalSlots, description);
        return calendarChange(editor, (portal, by) -> {
            StorePortalPickup pickup = requirePickup(portal, pickupId);
            if (pickup.isRemoved()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("Restore the pickup before changing it."));
            }
            if (!pickup.getPickupDate().isAfter(Instant.now())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_PICKUP_IN_PAST);
            }
            requireFreeTime(portal, pickupDate, pickup.getId());
            Instant oldDate = pickup.getPickupDate();
            List<String> changes = new ArrayList<>();
            if (pickup.getTotalSlots() != totalSlots) changes.add("Plätze " + pickup.getTotalSlots() + " → " + totalSlots);
            if (!StorePortalSyncService.nullToEmpty(pickup.getDescription()).equals(StorePortalSyncService.nullToEmpty(StorePortalSyncService.emptyToNull(description)))) {
                String newDescription = StorePortalSyncService.emptyToNull(description);
                changes.add(newDescription == null ? "Beschreibung entfernt" : "Beschreibung: " + newDescription);
            }
            if (oldDate.equals(pickupDate) && changes.isEmpty()) {
                return null;
            }
            pickup.setPickupDate(pickupDate);
            pickup.setTotalSlots(totalSlots);
            pickup.setDescription(StorePortalSyncService.emptyToNull(description));
            pickup.setNote(StorePortalSyncService.emptyToNull(reason));
            pickup.setManuallyChanged(true);
            // Deleted on Foodsharing: changing it opens it again there, like "Open again".
            if (pickup.getFoodsharingDifference() == StorePortalFoodsharingDifference.REMOVED_ON_FOODSHARING
                    // Missing there and still being checked: the same, so the change is sent instead of marked as deleted.
                    // With a new time the sync still needs the old date, to cancel the pickup should it show up again.
                    || (oldDate.equals(pickupDate) && StorePortalSyncService.VANISHED_MESSAGE.equals(pickup.getSyncMessage()))) {
                pickup.setFoodsharingDate(null);
            }
            pickup.setSyncMessage(null);
            StorePortalSyncService.clearDifference(pickup);
            pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
            activityLog.entry(portal, by.actor(), StorePortalAction.PICKUP_CHANGED).actorName(by.name())
                    .pickupDate(oldDate).newPickupDate(oldDate.equals(pickupDate) ? null : pickupDate)
                    .totalSlots(totalSlots).affectedCount(pickup.getBookedSlots()).reason(reason)
                    .details(changes.isEmpty() ? null : String.join(", ", changes)).save();
            return null;
        });
    }

    public DetailView removePickup(Editor editor, UUID pickupId, String reason) {
        String trimmedReason = StorePortalSyncService.emptyToNull(reason);
        if (trimmedReason == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_REASON_REQUIRED);
        }
        return calendarChange(editor, (portal, by) -> {
            StorePortalPickup pickup = requirePickup(portal, pickupId);
            if (pickup.isRemoved()) return null;
            if (!pickup.getPickupDate().isAfter(Instant.now())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_PICKUP_IN_PAST);
            }
            pickup.setRemoved(true);
            pickup.setNote(StorePortalSyncService.truncate(trimmedReason, 500));
            pickup.setManuallyChanged(true);
            StorePortalSyncService.clearDifference(pickup);
            pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
            activityLog.entry(portal, by.actor(), StorePortalAction.PICKUP_REMOVED).actorName(by.name())
                    .pickupDate(pickup.getPickupDate()).totalSlots(pickup.getTotalSlots()).affectedCount(pickup.getBookedSlots())
                    .reason(trimmedReason).save();
            return null;
        });
    }

    public DetailView restorePickup(Editor editor, UUID pickupId) {
        return calendarChange(editor, (portal, by) -> {
            StorePortalPickup pickup = requirePickup(portal, pickupId);
            if (!pickup.isRemoved()) return null;
            if (!pickup.getPickupDate().isAfter(Instant.now())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_PICKUP_IN_PAST);
            }
            requireFreeTime(portal, pickup.getPickupDate(), pickup.getId());
            pickup.setRemoved(false);
            pickup.setNote(null);
            // Kept by hand, also when the weekly plan had removed it.
            pickup.setManuallyChanged(true);
            StorePortalSyncService.clearDifference(pickup);
            pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
            activityLog.entry(portal, by.actor(), StorePortalAction.PICKUP_RESTORED).actorName(by.name())
                    .pickupDate(pickup.getPickupDate()).totalSlots(pickup.getTotalSlots()).save();
            return null;
        });
    }

    /** Settles a pickup changed directly on Foodsharing (reopened after it was deleted, added there, or deleted there). */
    public DetailView resolvePickupDifference(Editor editor, UUID pickupId, StorePortalDifferenceResolution resolution) {
        if (resolution == null) throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED);
        return calendarChange(editor, (portal, by) -> {
            StorePortalPickup pickup = requirePickup(portal, pickupId);
            StorePortalFoodsharingDifference difference = pickup.getFoodsharingDifference();
            if (difference == null) return null;
            boolean keepPortal = resolution == StorePortalDifferenceResolution.KEEP_PORTAL;
            String details;
            if (difference == StorePortalFoodsharingDifference.REOPENED_ON_FOODSHARING) {
                if (!pickup.getPickupDate().isAfter(Instant.now())) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_PICKUP_IN_PAST);
                }
                if (keepPortal) {
                    // The sync cancels it again on Foodsharing; whoever signed in meanwhile is told the reason.
                    details = "Wieder abgesagt";
                } else {
                    requireFreeTime(portal, pickup.getPickupDate(), pickup.getId());
                    pickup.setRemoved(false);
                    pickup.setNote(null);
                    details = "Wiederhergestellt";
                }
                pickup.setFoodsharingDate(pickup.getPickupDate());
            } else if (difference == StorePortalFoodsharingDifference.REMOVED_ON_FOODSHARING) {
                if (keepPortal) {
                    if (!pickup.getPickupDate().isAfter(Instant.now())) {
                        throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_PICKUP_IN_PAST);
                    }
                    // The sync opens it again on Foodsharing.
                    details = "Auf Foodsharing wieder geöffnet";
                } else {
                    pickup.setRemoved(true);
                    // Its weekly pickup is gone on Foodsharing already: nothing is left to cancel.
                    if (pickup.getPickupDate().equals(pickup.getScheduleDate())) pickup.setScheduleCancelled(true);
                    details = "Löschung übernommen";
                }
                pickup.setFoodsharingDate(null);
            } else if (keepPortal) {
                if (!pickup.getPickupDate().isAfter(Instant.now())) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_PICKUP_IN_PAST);
                }
                // The sync cancels it on Foodsharing.
                pickup.setRemoved(true);
                details = "Auf Foodsharing abgesagt";
            } else {
                details = "Behalten";
            }
            pickup.setManuallyChanged(true);
            pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
            StorePortalSyncService.clearDifference(pickup);
            activityLog.entry(portal, by.actor(), StorePortalAction.FOODSHARING_DIFFERENCE_RESOLVED).actorName(by.name())
                    .pickupDate(pickup.getPickupDate()).totalSlots(pickup.getTotalSlots()).details(details).save();
            return null;
        });
    }

    /** Settles weekly pickups changed directly on Foodsharing: the portal's are sent again, or Foodsharing's taken over. */
    public DetailView resolveWeeklyPlanDifference(Editor editor, StorePortalDifferenceResolution resolution) {
        if (resolution == null) throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED);
        return calendarChange(editor, (portal, by) -> {
            requireWeeklyPlanVisible(portal, by);
            String onFoodsharing = portal.getFoodsharingWeeklyPlan();
            if (onFoodsharing == null) return null;
            if (resolution == StorePortalDifferenceResolution.KEEP_PORTAL) {
                syncService.replaceWeeklySlots(portal, syncService.currentSlots(portal));
                activityLog.entry(portal, by.actor(), StorePortalAction.FOODSHARING_DIFFERENCE_RESOLVED).actorName(by.name())
                        .details("Wochenplan des Portals gilt").save();
            } else {
                // Made to fit the portal's rules (1 to 50 places, 100 characters, one pickup per time), so it can always be taken over.
                java.util.Map<String, FoodsharingPickupApiClient.RegularPickupSlot> byTime = new java.util.LinkedHashMap<>();
                for (FoodsharingPickupApiClient.RegularPickupSlot slot : StorePortalSyncService.parsePlanText(onFoodsharing)) {
                    if (slot.totalSlots() <= 0) continue;
                    byTime.putIfAbsent(slot.isoWeekday() + " " + slot.startTime(), new FoodsharingPickupApiClient.RegularPickupSlot(
                            slot.isoWeekday(), slot.startTime(), Math.min(slot.totalSlots(), 50), StorePortalSyncService.truncate(slot.description(), 100)));
                }
                List<FoodsharingPickupApiClient.RegularPickupSlot> slots = validateWeeklySlots(new ArrayList<>(byTime.values()));
                syncService.replaceWeeklySlots(portal, slots);
                activityLog.entry(portal, by.actor(), StorePortalAction.FOODSHARING_DIFFERENCE_RESOLVED).actorName(by.name())
                        .details("Wochenplan von Foodsharing übernommen: " + describeWeeklySlots(slots)).save();
            }
            return null;
        });
    }

    public DetailView storeMessage(String token, String body, String authorName) {
        return storeChange(token, portal -> {
            saveMessage(portal, StorePortalActor.STORE, StorePortalSyncService.emptyToNull(authorName), body);
            return null;
        }, false, true);
    }

    /**
     * Adds an email address of the store staff for chat notifications and sends the confirmation email. Says nothing
     * about whether the address was known or the limit reached, so addresses cannot be guessed.
     */
    public void subscribeEmail(String token, String email, String language) {
        UUID portalId = requirePortalIdByToken(token);
        String normalized = normalizeEmail(email);
        LanguageCode languageCode = LanguageCode.fromCode(language);
        record Confirmation(String storeName, String confirmToken) {}
        Confirmation confirmation = transaction.execute(status -> {
            // Locked, so parallel requests cannot pass the address limit or the confirmation limit together.
            StorePortal portal = portalRepository.findByIdForUpdate(portalId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.STORE_PORTAL_LINK_INVALID));
            if (!confirmationAllowed(portalId)) {
                log.info("Store portal {} email subscription ignored: {} confirmation emails in the last hour", portalId, maxConfirmationsPerHour);
                return null;
            }
            Optional<StorePortalEmailSubscription> existing = emailSubscriptionRepository.findByPortalAndEmail(portal, normalized);
            if (existing.isPresent()) {
                StorePortalEmailSubscription subscription = existing.get();
                // Unconfirmed: send the confirmation again, but not more often than every 10 minutes.
                if (subscription.getConfirmedAt() != null || subscription.getUpdatedAt().isAfter(Instant.now().minus(Duration.ofMinutes(10)))) {
                    return null;
                }
                subscription.setLanguage(languageCode.getCode());
                subscription.setUpdatedAt(Instant.now());
                recordConfirmation(portalId);
                return new Confirmation(portal.getStoreName(), subscription.getConfirmToken());
            }
            if (emailSubscriptionRepository.countByPortal(portal) >= MAX_EMAIL_SUBSCRIPTIONS) {
                log.info("Store portal {} email subscription refused: limit of {} reached", portalId, MAX_EMAIL_SUBSCRIPTIONS);
                return null;
            }
            StorePortalEmailSubscription subscription = new StorePortalEmailSubscription();
            subscription.setPortal(portal);
            subscription.setEmail(normalized);
            subscription.setLanguage(languageCode.getCode());
            subscription.setConfirmToken(newToken());
            subscription.setUnsubscribeToken(newToken());
            emailSubscriptionRepository.save(subscription);
            recordConfirmation(portalId);
            return new Confirmation(portal.getStoreName(), subscription.getConfirmToken());
        });
        if (confirmation != null) {
            chatNotificationService.sendConfirmation(normalized, languageCode, confirmation.storeName(), confirmation.confirmToken());
        }
    }

    /** Whether another confirmation email may go out for the portal this hour; called with the portal row locked. */
    private boolean confirmationAllowed(UUID portalId) {
        java.util.Deque<Instant> sent = recentConfirmations.computeIfAbsent(portalId, id -> new java.util.ArrayDeque<>());
        synchronized (sent) {
            Instant hourAgo = Instant.now().minus(Duration.ofHours(1));
            while (!sent.isEmpty() && sent.peekFirst().isBefore(hourAgo)) sent.pollFirst();
            return sent.size() < maxConfirmationsPerHour;
        }
    }

    private void recordConfirmation(UUID portalId) {
        java.util.Deque<Instant> sent = recentConfirmations.computeIfAbsent(portalId, id -> new java.util.ArrayDeque<>());
        synchronized (sent) {
            sent.addLast(Instant.now());
        }
    }

    /** Removes an email address of the store staff from the chat notifications (no answer whether it was there). */
    public void unsubscribeEmail(String token, String email) {
        UUID portalId = requirePortalIdByToken(token);
        String normalized = normalizeEmail(email);
        transaction.executeWithoutResult(status -> portalRepository.findById(portalId)
                .flatMap(portal -> emailSubscriptionRepository.findByPortalAndEmail(portal, normalized))
                .ifPresent(emailSubscriptionRepository::delete));
    }

    /** The link in the confirmation email: from now on the address gets the chat messages. */
    public void confirmEmail(String confirmToken) {
        String value = StorePortalSyncService.emptyToNull(confirmToken);
        transaction.executeWithoutResult(status -> {
            StorePortalEmailSubscription subscription = (value == null ? Optional.<StorePortalEmailSubscription>empty()
                    : emailSubscriptionRepository.findByConfirmToken(value))
                    .filter(candidate -> candidate.getPortal().getToken() != null)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
            if (subscription.getConfirmedAt() == null) subscription.setConfirmedAt(Instant.now());
        });
    }

    /** The link in every notification email; an unknown link counts as already unsubscribed. */
    public void unsubscribeByToken(String unsubscribeToken) {
        String value = StorePortalSyncService.emptyToNull(unsubscribeToken);
        if (value == null) return;
        transaction.executeWithoutResult(status -> emailSubscriptionRepository.findByUnsubscribeToken(value)
                .ifPresent(emailSubscriptionRepository::delete));
    }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("Email is required."));
        }
        String normalized = email.trim().toLowerCase(java.util.Locale.ROOT);
        try {
            new InternetAddress(normalized).validate();
        } catch (AddressException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("Email is invalid."));
        }
        if (normalized.length() > 255) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("Email is invalid."));
        }
        return normalized;
    }

    public DetailView storeSync(String token) {
        UUID portalId = requirePortalIdByToken(token);
        syncService.sync(portalId);
        return storeDetail(token, false);
    }

    /** Who changes the calendar: the store staff through the link, or the responsible person signed in. */
    public record Editor(String token, UUID portalId) {
        public static Editor store(String token) { return new Editor(token, null); }
        public static Editor owner(UUID portalId) { return new Editor(null, portalId); }
    }

    private record ChangedBy(StorePortalActor actor, String name) {}

    /** Applies a calendar change while no sync runs, then starts a sync to bring it to Foodsharing. */
    private DetailView calendarChange(Editor editor, java.util.function.BiFunction<StorePortal, ChangedBy, Void> change) {
        UUID portalId;
        ChangedBy by;
        if (editor.token() != null) {
            portalId = requirePortalIdByToken(editor.token());
            by = new ChangedBy(StorePortalActor.STORE, null);
        } else {
            User owner = requireOwner();
            requireOwnedPortalId(editor.portalId());
            portalId = editor.portalId();
            by = new ChangedBy(StorePortalActor.OWNER, owner.getName());
        }
        DetailView view = syncService.withPortalLock(portalId, () -> transaction.execute(status -> {
            StorePortal portal = (editor.token() != null ? portalRepository.findByToken(editor.token()) : portalRepository.findById(portalId))
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                            editor.token() != null ? ApiErrorCode.STORE_PORTAL_LINK_INVALID : ApiErrorCode.RESOURCE_NOT_FOUND));
            change.apply(portal, by);
            // Due on the database too: the background sync below is only in memory (lost on a restart).
            portal.setNextSyncAt(null);
            pickupRepository.flush();
            return detail(portal, by.actor(), false);
        }));
        syncService.syncSoon(portalId);
        return view;
    }

    /** Applies a change of the store staff (a chat message) while no sync runs. */
    private DetailView storeChange(String token, Function<StorePortal, Void> change, boolean calendarChanged, boolean markRead) {
        UUID portalId = requirePortalIdByToken(token);
        DetailView view = syncService.withPortalLock(portalId, () -> transaction.execute(status -> {
            StorePortal portal = portalRepository.findByToken(token)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.STORE_PORTAL_LINK_INVALID));
            change.apply(portal);
            // Due on the database too: the background sync below is only in memory (lost on a restart).
            if (calendarChanged) portal.setNextSyncAt(null);
            pickupRepository.flush();
            return detail(portal, StorePortalActor.STORE, markRead);
        }));
        if (calendarChanged) {
            syncService.syncSoon(portalId);
        }
        return view;
    }

    private UUID requirePortalIdByToken(String token) {
        if (token == null || token.isBlank()) {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.STORE_PORTAL_LINK_INVALID);
        }
        return transaction.execute(status -> portalRepository.findByToken(token).map(StorePortal::getId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.STORE_PORTAL_LINK_INVALID)));
    }

    private StorePortalPickup requirePickup(StorePortal portal, UUID pickupId) {
        return pickupRepository.findById(pickupId)
                .filter(pickup -> pickup.getPortal().getId().equals(portal.getId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
    }

    private void requireFreeTime(StorePortal portal, Instant date, UUID exceptPickupId) {
        boolean taken = pickupRepository.findAllByPortalAndPickupDateAfterOrderByPickupDateAsc(portal, date.minusSeconds(1)).stream()
                .anyMatch(other -> !other.isRemoved() && other.getPickupDate().equals(date) && !other.getId().equals(exceptPickupId));
        if (taken) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_PICKUP_TIME_TAKEN);
        }
    }

    private static Instant validatePickup(Instant date, int totalSlots, String description) {
        if (date == null || !date.isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_PICKUP_IN_PAST);
        }
        if (totalSlots < 1 || totalSlots > StorePortalSyncService.MAX_SLOTS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_SLOT_COUNT_OUT_OF_RANGE);
        }
        if (description != null && description.trim().length() > StorePortalSyncService.MAX_DESCRIPTION_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("description"));
        }
        return date.truncatedTo(ChronoUnit.MINUTES);
    }

    static List<FoodsharingPickupApiClient.RegularPickupSlot> validateWeeklySlots(List<FoodsharingPickupApiClient.RegularPickupSlot> slots) {
        List<FoodsharingPickupApiClient.RegularPickupSlot> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (FoodsharingPickupApiClient.RegularPickupSlot slot : slots == null ? List.<FoodsharingPickupApiClient.RegularPickupSlot>of() : slots) {
            LocalTime time;
            try {
                time = LocalTime.parse(slot.startTime());
            } catch (RuntimeException exception) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_INVALID_SCHEDULE);
            }
            if (slot.isoWeekday() < 1 || slot.isoWeekday() > 7 || slot.totalSlots() < 1 || slot.totalSlots() > StorePortalSyncService.MAX_SLOTS
                    || (slot.description() != null && slot.description().trim().length() > StorePortalSyncService.MAX_DESCRIPTION_LENGTH)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_INVALID_SCHEDULE);
            }
            String startTime = time.truncatedTo(ChronoUnit.MINUTES).toString();
            if (!seen.add(slot.isoWeekday() + "-" + startTime)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_PICKUP_TIME_TAKEN);
            }
            result.add(new FoodsharingPickupApiClient.RegularPickupSlot(slot.isoWeekday(), startTime, slot.totalSlots(),
                    StorePortalSyncService.emptyToNull(slot.description())));
        }
        result.sort(java.util.Comparator.comparingInt(FoodsharingPickupApiClient.RegularPickupSlot::isoWeekday)
                .thenComparing(FoodsharingPickupApiClient.RegularPickupSlot::startTime));
        return result;
    }

    private static String describeWeeklySlots(List<FoodsharingPickupApiClient.RegularPickupSlot> slots) {
        if (slots.isEmpty()) return "Keine wöchentlichen Abholungen";
        String[] days = {"", "Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};
        return String.join(", ", slots.stream().map(slot -> days[slot.isoWeekday()] + " " + slot.startTime() + " (" + slot.totalSlots() + ")").toList());
    }

    private void saveMessage(StorePortal portal, StorePortalActor author, String authorName, String body) {
        String text = body == null ? "" : body.trim();
        if (text.isEmpty() || text.length() > 4000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("body"));
        }
        StorePortalMessage message = new StorePortalMessage();
        message.setPortal(portal);
        message.setAuthor(author);
        message.setAuthorName(StorePortalSyncService.truncate(authorName, 255));
        message.setBody(text);
        messageRepository.save(message);
        messageRepository.flush();
        // Told to the other side after the commit, on another thread (StorePortalChatNotificationService).
        eventPublisher.publishEvent(new StorePortalMessageCreatedEvent(message.getId()));
        // Writing means having read what came before.
        if (author == StorePortalActor.OWNER) portal.setOwnerReadMessagesAt(Instant.now());
        else portal.setStoreReadMessagesAt(Instant.now());
    }

    // ---------------------------------------------------------------- views

    public record DetailView(StorePortal portal, String ownerName, Integer releaseDays, List<StorePortalWeeklySlot> weeklySlots,
                             LocalDate plannedWeeklySlotsFrom, List<StorePortalWeeklySlot> plannedWeeklySlots,
                             List<StorePortalPickup> pickups, List<StorePortalActivity> activities, List<StorePortalMessage> messages,
                             long unreadMessages, boolean weeklyPlanHidden, boolean foodsharingWeeklyPlanDiffers,
                             List<FoodsharingPickupApiClient.RegularPickupSlot> foodsharingWeeklySlots) {}

    /** The portal as one side sees it; marks the chat as read for that side. */
    /** The portal as the viewer sees it; with {@code markRead} (chat open, message sent) the chat counts as read. */
    private DetailView detail(StorePortal portal, StorePortalActor viewer, boolean markRead) {
        Instant now = Instant.now();
        if (markRead) {
            if (viewer == StorePortalActor.OWNER) portal.setOwnerReadMessagesAt(now);
            else portal.setStoreReadMessagesAt(now);
        }
        long unread = unreadMessages(portal, viewer);
        Instant startOfToday = LocalDate.now(StorePortalSyncService.ZONE).atStartOfDay(StorePortalSyncService.ZONE).toInstant();
        List<StorePortalMessage> messages = new ArrayList<>(messageRepository.findTop200ByPortalOrderByCreatedAtDesc(portal));
        java.util.Collections.reverse(messages);
        Long interval = portal.getCalendarIntervalSeconds();
        // The store staff on the link get no weekly plan when the responsible people hid it.
        boolean hideWeeklyPlan = viewer == StorePortalActor.STORE && portal.isWeeklyPlanHiddenForStore();
        LocalDate plannedFrom = hideWeeklyPlan ? null : portal.getPlannedWeeklySlotsFrom();
        return new DetailView(portal, portal.getOwner().getName(),
                interval == null || interval <= 0 ? null : (int) Duration.ofSeconds(interval).toDays(),
                hideWeeklyPlan ? List.of() : weeklySlotRepository.findAllByPortalAndValidFromIsNullOrderByWeekdayAscStartTimeAsc(portal),
                plannedFrom,
                plannedFrom == null ? List.of()
                        : weeklySlotRepository.findAllByPortalAndValidFromIsNotNullOrderByWeekdayAscStartTimeAsc(portal),
                pickupRepository.findAllByPortalAndPickupDateAfterOrderByPickupDateAsc(portal, startOfToday.minusSeconds(1)),
                hideWeeklyPlan ? withoutWeeklyPlanDetails(activityRepository.findTop200ByPortalOrderByCreatedAtDesc(portal))
                        : activityRepository.findTop200ByPortalOrderByCreatedAtDesc(portal),
                messages, unread, portal.isWeeklyPlanHiddenForStore(),
                !hideWeeklyPlan && portal.getFoodsharingWeeklyPlan() != null,
                hideWeeklyPlan ? List.of() : StorePortalSyncService.parsePlanText(portal.getFoodsharingWeeklyPlan()));
    }

    private static final Set<StorePortalAction> WEEKLY_PLAN_ACTIONS = java.util.EnumSet.of(StorePortalAction.WEEKLY_SLOTS_CHANGED,
            StorePortalAction.WEEKLY_SLOTS_PLANNED, StorePortalAction.WEEKLY_PLAN_DISCARDED, StorePortalAction.WEEKLY_PLAN_APPLIED,
            StorePortalAction.FOODSHARING_WEEKLY_PLAN_CHANGED);

    /**
     * For the store staff while the weekly plan is hidden: the weekly plan entries stay in the log, but without their
     * details, which describe the plan. Copies that are never saved, so the stored entries keep their details.
     */
    private static List<StorePortalActivity> withoutWeeklyPlanDetails(List<StorePortalActivity> activities) {
        return activities.stream().map(activity -> {
            // A settled difference about the weekly plan has no pickup date; one about a pickup keeps its details.
            boolean weeklyPlan = WEEKLY_PLAN_ACTIONS.contains(activity.getAction())
                    || (activity.getAction() == StorePortalAction.FOODSHARING_DIFFERENCE_RESOLVED && activity.getPickupDate() == null);
            if (!weeklyPlan || activity.getDetails() == null) return activity;
            StorePortalActivity copy = new StorePortalActivity();
            copy.setId(activity.getId());
            copy.setCreatedAt(activity.getCreatedAt());
            copy.setUpdatedAt(activity.getUpdatedAt());
            copy.setPortal(activity.getPortal());
            copy.setActor(activity.getActor());
            copy.setActorName(activity.getActorName());
            copy.setAction(activity.getAction());
            copy.setPickupDate(activity.getPickupDate());
            copy.setNewPickupDate(activity.getNewPickupDate());
            copy.setTotalSlots(activity.getTotalSlots());
            copy.setAffectedCount(activity.getAffectedCount());
            copy.setReason(activity.getReason());
            return copy;
        }).toList();
    }

    /** Messages of the other side since the viewer last read the chat. */
    private long unreadMessages(StorePortal portal, StorePortalActor viewer) {
        StorePortalActor otherSide = viewer == StorePortalActor.OWNER ? StorePortalActor.STORE : StorePortalActor.OWNER;
        Instant readAt = viewer == StorePortalActor.OWNER ? portal.getOwnerReadMessagesAt() : portal.getStoreReadMessagesAt();
        return readAt == null ? messageRepository.countByPortalAndAuthor(portal, otherSide)
                : messageRepository.countByPortalAndAuthorAndCreatedAtAfter(portal, otherSide, readAt);
    }

    private SummaryView summary(StorePortal portal, User viewer) {
        return new SummaryView(portal.getId(), portal.getStoreId(), portal.getStoreName(), portal.getToken(), portal.getTokenCreatedAt(),
                portal.getLastSyncAt(), portal.getLastSyncError(), portal.getLastPortalAccessAt(),
                unreadMessages(portal, StorePortalActor.OWNER),
                pickupRepository.countPendingChanges(portal, Instant.now(), java.util.EnumSet.of(StorePortalSyncStatus.WAITING_FOR_RELEASE,
                        StorePortalSyncStatus.PENDING, StorePortalSyncStatus.FAILED)),
                portal.getCreatedAt(), portal.getOwner().getName(), portal.getOwner().getId().equals(viewer.getId()));
    }

    private static String newToken() {
        return UUID.randomUUID().toString();
    }

    static boolean sameInstant(Instant left, Instant right) {
        return Objects.equals(left, right);
    }
}
