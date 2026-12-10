package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.FoodsharingAdminConnection;
import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalActivity;
import ch.it4user.foodsharing.domain.entity.StorePortalMessage;
import ch.it4user.foodsharing.domain.entity.StorePortalPickup;
import ch.it4user.foodsharing.domain.entity.StorePortalWeeklySlot;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.StorePortalAction;
import ch.it4user.foodsharing.domain.enumtype.StorePortalActor;
import ch.it4user.foodsharing.domain.enumtype.StorePortalSyncStatus;
import ch.it4user.foodsharing.domain.enumtype.UserPermission;
import ch.it4user.foodsharing.repository.FoodsharingAdminConnectionRepository;
import ch.it4user.foodsharing.repository.StorePortalActivityRepository;
import ch.it4user.foodsharing.repository.StorePortalMessageRepository;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    public StorePortalService(StorePortalRepository portalRepository, StorePortalWeeklySlotRepository weeklySlotRepository,
                              StorePortalPickupRepository pickupRepository, StorePortalActivityRepository activityRepository,
                              StorePortalMessageRepository messageRepository, FoodsharingAdminConnectionRepository connectionRepository,
                              FoodsharingPickupApiClient client, CryptoService cryptoService, CurrentActorService currentActorService,
                              StorePortalSyncService syncService, StorePortalActivityLog activityLog,
                              FoodsharingStoreAccessService storeAccessService, PlatformTransactionManager transactionManager) {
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
        transaction.executeWithoutResult(status -> connectionRepository.findByAdminUser(owner).ifPresent(connectionRepository::delete));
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
            List<FoodsharingPickupApiClient.RegularPickupSlot> regular = client.regularPickups(connection, storeId);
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
            activityLog.entry(portal, StorePortalActor.OWNER, StorePortalAction.LINK_CREATED).actorName(owner.getName())
                    .details("Der bisherige Link funktioniert nicht mehr.").save();
            return summary(portal, owner);
        });
    }

    public SummaryView revokeToken(UUID portalId) {
        return ownerChange(portalId, (portal, owner) -> {
            portal.setToken(null);
            portal.setTokenCreatedAt(null);
            activityLog.entry(portal, StorePortalActor.OWNER, StorePortalAction.LINK_REVOKED).actorName(owner.getName()).save();
            return summary(portal, owner);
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
            LocalDate from = portal.getPlannedWeeklySlotsFrom();
            if (syncService.discardPlannedPlan(portal)) {
                activityLog.entry(portal, by.actor(), StorePortalAction.WEEKLY_PLAN_DISCARDED).actorName(by.name())
                        .details(PLAN_DAY.format(from)).save();
            }
            return null;
        });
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
            pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
            activityLog.entry(portal, by.actor(), StorePortalAction.PICKUP_RESTORED).actorName(by.name())
                    .pickupDate(pickup.getPickupDate()).totalSlots(pickup.getTotalSlots()).save();
            return null;
        });
    }

    public DetailView storeMessage(String token, String body, String authorName) {
        return storeChange(token, portal -> {
            saveMessage(portal, StorePortalActor.STORE, StorePortalSyncService.emptyToNull(authorName), body);
            return null;
        }, false, true);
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
        // Writing means having read what came before.
        if (author == StorePortalActor.OWNER) portal.setOwnerReadMessagesAt(Instant.now());
        else portal.setStoreReadMessagesAt(Instant.now());
    }

    // ---------------------------------------------------------------- views

    public record DetailView(StorePortal portal, String ownerName, Integer releaseDays, List<StorePortalWeeklySlot> weeklySlots,
                             LocalDate plannedWeeklySlotsFrom, List<StorePortalWeeklySlot> plannedWeeklySlots,
                             List<StorePortalPickup> pickups, List<StorePortalActivity> activities, List<StorePortalMessage> messages,
                             long unreadMessages) {}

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
        return new DetailView(portal, portal.getOwner().getName(),
                interval == null || interval <= 0 ? null : (int) Duration.ofSeconds(interval).toDays(),
                weeklySlotRepository.findAllByPortalAndValidFromIsNullOrderByWeekdayAscStartTimeAsc(portal),
                portal.getPlannedWeeklySlotsFrom(),
                portal.getPlannedWeeklySlotsFrom() == null ? List.of()
                        : weeklySlotRepository.findAllByPortalAndValidFromIsNotNullOrderByWeekdayAscStartTimeAsc(portal),
                pickupRepository.findAllByPortalAndPickupDateAfterOrderByPickupDateAsc(portal, startOfToday.minusSeconds(1)),
                activityRepository.findTop200ByPortalOrderByCreatedAtDesc(portal),
                messages, unread);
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
