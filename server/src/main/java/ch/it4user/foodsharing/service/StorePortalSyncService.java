package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.FoodsharingAdminConnection;
import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalPickup;
import ch.it4user.foodsharing.domain.entity.StorePortalWeeklySlot;
import ch.it4user.foodsharing.domain.enumtype.StorePortalAction;
import ch.it4user.foodsharing.domain.enumtype.StorePortalActor;
import ch.it4user.foodsharing.domain.enumtype.StorePortalFoodsharingDifference;
import ch.it4user.foodsharing.domain.enumtype.StorePortalSyncStatus;
import ch.it4user.foodsharing.repository.FoodsharingAdminConnectionRepository;
import ch.it4user.foodsharing.repository.StorePortalPickupRepository;
import ch.it4user.foodsharing.repository.StorePortalRepository;
import ch.it4user.foodsharing.repository.StorePortalWeeklySlotRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpStatusCodeException;

/**
 * Brings Foodsharing in line with the calendar of each company portal.
 *
 * <p>The weekly slots are Foodsharing's regular pickups, which Foodsharing shows only {@code calendarInterval} ahead
 * (at most 4 weeks). Every other change is a manual pickup at a date: a manual pickup replaces the regular pickup at
 * the same time, and one with 0 slots cancels it. Cancelling works ahead of time, so removed and moved pickups are
 * cancelled at once; new or moved pickups are only created once their date is open for sign-ups, so they do not open
 * earlier than the regular ones.
 *
 * <p>When a pickup with foodsavers signed in moves by less than {@link #SMALL_TIME_CHANGE}, the foodsavers get a
 * message and the pickup on Foodsharing keeps its time with a comment about the new time (Foodsharing cannot move
 * sign-ups). When it moves further or is removed, the foodsavers are signed out with a message and the pickup is
 * cancelled; a moved pickup is created again at the new time.
 *
 * <p>A weekly plan can also be planned from a later day. Until then Foodsharing keeps the current regular pickups,
 * and the calendar follows the planned plan from that day on: each pickup of the current plan on those days is moved to
 * the planned time (or removed), so the sync changes them on Foodsharing like any other change, as soon as their date
 * is shown. On that day the planned plan becomes Foodsharing's regular pickups.
 *
 * <p>Foodsharing is only asked when there is work: right after a change, when a pickup waiting for its date to open
 * can be created ({@code nextSyncAt}), to retry a failure, when somebody opens the portal and the booked numbers are
 * older than {@link #VIEW_REFRESH}, and once a day as a check. The release window is read once a day.
 */
@Service
public class StorePortalSyncService {
    private static final Logger log = LoggerFactory.getLogger(StorePortalSyncService.class);
    static final ZoneId ZONE = ZoneId.of("Europe/Zurich");
    static final Duration SMALL_TIME_CHANGE = Duration.ofHours(2);
    static final int CALENDAR_WEEKS = 8;
    static final int MAX_SLOTS = 50;
    static final int MAX_DESCRIPTION_LENGTH = 100;
    private static final Duration DEFAULT_RELEASE_WINDOW = Duration.ofDays(28);
    /** Booked numbers shown in the portal may be this old before opening it fetches them again. */
    static final Duration VIEW_REFRESH = Duration.ofMinutes(15);
    private static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(30);
    private static final Duration ROUTINE_CHECK = Duration.ofDays(1);
    private static final Duration INTERVAL_CHECK = Duration.ofDays(1);
    /** Earliest new reading of the booking window when pickups Foodsharing showed are gone. */
    /** All pickups gone at once may be an empty answer from Foodsharing: only believed when it lasts this long. */
    private static final Duration ALL_VANISHED_HOLD = Duration.ofHours(3);
    private static final Duration INTERVAL_RECHECK = Duration.ofMinutes(10);
    /** Foodsharing store log: the slots of a pickup were set (also adding, cancelling or opening it again). */
    static final int LOG_SLOT_COUNT_CHANGED = 22;
    /** Foodsharing store log: the weekly pickups were changed. */
    static final int LOG_REGULAR_PICKUPS_CHANGED = 26;
    private static final DateTimeFormatter MESSAGE_DATE = DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy 'um' HH:mm 'Uhr'", Locale.GERMAN).withZone(ZONE);
    private static final DateTimeFormatter MESSAGE_TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN).withZone(ZONE);
    private static final DateTimeFormatter COMMENT_DATE_TIME = DateTimeFormatter.ofPattern("d.M. HH:mm", Locale.GERMAN).withZone(ZONE);

    private final StorePortalRepository portalRepository;
    private final StorePortalWeeklySlotRepository weeklySlotRepository;
    private final StorePortalPickupRepository pickupRepository;
    private final FoodsharingAdminConnectionRepository connectionRepository;
    private final FoodsharingPickupApiClient client;
    private final FoodsharingAvailability availability;
    private final StorePortalActivityLog activityLog;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transaction;
    private final Map<UUID, ReentrantLock> locks = new ConcurrentHashMap<>();
    private final Set<UUID> queued = ConcurrentHashMap.newKeySet();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "store-portal-sync");
        thread.setDaemon(true);
        return thread;
    });

    public StorePortalSyncService(StorePortalRepository portalRepository, StorePortalWeeklySlotRepository weeklySlotRepository,
                                  StorePortalPickupRepository pickupRepository, FoodsharingAdminConnectionRepository connectionRepository,
                                  FoodsharingPickupApiClient client, FoodsharingAvailability availability, StorePortalActivityLog activityLog,
                                  PlatformTransactionManager transactionManager, org.springframework.context.ApplicationEventPublisher eventPublisher) {
        this.activityLog = activityLog;
        this.eventPublisher = eventPublisher;
        this.portalRepository = portalRepository;
        this.weeklySlotRepository = weeklySlotRepository;
        this.pickupRepository = pickupRepository;
        this.connectionRepository = connectionRepository;
        this.client = client;
        this.availability = availability;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Runs {@code action} while no sync or other change of the portal runs (portal changes and syncs take turns). */
    public <T> T withPortalLock(UUID portalId, Supplier<T> action) {
        ReentrantLock lock = locks.computeIfAbsent(portalId, id -> new ReentrantLock());
        try {
            if (!lock.tryLock(60, TimeUnit.SECONDS)) {
                throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.CONFLICT);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.CONFLICT);
        }
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    /** Runs {@code action} if no sync or change of the portal runs right now (waits a moment at most), else returns empty. */
    public <T> Optional<T> withPortalLockIfFree(UUID portalId, Supplier<T> action) {
        ReentrantLock lock = locks.computeIfAbsent(portalId, id -> new ReentrantLock());
        try {
            if (!lock.tryLock(2, TimeUnit.SECONDS)) return Optional.empty();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(action.get());
        } finally {
            lock.unlock();
        }
    }

    /** Starts a sync of the portal in the background, e.g. right after the store changed something; at most one waits. */
    public void syncSoon(UUID portalId) {
        if (!queued.add(portalId)) return;
        executor.submit(() -> {
            queued.remove(portalId);
            try {
                sync(portalId);
            } catch (RuntimeException exception) {
                log.warn("Store portal {} sync failed: {}", portalId, exception.getMessage());
            }
        });
    }

    /** Syncs the portals that have work due; the others cost no Foodsharing request. */
    @Scheduled(initialDelayString = "${app.store-portal.initial-delay-ms:90000}", fixedDelayString = "${app.store-portal.interval-ms:300000}")
    public void scheduledSync() {
        List<UUID> due = portalRepository.findIdsDueForSync(Instant.now());
        if (due.isEmpty()) return;
        if (availability.isDown()) {
            log.debug("Store portal sync skipped: Foodsharing is down.");
            return;
        }
        for (UUID portalId : due) {
            try {
                sync(portalId);
            } catch (RuntimeException exception) {
                log.warn("Store portal {} sync failed: {}", portalId, exception.getMessage());
            }
        }
    }

    /** Syncs in the background when the booked numbers are older than {@link #VIEW_REFRESH}, e.g. on opening the portal. */
    public void refreshIfStale(StorePortal portal) {
        Instant last = portal.getLastSyncAt();
        if (last == null || last.isBefore(Instant.now().minus(VIEW_REFRESH))) {
            syncSoon(portal.getId());
        }
    }

    /** Extends the calendar and brings Foodsharing in line with it. */
    public void sync(UUID portalId) {
        withPortalLock(portalId, () -> {
            try {
                transaction.executeWithoutResult(status -> portalRepository.findById(portalId).ifPresent(this::syncInTransaction));
            } catch (RuntimeException exception) {
                String message = describe(exception);
                log.warn("Store portal {} could not be synced: {}", portalId, message);
                transaction.executeWithoutResult(status -> portalRepository.findById(portalId).ifPresent(portal -> {
                    portal.setLastSyncError(truncate(message, 2000));
                    portal.setLastSyncAt(Instant.now());
                    portal.setNextSyncAt(Instant.now().plus(RETRY_AFTER_FAILURE));
                }));
            }
            return null;
        });
    }

    private void syncInTransaction(StorePortal portal) {
        Instant now = Instant.now();
        PlannedPlan planned = plannedPlan(portal);
        if (planned != null && !LocalDate.now(ZONE).isBefore(planned.from())) {
            switchToPlannedPlan(portal, planned);
            planned = null;
        }
        extendCalendar(portal, LocalDate.now(ZONE));
        FoodsharingAdminConnection connection = requireConnection(portal);
        // The first sync of a new portal, or after the update that brought these checks: what Foodsharing has counts as
        // agreed, nothing is called a difference.
        boolean baseline = portal.getFoodsharingWeeklyPlanSeen() == null;
        String weeklyPlanSeenBefore = portal.getFoodsharingWeeklyPlanSeen();
        List<StorePortalFoodsharingDifferenceEvent.Difference> differences = new ArrayList<>();
        // Weekly pickups changed directly on Foodsharing: shown as a difference; until it is settled, no weekly pickup
        // is created or taken over (they would be duplicates of Foodsharing's new times).
        boolean planDiffers = checkWeeklyPlan(portal, connection, now, differences);
        Map<Instant, FoodsharingPickupApiClient.StorePickup> onFoodsharing = new HashMap<>();
        // A pickup with 0 slots and nobody signed in is a cancellation (Foodsharing normally hides those).
        client.storePickups(connection, portal.getStoreId()).stream()
                .filter(pickup -> pickup.totalSlots() > 0 || !pickup.userIds().isEmpty())
                .forEach(pickup -> onFoodsharing.put(pickup.date(), pickup));

        List<StorePortalPickup> pickups = pickupRepository.findAllByPortalAndPickupDateAfterOrderByPickupDateAsc(portal, now.minus(Duration.ofDays(1)));
        // Pickups Foodsharing showed and no longer does: its booking window may have changed, so it is read again
        // before anything is created again.
        boolean gone = pickups.stream().anyMatch(p -> !p.isRemoved() && p.getFoodsharingDate() != null
                && p.getFoodsharingDifference() != StorePortalFoodsharingDifference.REMOVED_ON_FOODSHARING
                && p.getFoodsharingDate().isAfter(now) && !onFoodsharing.containsKey(p.getFoodsharingDate()));
        Duration releaseWindow = releaseWindow(portal, connection, now, gone, baseline, differences);
        Instant releasedUntil = now.plus(releaseWindow);
        boolean pauseWeekly = planDiffers || portal.isRegularPickupsOff();
        if (!planDiffers) adoptUnknownFoodsharingPickups(portal, connection, pickups, onFoodsharing, now, !baseline, differences);
        VanishCheck vanishCheck = new VanishCheck(now.equals(portal.getCalendarIntervalCheckedAt()),
                allShownVanished(pickups, onFoodsharing, releasedUntil, now),
                pauseWeekly ? weeklyTimes(weeklyPlanSeenBefore) : Set.of());
        if (vanishCheck.allVanished()) {
            log.warn("Store portal {}: all pickups Foodsharing showed within the booking window are gone; they are only marked as deleted if this lasts", portal.getId());
        }
        int failed = 0;
        for (StorePortalPickup pickup : pickups) {
            if (!isOpen(pickup, now)) continue;
            try {
                syncPickup(portal, connection, pickup, onFoodsharing, releasedUntil, now, pauseWeekly, vanishCheck, differences);
            } catch (RuntimeException exception) {
                failed++;
                if (pickup.getSyncStatus() != StorePortalSyncStatus.FAILED) {
                    activityLog.entry(portal, StorePortalActor.SYSTEM, StorePortalAction.SYNC_FAILED)
                            .pickupDate(pickup.getPickupDate()).details(describe(exception)).save();
                }
                pickup.setSyncStatus(StorePortalSyncStatus.FAILED);
                pickup.setSyncMessage(truncate(describe(exception), 2000));
                log.warn("Store portal {} pickup {} at {} could not be synced: {}", portal.getId(), pickup.getId(), pickup.getPickupDate(), describe(exception));
            }
        }
        if (!planDiffers) checkReopenedPickups(portal, connection, pickups, onFoodsharing, now, differences);
        if (!differences.isEmpty()) {
            eventPublisher.publishEvent(new StorePortalFoodsharingDifferenceEvent(portal.getId(), List.copyOf(differences)));
        }
        portal.setLastSyncAt(now);
        portal.setLastSyncError(failed == 0 ? null : failed + " Abholung(en) konnten nicht an Foodsharing übertragen werden.");
        Instant next = nextSyncAt(pickups, releaseWindow, now, pauseWeekly);
        if (planned != null) {
            // The planned weekly plan becomes Foodsharing's regular pickups at the start of its first day.
            Instant switchAt = planned.from().atStartOfDay(ZONE).toInstant();
            if (switchAt.isBefore(next)) next = switchAt.isAfter(now) ? switchAt : now.plus(Duration.ofMinutes(1));
        }
        portal.setNextSyncAt(next);
    }

    /**
     * The store's release window ({@code calendarInterval}), read from Foodsharing at most once a day, or again (at most
     * every 10 minutes) when pickups Foodsharing showed are gone. 0 means weekly pickups are switched off there.
     */
    private Duration releaseWindow(StorePortal portal, FoodsharingAdminConnection connection, Instant now, boolean recheck,
                                   boolean baseline, List<StorePortalFoodsharingDifferenceEvent.Difference> differences) {
        Instant checked = portal.getCalendarIntervalCheckedAt();
        if (portal.getCalendarIntervalSeconds() == null || checked == null || checked.isBefore(now.minus(INTERVAL_CHECK))
                || (recheck && checked.isBefore(now.minus(INTERVAL_RECHECK)))) {
            Long read = client.calendarIntervalSeconds(connection, portal.getStoreId());
            // An answer without a window keeps the last one (never read: the default window).
            if (read != null) portal.setCalendarIntervalSeconds(read);
            else if (portal.getCalendarIntervalSeconds() == null) portal.setCalendarIntervalSeconds(DEFAULT_RELEASE_WINDOW.toSeconds());
            portal.setCalendarIntervalCheckedAt(now);
        }
        long seconds = portal.getCalendarIntervalSeconds();
        boolean off = seconds <= 0;
        if (off != portal.isRegularPickupsOff()) {
            portal.setRegularPickupsOff(off);
            activityLog.entry(portal, StorePortalActor.SYSTEM,
                    off ? StorePortalAction.FOODSHARING_REGULAR_PICKUPS_OFF : StorePortalAction.FOODSHARING_REGULAR_PICKUPS_ON).save();
            if (off && !baseline) differences.add(new StorePortalFoodsharingDifferenceEvent.Difference(
                    StorePortalFoodsharingDifferenceEvent.Kind.REGULAR_PICKUPS_OFF, null, null));
        }
        return seconds > 0 ? Duration.ofSeconds(seconds) : DEFAULT_RELEASE_WINDOW;
    }

    /**
     * When the portal next has work on Foodsharing: the moment a waiting pickup's date opens, a retry after a failure,
     * or else the daily check.
     */
    static Instant nextSyncAt(List<StorePortalPickup> pickups, Duration releaseWindow, Instant now, boolean pauseWeekly) {
        Instant next = now.plus(ROUTINE_CHECK);
        for (StorePortalPickup pickup : pickups) {
            if (!isOpen(pickup, now)) continue;
            // Weekly pickups held back while Foodsharing's differ or are off wait for the daily check, not their date.
            if (pauseWeekly && !pickup.isManuallyChanged() && pickup.getSyncStatus() == StorePortalSyncStatus.WAITING_FOR_RELEASE) continue;
            Instant candidate = switch (pickup.getSyncStatus()) {
                case WAITING_FOR_RELEASE -> pickup.getPickupDate().minus(releaseWindow);
                case FAILED, PENDING -> now.plus(RETRY_AFTER_FAILURE);
                default -> null;
            };
            if (candidate == null) continue;
            if (candidate.isBefore(now.plus(Duration.ofMinutes(1)))) candidate = now.plus(Duration.ofMinutes(1));
            if (candidate.isBefore(next)) next = candidate;
        }
        return next;
    }

    /** A pickup still needs work: its own or its Foodsharing date lies ahead. */
    private static boolean isOpen(StorePortalPickup pickup, Instant now) {
        return pickup.getPickupDate().isAfter(now)
                || (pickup.getFoodsharingDate() != null && pickup.getFoodsharingDate().isAfter(now))
                || (pickup.getScheduleDate() != null && pickup.getScheduleDate().isAfter(now));
    }

    private void syncPickup(StorePortal portal, FoodsharingAdminConnection connection, StorePortalPickup pickup,
                            Map<Instant, FoodsharingPickupApiClient.StorePickup> onFoodsharing, Instant releasedUntil, Instant now,
                            boolean pauseWeekly, VanishCheck vanishCheck,
                            List<StorePortalFoodsharingDifferenceEvent.Difference> differences) {
        long storeId = portal.getStoreId();
        if (!pickup.isRemoved() && pickup.getFoodsharingDate() != null && !pickup.getFoodsharingDate().isAfter(now)) {
            // The pickup on Foodsharing has taken place (after a small time change at its earlier time, while the
            // portal shows the new time): nothing is left to do, and nothing may be created at the new time. Only its
            // weekly pickup, if that moved to a later time, must still go.
            cancelWeeklyPickup(portal, connection, pickup, pickup.getFoodsharingDate(), onFoodsharing, now);
            return;
        }
        Instant source = currentFoodsharingDate(pickup, onFoodsharing);
        FoodsharingPickupApiClient.StorePickup existing = source == null ? null : onFoodsharing.get(source);
        pickup.setBookedSlots(existing == null ? 0 : existing.userIds().size());

        cancelWeeklyPickup(portal, connection, pickup, source, onFoodsharing, now);

        if (pickup.isRemoved()) {
            if (source != null && source.isAfter(now)) {
                cancel(portal, connection, source, null, existing, pickup.getNote(), removalMessage(portal, source, pickup.getNote()));
                onFoodsharing.remove(source);
                pickup.setFoodsharingDate(null);
                if (source.equals(pickup.getScheduleDate())) pickup.setScheduleCancelled(true);
            } else if (source == null) {
                // Not on Foodsharing (any more): nothing to cancel, and a pickup opened there later is new.
                pickup.setFoodsharingDate(null);
            }
            pickup.setBookedSlots(0);
            markSynced(pickup, null, now);
            return;
        }

        Instant wanted = pickup.getPickupDate();
        boolean heldWithWeeklyPlan = heldWithWeeklyPlan(pickup, pauseWeekly, vanishCheck.weeklyTimes());
        boolean removedThere = removedOnFoodsharing(pickup, source, releasedUntil, heldWithWeeklyPlan);
        if (pickup.getFoodsharingDifference() == StorePortalFoodsharingDifference.REMOVED_ON_FOODSHARING && !removedThere) {
            // Opened again on Foodsharing, moved by the store, outside the booking window now, or going with Foodsharing's
            // weekly plan: the mark goes. Not shown there, it no longer counts as shown.
            clearDifference(pickup);
            if (source == null) pickup.setFoodsharingDate(null);
        }
        if (removedThere) {
            // Foodsharing showed it and deleted it there: it is not opened again, but shown in red for the store to settle.
            if (pickup.getFoodsharingDifference() != StorePortalFoodsharingDifference.REMOVED_ON_FOODSHARING) {
                // Marked only when the next sync still misses it with a freshly read booking window, and not when every
                // pickup vanished at once (an empty answer from Foodsharing), unless that stays so for ALL_VANISHED_HOLD.
                // Until then it is held, not opened again.
                boolean seenBefore = pickup.getSyncStatus() == StorePortalSyncStatus.PENDING && VANISHED_MESSAGE.equals(pickup.getSyncMessage());
                if (!seenBefore || pickup.getFoodsharingDifferenceAt() == null) pickup.setFoodsharingDifferenceAt(now);
                boolean heldLongEnough = !vanishCheck.allVanished()
                        || !pickup.getFoodsharingDifferenceAt().isAfter(now.minus(ALL_VANISHED_HOLD));
                if (!seenBefore || !vanishCheck.windowFresh() || !heldLongEnough) {
                    pickup.setBookedSlots(0);
                    pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
                    pickup.setSyncMessage(VANISHED_MESSAGE);
                    return;
                }
                String by = lastActor(connection, storeId, LOG_SLOT_COUNT_CHANGED, wanted, now);
                pickup.setFoodsharingDifference(StorePortalFoodsharingDifference.REMOVED_ON_FOODSHARING);
                pickup.setFoodsharingDifferenceBy(by);
                pickup.setFoodsharingDifferenceAt(now);
                activityLog.entry(portal, StorePortalActor.SYSTEM, StorePortalAction.FOODSHARING_PICKUP_REMOVED).actorName(by)
                        .pickupDate(wanted).totalSlots(pickup.getTotalSlots()).save();
                differences.add(new StorePortalFoodsharingDifferenceEvent.Difference(
                        StorePortalFoodsharingDifferenceEvent.Kind.PICKUP_REMOVED, wanted, by));
            }
            pickup.setBookedSlots(0);
            markSynced(pickup, null, now);
            return;
        }
        if (!wanted.isAfter(now)) {
            if (source != null) pickup.setFoodsharingDate(source);
            markSynced(pickup, null, now);
            return;
        }
        if (source != null && source.equals(wanted)) {
            pickup.setFoodsharingDate(source);
            updateIfChanged(connection, storeId, pickup, existing, pickup.getDescription(), now);
            if (existing != null) {
                // Foodsavers told about another time hear that the pickup is back at its original time.
                tellTime(portal, connection, pickup, existing, source, source, true, timeRevertMessage(portal, source, pickup.getNote()));
            }
            return;
        }
        if (source != null && source.isAfter(now)) {
            List<String> signedIn = existing == null ? List.of() : existing.userIds();
            Duration shift = Duration.between(source, wanted).abs();
            if (!signedIn.isEmpty() && shift.compareTo(SMALL_TIME_CHANGE) < 0) {
                notifySmallTimeChange(portal, connection, pickup, source, existing, onFoodsharing);
                return;
            }
            cancel(portal, connection, source, wanted, existing, pickup.getNote(), moveMessage(portal, source, wanted, pickup.getNote()));
            // Gone for the rest of this sync too: no other pickup may take it as its own.
            onFoodsharing.remove(source);
            pickup.setFoodsharingDate(null);
            pickup.setBookedSlots(0);
            if (source.equals(pickup.getScheduleDate())) pickup.setScheduleCancelled(true);
        }
        if (heldWithWeeklyPlan && source == null) {
            // Foodsharing's weekly pickups differ or are switched off: a weekly pickup it does not show is not created.
            pickup.setSyncStatus(StorePortalSyncStatus.WAITING_FOR_RELEASE);
            pickup.setSyncMessage(portal.isRegularPickupsOff()
                    ? "Wöchentliche Abholungen sind auf Foodsharing ausgeschaltet."
                    : "Die wöchentlichen Abholungen auf Foodsharing weichen vom Portal ab.");
            return;
        }
        if (wanted.isAfter(releasedUntil)) {
            // Not shown on Foodsharing (any more), e.g. after its booking window got shorter: created again when it opens.
            if (source == null) pickup.setFoodsharingDate(null);
            pickup.setSyncStatus(StorePortalSyncStatus.WAITING_FOR_RELEASE);
            pickup.setSyncMessage(null);
            return;
        }
        client.editPickup(connection, storeId, wanted, pickup.getTotalSlots(), nullToEmpty(pickup.getDescription()));
        pickup.setFoodsharingDate(wanted);
        pickup.setNotifiedUserIds(null);
        markSynced(pickup, null, now);
    }

    /**
     * The pickup was shown on Foodsharing at its time and is gone there, though it lies within the booking window: it was
     * deleted on Foodsharing. Not for weekly pickups while Foodsharing's weekly pickups differ or are off (those go with
     * the weekly plan, which is its own difference), nor for a pickup the store moved (the sync moves it).
     */
    private static boolean removedOnFoodsharing(StorePortalPickup pickup, Instant source, Instant releasedUntil, boolean heldWithWeeklyPlan) {
        Instant shown = pickup.getFoodsharingDate();
        return source == null && shown != null && shown.equals(pickup.getPickupDate()) && !shown.isAfter(releasedUntil)
                && !heldWithWeeklyPlan;
    }

    /** Held as {@code PENDING} with this message while a pickup Foodsharing showed is missing there, until it is checked again. */
    static final String VANISHED_MESSAGE = "Auf Foodsharing nicht mehr gefunden. Das Portal prüft es nochmals, bevor es etwas tut.";

    /**
     * What the sync knows before it calls a pickup deleted on Foodsharing: whether the booking window was read in this
     * sync, whether every pickup Foodsharing showed within it vanished at once, and, while Foodsharing's weekly pickups
     * differ or are off, the weekday and time ({@code weekday|HH:mm}) of the weekly pickups it had before.
     */
    record VanishCheck(boolean windowFresh, boolean allVanished, Set<String> weeklyTimes) {}

    /**
     * Foodsharing's weekly pickups differ or are off, and this one goes with them: a weekly pickup of the portal, or a
     * pickup taken over from Foodsharing at the time of one of its former weekly pickups.
     */
    private static boolean heldWithWeeklyPlan(StorePortalPickup pickup, boolean pauseWeekly, Set<String> weeklyTimes) {
        if (!pauseWeekly) return false;
        if (!pickup.isManuallyChanged()) return true;
        return pickup.getScheduleDate() == null && weeklyTimes.contains(weeklyTime(pickup.getPickupDate()));
    }

    private static Set<String> weeklyTimes(String planText) {
        return parsePlanText(planText).stream()
                .map(slot -> slot.isoWeekday() + "|" + (slot.startTime().length() > 5 ? slot.startTime().substring(0, 5) : slot.startTime()))
                .collect(Collectors.toSet());
    }

    private static String weeklyTime(Instant date) {
        java.time.ZonedDateTime local = date.atZone(ZONE);
        return local.getDayOfWeek().getValue() + "|" + MESSAGE_TIME.format(date);
    }

    /** Two or more pickups Foodsharing showed within the booking window, and none of them is there any more. */
    private static boolean allShownVanished(List<StorePortalPickup> pickups, Map<Instant, FoodsharingPickupApiClient.StorePickup> onFoodsharing,
                                            Instant releasedUntil, Instant now) {
        long shown = 0;
        long vanished = 0;
        for (StorePortalPickup pickup : pickups) {
            Instant date = pickup.getFoodsharingDate();
            if (pickup.isRemoved() || date == null || !date.equals(pickup.getPickupDate()) || !date.isAfter(now) || date.isAfter(releasedUntil)
                    || pickup.getFoodsharingDifference() == StorePortalFoodsharingDifference.REMOVED_ON_FOODSHARING) continue;
            shown++;
            if (!onFoodsharing.containsKey(date)) vanished++;
        }
        return vanished >= 2 && vanished == shown;
    }

    /**
     * A regular pickup that is moved or removed, and is not the pickup on Foodsharing this row stands for: cancel it.
     * Not shown yet, it is cancelled ahead (nobody can be signed in). Shown, it is a regular pickup of a new weekly time
     * (the weekly plan changed after the store removed or moved this one), and anybody signed in is told.
     */
    private void cancelWeeklyPickup(StorePortal portal, FoodsharingAdminConnection connection, StorePortalPickup pickup, Instant source,
                                    Map<Instant, FoodsharingPickupApiClient.StorePickup> onFoodsharing, Instant now) {
        Instant schedule = pickup.getScheduleDate();
        boolean mustGo = schedule != null && !pickup.isScheduleCancelled() && schedule.isAfter(now) && !schedule.equals(source)
                && (pickup.isRemoved() || !schedule.equals(pickup.getPickupDate()));
        if (!mustGo) return;
        FoodsharingPickupApiClient.StorePickup atSchedule = onFoodsharing.remove(schedule);
        if (atSchedule == null) {
            client.editPickup(connection, portal.getStoreId(), schedule, 0, "");
        } else if (pickup.isRemoved()) {
            cancel(portal, connection, schedule, null, atSchedule, pickup.getNote(), removalMessage(portal, schedule, pickup.getNote()));
        } else {
            cancel(portal, connection, schedule, pickup.getPickupDate(), atSchedule, pickup.getNote(),
                    moveMessage(portal, schedule, pickup.getPickupDate(), pickup.getNote()));
        }
        pickup.setScheduleCancelled(true);
    }

    /** The date on Foodsharing that belongs to the pickup, if Foodsharing shows one. */
    private static Instant currentFoodsharingDate(StorePortalPickup pickup, Map<Instant, FoodsharingPickupApiClient.StorePickup> onFoodsharing) {
        if (pickup.getFoodsharingDate() != null) {
            // A pickup we created can only disappear if it was cancelled on Foodsharing itself.
            return onFoodsharing.containsKey(pickup.getFoodsharingDate()) ? pickup.getFoodsharingDate() : null;
        }
        if (pickup.getScheduleDate() != null && !pickup.isScheduleCancelled() && onFoodsharing.containsKey(pickup.getScheduleDate())) {
            return pickup.getScheduleDate();
        }
        // A removed pickup never claims a pickup at its time: that is a new one the store added there.
        if (!pickup.isRemoved() && onFoodsharing.containsKey(pickup.getPickupDate())) {
            return pickup.getPickupDate();
        }
        return null;
    }

    private void updateIfChanged(FoodsharingAdminConnection connection, long storeId, StorePortalPickup pickup,
                                 FoodsharingPickupApiClient.StorePickup existing, String description, Instant now) {
        int booked = existing == null ? 0 : existing.userIds().size();
        int slots = Math.max(pickup.getTotalSlots(), booked);
        String message = slots > pickup.getTotalSlots()
                ? "Es sind bereits " + booked + " Personen eingetragen; die Anzahl Plätze bleibt deshalb bei " + slots + "." : null;
        if (existing == null || existing.totalSlots() != slots || !nullToEmpty(existing.description()).equals(nullToEmpty(description))) {
            client.editPickup(connection, storeId, pickup.getFoodsharingDate(), slots, nullToEmpty(description));
        }
        markSynced(pickup, message, now);
    }

    /** Less than 2 hours: the pickup keeps its time on Foodsharing, gets a comment, and the foodsavers get a message. */
    private void notifySmallTimeChange(StorePortal portal, FoodsharingAdminConnection connection, StorePortalPickup pickup,
                                       Instant source, FoodsharingPickupApiClient.StorePickup existing,
                                       Map<Instant, FoodsharingPickupApiClient.StorePickup> onFoodsharing) {
        Instant wanted = pickup.getPickupDate();
        pickup.setFoodsharingDate(source);
        String comment = timeChangeComment(source, wanted, pickup.getDescription());
        updateIfChanged(connection, portal.getStoreId(), pickup, existing, comment, Instant.now());
        tellTime(portal, connection, pickup, existing, source, wanted, false, timeChangeMessage(portal, source, wanted, pickup.getNote()));
        pickup.setSyncStatus(StorePortalSyncStatus.TIME_CHANGE_NOTIFIED);
        pickup.setSyncMessage(null);
        // When the weekly time changed, Foodsharing's regular pickups now open one at the new time too: the pickup at
        // the old time stands for it, so an empty one is cancelled, else it would be a second pickup that day.
        FoodsharingPickupApiClient.StorePickup atNewTime = onFoodsharing.get(wanted);
        if (atNewTime != null) {
            if (atNewTime.userIds().isEmpty()) {
                client.editPickup(connection, portal.getStoreId(), wanted, 0, "");
                onFoodsharing.remove(wanted);
            } else {
                pickup.setSyncMessage("Auf Foodsharing gibt es zur neuen Zeit eine zweite Abholung mit Eintragungen. Bitte prüfen.");
            }
        }
    }

    /**
     * Sends {@code message} to the signed-in foodsavers who were not yet told {@code time}, and records each right after
     * its message, so a failure halfway never repeats a message. With {@code onlyToldOthers}, only foodsavers who were
     * told another time get it (moving back to the original time).
     */
    private void tellTime(StorePortal portal, FoodsharingAdminConnection connection, StorePortalPickup pickup,
                          FoodsharingPickupApiClient.StorePickup existing, Instant source, Instant time, boolean onlyToldOthers, String message) {
        Map<String, Long> told = toldTimes(pickup.getNotifiedUserIds());
        long epoch = time.getEpochSecond();
        int sent = 0;
        try {
            for (String userId : existing.userIds()) {
                Long toldTime = told.get(userId);
                if (toldTime != null && toldTime == epoch) continue;
                if (onlyToldOthers && toldTime == null) continue;
                client.sendUserMessage(connection, userId, message);
                told.put(userId, epoch);
                pickup.setNotifiedUserIds(formatToldTimes(told));
                sent++;
            }
        } finally {
            if (sent > 0) {
                activityLog.entry(portal, StorePortalActor.SYSTEM, StorePortalAction.FOODSAVERS_NOTIFIED)
                        .pickupDate(source).newPickupDate(time).affectedCount(sent).reason(pickup.getNote()).save();
            }
        }
    }

    /** Foodsaver id → the pickup time (epoch seconds) they were told; stored as {@code id:epoch,…}. */
    static Map<String, Long> toldTimes(String value) {
        Map<String, Long> told = new java.util.LinkedHashMap<>();
        for (String entry : splitIds(value)) {
            int colon = entry.indexOf(':');
            if (colon < 0) {
                told.put(entry, null);
            } else {
                try {
                    told.put(entry.substring(0, colon), Long.parseLong(entry.substring(colon + 1)));
                } catch (NumberFormatException exception) {
                    told.put(entry.substring(0, colon), null);
                }
            }
        }
        return told;
    }

    static String formatToldTimes(Map<String, Long> told) {
        return told.entrySet().stream()
                .map(entry -> entry.getValue() == null ? entry.getKey() : entry.getKey() + ":" + entry.getValue())
                .collect(Collectors.joining(","));
    }

    /** Signs everybody out of the pickup with the message, then cancels it (0 slots). */
    private void cancel(StorePortal portal, FoodsharingAdminConnection connection, Instant date, Instant newDate,
                        FoodsharingPickupApiClient.StorePickup existing, String reason, String message) {
        if (existing != null && !existing.userIds().isEmpty()) {
            for (String userId : existing.userIds()) {
                client.decline(connection, portal.getStoreId(), date, userId, message);
            }
            activityLog.entry(portal, StorePortalActor.SYSTEM, StorePortalAction.FOODSAVERS_SIGNED_OUT)
                    .pickupDate(date).newPickupDate(newDate).affectedCount(existing.userIds().size()).reason(reason).save();
        }
        client.editPickup(connection, portal.getStoreId(), date, 0, "");
    }

    /**
     * Pickups on Foodsharing that no row stands for (e.g. added on Foodsharing itself) become rows, so the portal shows
     * the real calendar.
     */
    private void adoptUnknownFoodsharingPickups(StorePortal portal, FoodsharingAdminConnection connection, List<StorePortalPickup> pickups,
                                                Map<Instant, FoodsharingPickupApiClient.StorePickup> onFoodsharing, Instant now,
                                                boolean flag, List<StorePortalFoodsharingDifferenceEvent.Difference> differences) {
        Set<Instant> claimed = new HashSet<>();
        for (StorePortalPickup pickup : pickups) {
            if (pickup.getFoodsharingDate() != null) claimed.add(pickup.getFoodsharingDate());
            if (pickup.isRemoved() && !pickup.isManuallyChanged()) {
                // Removed by the weekly plan: a pickup opened at its time on Foodsharing is a new one added there.
                if (pickup.getScheduleDate() != null && !pickup.isScheduleCancelled()) claimed.add(pickup.getScheduleDate());
                continue;
            }
            // A pickup the store deleted claims its time: opened again on Foodsharing, it is shown as reopened.
            if (pickup.getScheduleDate() != null) claimed.add(pickup.getScheduleDate());
            claimed.add(pickup.getPickupDate());
        }
        for (FoodsharingPickupApiClient.StorePickup foodsharingPickup : onFoodsharing.values()) {
            if (claimed.contains(foodsharingPickup.date()) || !foodsharingPickup.date().isAfter(now) || foodsharingPickup.totalSlots() <= 0) continue;
            StorePortalPickup pickup = new StorePortalPickup();
            pickup.setPortal(portal);
            pickup.setPickupDate(foodsharingPickup.date());
            pickup.setFoodsharingDate(foodsharingPickup.date());
            pickup.setTotalSlots(foodsharingPickup.totalSlots());
            pickup.setDescription(truncate(foodsharingPickup.description(), MAX_DESCRIPTION_LENGTH));
            pickup.setBookedSlots(foodsharingPickup.userIds().size());
            pickup.setManuallyChanged(true);
            pickup.setSyncStatus(StorePortalSyncStatus.SYNCED);
            pickup.setSyncedAt(now);
            if (flag) {
                String by = lastActor(connection, portal.getStoreId(), LOG_SLOT_COUNT_CHANGED, foodsharingPickup.date(), now);
                pickup.setFoodsharingDifference(StorePortalFoodsharingDifference.ADDED_ON_FOODSHARING);
                pickup.setFoodsharingDifferenceBy(by);
                pickup.setFoodsharingDifferenceAt(now);
                activityLog.entry(portal, StorePortalActor.SYSTEM, StorePortalAction.FOODSHARING_PICKUP_ADDED).actorName(by)
                        .pickupDate(foodsharingPickup.date()).totalSlots(foodsharingPickup.totalSlots()).save();
                differences.add(new StorePortalFoodsharingDifferenceEvent.Difference(
                        StorePortalFoodsharingDifferenceEvent.Kind.PICKUP_ADDED, foodsharingPickup.date(), by));
            }
            pickups.add(pickupRepository.save(pickup));
        }
        pickups.sort(Comparator.comparing(StorePortalPickup::getPickupDate));
    }

    /**
     * A pickup the store deleted (and the sync cancelled on Foodsharing) that Foodsharing shows again: it was opened
     * again there. It is shown in red with what Foodsharing has, until the store cancels it again or restores it; the
     * mark goes when Foodsharing no longer shows it.
     */
    private void checkReopenedPickups(StorePortal portal, FoodsharingAdminConnection connection, List<StorePortalPickup> pickups,
                                      Map<Instant, FoodsharingPickupApiClient.StorePickup> onFoodsharing, Instant now,
                                      List<StorePortalFoodsharingDifferenceEvent.Difference> differences) {
        for (StorePortalPickup pickup : pickups) {
            if (!pickup.isRemoved() || !pickup.isManuallyChanged()) continue;
            boolean cancelled = pickup.getFoodsharingDate() == null && (pickup.getScheduleDate() == null || pickup.isScheduleCancelled());
            if (!cancelled) continue;
            Instant open = java.util.stream.Stream.of(pickup.getPickupDate(), pickup.getScheduleDate()).filter(Objects::nonNull)
                    .filter(date -> date.isAfter(now) && onFoodsharing.containsKey(date) && pickups.stream().noneMatch(other -> other != pickup
                            && !other.isRemoved() && (date.equals(other.getPickupDate()) || date.equals(other.getFoodsharingDate()))))
                    .findFirst().orElse(null);
            if (open == null) {
                if (pickup.getFoodsharingDifference() == StorePortalFoodsharingDifference.REOPENED_ON_FOODSHARING) clearDifference(pickup);
                continue;
            }
            FoodsharingPickupApiClient.StorePickup shown = onFoodsharing.get(open);
            pickup.setBookedSlots(shown.userIds().size());
            pickup.setTotalSlots(shown.totalSlots());
            pickup.setDescription(truncate(shown.description(), MAX_DESCRIPTION_LENGTH));
            if (pickup.getFoodsharingDifference() == StorePortalFoodsharingDifference.REOPENED_ON_FOODSHARING && open.equals(pickup.getPickupDate())) continue;
            String by = lastActor(connection, portal.getStoreId(), LOG_SLOT_COUNT_CHANGED, open, now);
            pickup.setPickupDate(open);
            pickup.setFoodsharingDifference(StorePortalFoodsharingDifference.REOPENED_ON_FOODSHARING);
            pickup.setFoodsharingDifferenceBy(by);
            pickup.setFoodsharingDifferenceAt(now);
            activityLog.entry(portal, StorePortalActor.SYSTEM, StorePortalAction.FOODSHARING_PICKUP_REOPENED).actorName(by)
                    .pickupDate(open).totalSlots(shown.totalSlots()).affectedCount(shown.userIds().size()).save();
            differences.add(new StorePortalFoodsharingDifferenceEvent.Difference(
                    StorePortalFoodsharingDifferenceEvent.Kind.PICKUP_REOPENED, open, by));
        }
    }

    static void clearDifference(StorePortalPickup pickup) {
        pickup.setFoodsharingDifference(null);
        pickup.setFoodsharingDifferenceBy(null);
        pickup.setFoodsharingDifferenceAt(null);
    }

    /** Who last did {@code actionType} (at the pickup {@code date}, or any when null) by Foodsharing's store log; null if unknown. */
    private String lastActor(FoodsharingAdminConnection connection, long storeId, int actionType, Instant date, Instant now) {
        try {
            List<FoodsharingPickupModels.StoreLogEntry> entries = date == null
                    ? client.storeLogAll(connection, storeId, now.minus(Duration.ofDays(7)), now.plus(Duration.ofHours(1)), actionType)
                    : client.storeLog(connection, storeId, now.minus(Duration.ofDays(30)), now.plus(Duration.ofHours(1)), actionType);
            return entries.stream().filter(entry -> date == null || date.equals(entry.dateReference()))
                    .max(Comparator.comparing(FoodsharingPickupModels.StoreLogEntry::performedAt))
                    .map(entry -> emptyToNull(entry.actorName())).orElse(null);
        } catch (RuntimeException exception) {
            log.debug("Store log of store {} could not be read: {}", storeId, exception.getMessage());
            return null;
        }
    }

    // ---------------------------------------------------------------- weekly pickups changed on Foodsharing

    /** Weekly pickups as one comparable text: a line per pickup ({@code weekday|HH:mm|slots|description}), sorted. */
    static String planText(List<FoodsharingPickupApiClient.RegularPickupSlot> slots) {
        return slots.stream()
                .map(slot -> slot.isoWeekday() + "|" + slot.startTime() + "|" + slot.totalSlots() + "|" + oneLine(slot.description()))
                .sorted().collect(Collectors.joining("\n"));
    }

    static List<FoodsharingPickupApiClient.RegularPickupSlot> parsePlanText(String text) {
        List<FoodsharingPickupApiClient.RegularPickupSlot> result = new ArrayList<>();
        if (text == null || text.isBlank()) return result;
        for (String line : text.split("\n")) {
            String[] parts = line.split("\\|", 4);
            if (parts.length < 3) continue;
            result.add(new FoodsharingPickupApiClient.RegularPickupSlot(Integer.parseInt(parts[0]), parts[1], Integer.parseInt(parts[2]),
                    parts.length > 3 ? emptyToNull(parts[3]) : null));
        }
        return result;
    }

    private static String oneLine(String text) {
        String value = emptyToNull(text);
        return value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').replace('|', '/').trim();
    }

    /**
     * Compares Foodsharing's weekly pickups with the portal's. Changed there and different from the portal: kept as a
     * difference (shown until the store decides). The first look after the update only records what Foodsharing has.
     * Returns whether they differ (as shown).
     */
    private boolean checkWeeklyPlan(StorePortal portal, FoodsharingAdminConnection connection, Instant now,
                                    List<StorePortalFoodsharingDifferenceEvent.Difference> differences) {
        String onFoodsharing = planText(client.regularPickups(connection, portal.getStoreId()));
        String seen = portal.getFoodsharingWeeklyPlanSeen();
        portal.setFoodsharingWeeklyPlanSeen(onFoodsharing);
        if (onFoodsharing.equals(planText(currentSlots(portal)))) {
            clearPlanDifference(portal);
            return false;
        }
        if (seen == null) return false;
        if (onFoodsharing.equals(seen)) return portal.getFoodsharingWeeklyPlan() != null;
        String by = lastActor(connection, portal.getStoreId(), LOG_REGULAR_PICKUPS_CHANGED, null, now);
        portal.setFoodsharingWeeklyPlan(onFoodsharing);
        portal.setFoodsharingWeeklyPlanBy(by);
        portal.setFoodsharingWeeklyPlanAt(now);
        activityLog.entry(portal, StorePortalActor.SYSTEM, StorePortalAction.FOODSHARING_WEEKLY_PLAN_CHANGED).actorName(by)
                .details(describePlan(parsePlanText(onFoodsharing))).save();
        differences.add(new StorePortalFoodsharingDifferenceEvent.Difference(
                StorePortalFoodsharingDifferenceEvent.Kind.WEEKLY_PLAN_CHANGED, null, by));
        return true;
    }

    static void clearPlanDifference(StorePortal portal) {
        portal.setFoodsharingWeeklyPlan(null);
        portal.setFoodsharingWeeklyPlanBy(null);
        portal.setFoodsharingWeeklyPlanAt(null);
    }

    private static final String[] WEEKDAYS = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};

    static String describePlan(List<FoodsharingPickupApiClient.RegularPickupSlot> slots) {
        if (slots.isEmpty()) return "Keine wöchentlichen Abholungen";
        return slots.stream().sorted(Comparator.comparing(FoodsharingPickupApiClient.RegularPickupSlot::isoWeekday)
                        .thenComparing(FoodsharingPickupApiClient.RegularPickupSlot::startTime))
                .map(slot -> WEEKDAYS[Math.floorMod(slot.isoWeekday() - 1, 7)] + " " + slot.startTime() + " (" + slot.totalSlots() + ")")
                .collect(Collectors.joining(", "));
    }

    /**
     * Replaces the weekly slots: on Foodsharing first (so a refusal changes nothing), then in the calendar. Pickups that
     * Foodsharing already shows become manual pickups before, so their sign-ups survive the change; the sync then moves
     * or cancels them like any other change.
     */
    public void replaceWeeklySlots(StorePortal portal, List<FoodsharingPickupApiClient.RegularPickupSlot> slots) {
        FoodsharingAdminConnection connection = requireConnection(portal);
        // A planned weekly plan stays: its days are first set back to the current plan, then planned again on the new one.
        PlannedPlan planned = plannedPlan(portal);
        if (planned != null) applyPlan(portal, planned.from(), currentSlots(portal), null);
        List<StorePortalPickup> pickups = pickupRepository.findAllByPortalAndPickupDateAfterOrderByPickupDateAsc(portal, Instant.now().minus(Duration.ofDays(1)));
        Instant now = Instant.now();
        String onFoodsharing = planText(client.regularPickups(connection, portal.getStoreId()));
        // Foodsharing has these weekly pickups already (taken over from there, or a save whose database part failed):
        // they are not sent again, so the whole store team gets no notification. Unchanged in the portal too: nothing to do.
        boolean sameOnFoodsharing = onFoodsharing.equals(planText(slots));
        if (!sameOnFoodsharing || !planText(currentSlots(portal)).equals(planText(slots))) {
            for (FoodsharingPickupApiClient.StorePickup shown : client.storePickups(connection, portal.getStoreId())) {
                if (!shown.date().isAfter(now) || shown.totalSlots() <= 0) continue;
                // Only pickups of the portal, or with sign-ups, are kept as they are; others of weekly pickups changed on
                // Foodsharing go with them.
                boolean ours = pickups.stream().anyMatch(pickup -> shown.date().equals(pickup.getFoodsharingDate())
                        || shown.date().equals(pickup.getScheduleDate()) || shown.date().equals(pickup.getPickupDate()));
                if (!ours && shown.userIds().isEmpty()) continue;
                client.editPickup(connection, portal.getStoreId(), shown.date(), shown.totalSlots(), nullToEmpty(shown.description()));
                pickups.stream()
                        .filter(pickup -> pickup.getFoodsharingDate() == null && shown.date().equals(pickup.getScheduleDate()) && !pickup.isScheduleCancelled())
                        .forEach(pickup -> pickup.setFoodsharingDate(shown.date()));
            }
            // A regular pickup that is removed or moved but not cancelled yet (the sync had not run): cancel it now. Else
            // it counts as gone below, and new weekly slots at the same time would bring it back on Foodsharing.
            for (StorePortalPickup pickup : pickups) {
                if (pickup.getFoodsharingDate() == null && pickup.getScheduleDate() != null && !pickup.isScheduleCancelled()
                        && pickup.getScheduleDate().isAfter(now)
                        && (pickup.isRemoved() || !pickup.getScheduleDate().equals(pickup.getPickupDate()))) {
                    client.editPickup(connection, portal.getStoreId(), pickup.getScheduleDate(), 0, "");
                    pickup.setScheduleCancelled(true);
                }
            }
            if (!sameOnFoodsharing) {
                client.replaceRegularPickups(connection, portal.getStoreId(), slots);
                // As Foodsharing keeps them, so a change it makes on saving is not taken for a change made there.
                onFoodsharing = planText(client.regularPickups(connection, portal.getStoreId()));
            }
            // Regular pickups of the old weekly slots that are not shown yet no longer exist on Foodsharing.
            pickups.stream().filter(pickup -> pickup.getFoodsharingDate() == null).forEach(pickup -> pickup.setScheduleCancelled(true));
        }
        // Foodsharing and the portal agree again.
        portal.setFoodsharingWeeklyPlanSeen(onFoodsharing);
        clearPlanDifference(portal);

        List<FoodsharingPickupApiClient.RegularPickupSlot> oldSlots = currentSlots(portal);
        weeklySlotRepository.deleteAllByPortalAndValidFromIsNull(portal);
        weeklySlotRepository.flush();
        for (FoodsharingPickupApiClient.RegularPickupSlot slot : slots) {
            StorePortalWeeklySlot weeklySlot = new StorePortalWeeklySlot();
            weeklySlot.setPortal(portal);
            weeklySlot.setWeekday(slot.isoWeekday());
            weeklySlot.setStartTime(slot.startTime());
            weeklySlot.setTotalSlots(slot.totalSlots());
            weeklySlot.setDescription(emptyToNull(slot.description()));
            weeklySlotRepository.save(weeklySlot);
        }
        regenerate(portal, pickups, oldSlots, slots);
        if (planned != null) {
            pickupRepository.flush();
            applyPlan(portal, planned.from(), slots, planned);
        }
    }

    // ---------------------------------------------------------------- planned weekly plan

    /** A weekly plan that replaces the current one from {@code from} on (Swiss time). */
    public record PlannedPlan(LocalDate from, List<FoodsharingPickupApiClient.RegularPickupSlot> slots) {}

    public List<FoodsharingPickupApiClient.RegularPickupSlot> currentSlots(StorePortal portal) {
        return toRegular(weeklySlotRepository.findAllByPortalAndValidFromIsNullOrderByWeekdayAscStartTimeAsc(portal));
    }

    /** The planned weekly plan, or null. */
    public PlannedPlan plannedPlan(StorePortal portal) {
        if (portal.getPlannedWeeklySlotsFrom() == null) return null;
        return new PlannedPlan(portal.getPlannedWeeklySlotsFrom(),
                toRegular(weeklySlotRepository.findAllByPortalAndValidFromIsNotNullOrderByWeekdayAscStartTimeAsc(portal)));
    }

    private static List<FoodsharingPickupApiClient.RegularPickupSlot> toRegular(List<StorePortalWeeklySlot> slots) {
        return slots.stream()
                .map(slot -> new FoodsharingPickupApiClient.RegularPickupSlot(slot.getWeekday(), slot.getStartTime(), slot.getTotalSlots(), slot.getDescription()))
                .toList();
    }

    /**
     * Plans a weekly plan from {@code from} on (after today): Foodsharing keeps the current regular pickups until then,
     * and from that day on the calendar follows the new plan. Replaces a plan planned before.
     */
    public void planWeeklySlots(StorePortal portal, LocalDate from, List<FoodsharingPickupApiClient.RegularPickupSlot> slots) {
        List<FoodsharingPickupApiClient.RegularPickupSlot> current = currentSlots(portal);
        discardPlannedPlan(portal, current);
        for (FoodsharingPickupApiClient.RegularPickupSlot slot : slots) {
            StorePortalWeeklySlot weeklySlot = new StorePortalWeeklySlot();
            weeklySlot.setPortal(portal);
            weeklySlot.setWeekday(slot.isoWeekday());
            weeklySlot.setStartTime(slot.startTime());
            weeklySlot.setTotalSlots(slot.totalSlots());
            weeklySlot.setDescription(emptyToNull(slot.description()));
            weeklySlot.setValidFrom(from);
            weeklySlotRepository.save(weeklySlot);
        }
        weeklySlotRepository.flush();
        portal.setPlannedWeeklySlotsFrom(from);
        applyPlan(portal, from, current, new PlannedPlan(from, slots));
    }

    /** Drops the planned weekly plan: its days follow the current plan again. Returns false if there was none. */
    public boolean discardPlannedPlan(StorePortal portal) {
        return discardPlannedPlan(portal, currentSlots(portal));
    }

    private boolean discardPlannedPlan(StorePortal portal, List<FoodsharingPickupApiClient.RegularPickupSlot> current) {
        PlannedPlan planned = plannedPlan(portal);
        if (planned == null) return false;
        applyPlan(portal, planned.from(), current, null);
        weeklySlotRepository.deleteAllByPortalAndValidFromIsNotNull(portal);
        weeklySlotRepository.flush();
        portal.setPlannedWeeklySlotsFrom(null);
        return true;
    }

    /** Its first day has come: the planned plan becomes the current one and Foodsharing's regular pickups. */
    private void switchToPlannedPlan(StorePortal portal, PlannedPlan planned) {
        weeklySlotRepository.deleteAllByPortalAndValidFromIsNotNull(portal);
        weeklySlotRepository.flush();
        portal.setPlannedWeeklySlotsFrom(null);
        replaceWeeklySlots(portal, planned.slots());
        pickupRepository.flush();
        activityLog.entry(portal, StorePortalActor.SYSTEM, StorePortalAction.WEEKLY_PLAN_APPLIED)
                .details(PLAN_DAY.format(planned.from())).save();
        log.info("Store portal {}: planned weekly plan from {} is now the regular one", portal.getId(), planned.from());
    }

    /** The pickups of one day: the weekly pickup they came from ({@code scheduleDate}, null if new) and what they become. */
    record Target(Instant scheduleDate, Instant pickupDate, int totalSlots, String description, boolean removed) {}

    /**
     * What the current weekly pickups of {@code day} become. Before the planned plan's first day (or without one) they
     * stay; from then on each is moved to a pickup of the planned plan (same time first, then in order) or removed, and
     * pickups the planned plan has in addition are new. When the day has fewer pickups than before, the weekly pickups
     * in {@code removedFirst} (deleted by the store on that day) are the ones that go, so the others keep a pickup.
     */
    static List<Target> targets(LocalDate day, List<FoodsharingPickupApiClient.RegularPickupSlot> current, PlannedPlan planned,
                                Set<Instant> removedFirst) {
        List<Occurrence> old = occurrences(current, day, day);
        List<Target> result = new ArrayList<>();
        if (planned == null || day.isBefore(planned.from())) {
            old.forEach(o -> result.add(new Target(o.date(), o.date(), o.totalSlots(), o.description(), false)));
            return result;
        }
        List<Occurrence> wanted = new ArrayList<>(occurrences(planned.slots(), day, day));
        List<Occurrence> left = new ArrayList<>();
        for (Occurrence o : old) {
            Occurrence same = wanted.stream().filter(w -> w.date().equals(o.date())).findFirst().orElse(null);
            if (same == null) {
                left.add(o);
            } else {
                wanted.remove(same);
                result.add(new Target(o.date(), same.date(), same.totalSlots(), same.description(), false));
            }
        }
        for (java.util.Iterator<Occurrence> it = left.iterator(); it.hasNext() && left.size() > wanted.size(); ) {
            Occurrence o = it.next();
            if (removedFirst.contains(o.date())) {
                it.remove();
                result.add(new Target(o.date(), o.date(), o.totalSlots(), o.description(), true));
            }
        }
        for (int i = 0; i < Math.max(left.size(), wanted.size()); i++) {
            if (i < left.size() && i < wanted.size()) {
                Occurrence w = wanted.get(i);
                result.add(new Target(left.get(i).date(), w.date(), w.totalSlots(), w.description(), false));
            } else if (i < left.size()) {
                Occurrence o = left.get(i);
                result.add(new Target(o.date(), o.date(), o.totalSlots(), o.description(), true));
            } else {
                Occurrence w = wanted.get(i);
                result.add(new Target(null, w.date(), w.totalSlots(), w.description(), false));
            }
        }
        return result;
    }

    /**
     * Sets the generated pickups (not changed by hand) from {@code from} to the end of the calendar to what the weekly
     * plan gives: {@code planned} from its first day on, else the current plan. Pickups changed by hand stay.
     */
    private void applyPlan(StorePortal portal, LocalDate from, List<FoodsharingPickupApiClient.RegularPickupSlot> current, PlannedPlan planned) {
        LocalDate until = portal.getGeneratedUntil();
        if (until == null) return;
        Instant now = Instant.now();
        LocalDate first = from.isAfter(LocalDate.now(ZONE)) ? from : LocalDate.now(ZONE);
        String note = planned == null ? null : planNote(planned.from());
        List<StorePortalPickup> pickups = pickupRepository.findAllByPortalAndPickupDateAfterOrderByPickupDateAsc(portal, now.minus(Duration.ofDays(1)));
        Set<Instant> kept = pickups.stream().filter(StorePortalPickup::isManuallyChanged)
                .flatMap(p -> java.util.stream.Stream.of(p.getScheduleDate(), p.getPickupDate())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Instant> removedByStore = removedByStore(pickups);
        Map<LocalDate, List<StorePortalPickup>> generatedByDay = pickups.stream()
                .filter(p -> !p.isManuallyChanged() && anchor(p).isAfter(now))
                .filter(p -> !anchor(p).atZone(ZONE).toLocalDate().isBefore(first))
                .collect(Collectors.groupingBy(p -> anchor(p).atZone(ZONE).toLocalDate()));
        for (LocalDate day = first; !day.isAfter(until); day = day.plusDays(1)) {
            List<StorePortalPickup> rows = generatedByDay.getOrDefault(day, List.of());
            Map<Instant, StorePortalPickup> bySchedule = new HashMap<>();
            java.util.ArrayDeque<StorePortalPickup> added = new java.util.ArrayDeque<>();
            rows.stream().sorted(Comparator.comparing(StorePortalPickup::getPickupDate)).forEach(row -> {
                if (row.getScheduleDate() != null && !bySchedule.containsKey(row.getScheduleDate())) bySchedule.put(row.getScheduleDate(), row);
                else added.add(row);
            });
            for (Target target : targets(day, current, planned, removedByStore)) {
                if (!target.pickupDate().isAfter(now) && (target.scheduleDate() == null || !target.scheduleDate().isAfter(now))) continue;
                StorePortalPickup row;
                if (target.scheduleDate() != null) {
                    row = bySchedule.remove(target.scheduleDate());
                    if (row == null && (kept.contains(target.scheduleDate()) || kept.contains(target.pickupDate()))) continue;
                } else {
                    if (kept.contains(target.pickupDate())) continue;
                    row = added.poll();
                }
                applyTarget(portal, row, target, note);
            }
            bySchedule.values().forEach(row -> retire(row, note));
            added.forEach(row -> retire(row, note));
        }
        pickupRepository.flush();
    }

    private static Instant anchor(StorePortalPickup pickup) {
        return pickup.getScheduleDate() != null ? pickup.getScheduleDate() : pickup.getPickupDate();
    }

    private void applyTarget(StorePortal portal, StorePortalPickup row, Target target, String note) {
        boolean differs = target.removed() || target.scheduleDate() == null || !target.scheduleDate().equals(target.pickupDate());
        String wantedNote = differs ? note : null;
        if (row == null) {
            row = new StorePortalPickup();
            row.setPortal(portal);
            row.setScheduleDate(target.scheduleDate());
            row.setSyncStatus(StorePortalSyncStatus.PENDING);
        } else if (!target.pickupDate().equals(row.getPickupDate()) || row.getTotalSlots() != target.totalSlots()
                || !nullToEmpty(row.getDescription()).equals(nullToEmpty(target.description())) || row.isRemoved() != target.removed()) {
            row.setSyncStatus(StorePortalSyncStatus.PENDING);
        }
        row.setPickupDate(target.pickupDate());
        row.setTotalSlots(target.totalSlots());
        row.setDescription(target.description());
        row.setRemoved(target.removed());
        row.setNote(wantedNote);
        pickupRepository.save(row);
    }

    /** A generated pickup the weekly plan no longer has: gone if Foodsharing never had it, else removed. */
    private void retire(StorePortalPickup row, String note) {
        if (row.getFoodsharingDate() == null && (row.getScheduleDate() == null || row.isScheduleCancelled())) {
            pickupRepository.delete(row);
        } else if (!row.isRemoved()) {
            row.setRemoved(true);
            row.setNote(note);
            row.setSyncStatus(StorePortalSyncStatus.PENDING);
        }
    }

    private static final DateTimeFormatter PLAN_DAY = DateTimeFormatter.ofPattern("d.M.yyyy", Locale.GERMAN);

    static String planNote(LocalDate from) {
        return "Neuer Wochenplan ab " + PLAN_DAY.format(from);
    }

    /**
     * Applies new weekly slots to the calendar, day by day. Each weekly pickup of the old slots becomes one of the new
     * slots (same time first, then in order) or goes, like a planned plan does ({@link #targets}):
     * <ul>
     *   <li>a generated pickup moves with it (and its sign-ups);</li>
     *   <li>a pickup the store removed or changed by hand stands for it and takes its new time, so a deleted pickup
     *       stays deleted and a changed one gets no second pickup next to it;</li>
     *   <li>slots the new plan has in addition get a new pickup.</li>
     * </ul>
     */
    private void regenerate(StorePortal portal, List<StorePortalPickup> pickups,
                            List<FoodsharingPickupApiClient.RegularPickupSlot> oldSlots,
                            List<FoodsharingPickupApiClient.RegularPickupSlot> slots) {
        Instant now = Instant.now();
        LocalDate today = LocalDate.now(ZONE);
        LocalDate until = portal.getGeneratedUntil() == null ? today.plusWeeks(CALENDAR_WEEKS) : portal.getGeneratedUntil();
        List<StorePortalPickup> all = new ArrayList<>(pickups);
        Set<Instant> removedByStore = removedByStore(pickups);
        for (LocalDate day = today; !day.isAfter(until); day = day.plusDays(1)) {
            LocalDate thisDay = day;
            // Also earlier today: a pickup removed at 10:00 still stands for its weekly pickup moved to 11:00.
            Map<Instant, List<StorePortalPickup>> hand = all.stream()
                    .filter(p -> p.isManuallyChanged() && p.getScheduleDate() != null && p.getScheduleDate().atZone(ZONE).toLocalDate().equals(thisDay))
                    .collect(Collectors.groupingBy(StorePortalPickup::getScheduleDate));
            Map<Instant, List<StorePortalPickup>> generated = all.stream()
                    .filter(p -> !p.isManuallyChanged() && !p.isRemoved() && p.getPickupDate().isAfter(now)
                            && p.getPickupDate().atZone(ZONE).toLocalDate().equals(thisDay))
                    .collect(Collectors.groupingBy(StorePortalPickup::getPickupDate, java.util.LinkedHashMap::new, Collectors.toList()));
            List<Target> toCreate = new ArrayList<>();
            for (Target target : targets(day, oldSlots, new PlannedPlan(day, slots), removedByStore)) {
                if (target.scheduleDate() == null) {
                    if (target.pickupDate().isAfter(now)) toCreate.add(target);
                    continue;
                }
                List<StorePortalPickup> handRows = hand.getOrDefault(target.scheduleDate(), List.of());
                List<StorePortalPickup> generatedRows = new ArrayList<>(generated.getOrDefault(target.scheduleDate(), List.of()));
                generated.remove(target.scheduleDate());
                if (target.removed() || !target.pickupDate().isAfter(now)) {
                    generatedRows.forEach(row -> retire(row, null));
                    continue;
                }
                handRows.forEach(row -> repoint(row, target.pickupDate(), all));
                if (!handRows.isEmpty()) {
                    generatedRows.forEach(row -> retire(row, null));
                } else if (!generatedRows.isEmpty()) {
                    updateGenerated(generatedRows.get(0), target);
                    generatedRows.subList(1, generatedRows.size()).forEach(row -> retire(row, null));
                } else {
                    toCreate.add(target);
                }
            }
            // Generated pickups at a time no old slot had: they take the new pickups left, else they go.
            java.util.Iterator<Target> open = toCreate.iterator();
            for (StorePortalPickup row : generated.values().stream().flatMap(List::stream).sorted(Comparator.comparing(StorePortalPickup::getPickupDate)).toList()) {
                Target target = nextFree(open, all);
                if (target == null) {
                    retire(row, null);
                } else {
                    updateGenerated(row, target);
                }
            }
            for (Target target = nextFree(open, all); target != null; target = nextFree(open, all)) {
                all.add(newOrRevivedPickup(portal, target, all));
            }
        }
        portal.setGeneratedUntil(until);
    }

    /** The weekly pickups the store deleted on their day. */
    private static Set<Instant> removedByStore(List<StorePortalPickup> pickups) {
        return pickups.stream().filter(p -> p.isRemoved() && p.isManuallyChanged() && p.getScheduleDate() != null)
                .map(StorePortalPickup::getScheduleDate).collect(Collectors.toSet());
    }

    /** The next new pickup whose time the store does not keep otherwise. */
    private static Target nextFree(java.util.Iterator<Target> open, List<StorePortalPickup> all) {
        while (open.hasNext()) {
            Target target = open.next();
            if (!keptByStore(target.pickupDate(), all, null)) return target;
        }
        return null;
    }

    /**
     * The store keeps {@code time} otherwise: it has a pickup there, a removed or changed weekly pickup stands for it,
     * or a removed pickup there is not cancelled on Foodsharing yet.
     */
    private static boolean keptByStore(Instant time, List<StorePortalPickup> all, StorePortalPickup except) {
        return all.stream().filter(p -> p != except).anyMatch(p ->
                (!p.isRemoved() && p.isManuallyChanged() && time.equals(p.getPickupDate()))
                        || (!p.isRemoved() && time.equals(p.getFoodsharingDate()))
                        || (p.isManuallyChanged() && time.equals(p.getScheduleDate()))
                        || (p.isRemoved() && p.isManuallyChanged() && time.equals(p.getFoodsharingDate())));
    }

    /** A pickup the store removed or changed now stands for its weekly pickup at {@code time}; the sync cancels that one. */
    private void repoint(StorePortalPickup row, Instant time, List<StorePortalPickup> all) {
        if (time.equals(row.getScheduleDate())) return;
        boolean taken = all.stream().anyMatch(other -> other != row && !other.isRemoved()
                && (time.equals(other.getPickupDate()) || time.equals(other.getFoodsharingDate())));
        row.setScheduleDate(time);
        // Taken: that pickup replaces the weekly one on Foodsharing, so nothing is cancelled; the row still stands for
        // it, so a later change of the weekly time moves it along.
        row.setScheduleCancelled(taken);
        row.setSyncStatus(StorePortalSyncStatus.PENDING);
    }

    private static void updateGenerated(StorePortalPickup pickup, Target target) {
        boolean changed = !pickup.getPickupDate().equals(target.pickupDate()) || pickup.getTotalSlots() != target.totalSlots()
                || !nullToEmpty(pickup.getDescription()).equals(nullToEmpty(target.description()));
        pickup.setPickupDate(target.pickupDate());
        pickup.setScheduleDate(target.pickupDate());
        pickup.setScheduleCancelled(false);
        pickup.setTotalSlots(target.totalSlots());
        pickup.setDescription(target.description());
        if (changed) pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
    }

    /** A new generated pickup, or one the weekly plan had removed at that time back again. */
    private StorePortalPickup newOrRevivedPickup(StorePortal portal, Target target, List<StorePortalPickup> all) {
        StorePortalPickup pickup = all.stream()
                .filter(p -> p.isRemoved() && !p.isManuallyChanged() && target.pickupDate().equals(p.getPickupDate()))
                .findFirst().orElse(null);
        if (pickup == null) {
            pickup = newGeneratedPickup(portal, new Occurrence(target.pickupDate(), target.totalSlots(), target.description()));
        } else {
            pickup.setRemoved(false);
            pickup.setNote(null);
            pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
            updateGenerated(pickup, target);
        }
        return pickupRepository.save(pickup);
    }

    /** Adds the occurrences of the weekly slots for the days after {@code generatedUntil}, up to {@link #CALENDAR_WEEKS} ahead. */
    void extendCalendar(StorePortal portal, LocalDate today) {
        LocalDate until = today.plusWeeks(CALENDAR_WEEKS);
        LocalDate from = portal.getGeneratedUntil() == null ? today.minusDays(1) : portal.getGeneratedUntil();
        if (!until.isAfter(from)) return;
        List<FoodsharingPickupApiClient.RegularPickupSlot> slots = currentSlots(portal);
        PlannedPlan planned = plannedPlan(portal);
        String note = planned == null ? null : planNote(planned.from());
        Instant now = Instant.now();
        Set<Instant> existing = pickupRepository.findAllByPortalAndPickupDateAfterOrderByPickupDateAsc(portal, now.minus(Duration.ofDays(1))).stream()
                .flatMap(p -> java.util.stream.Stream.of(p.getScheduleDate(), p.getPickupDate())).filter(Objects::nonNull).collect(Collectors.toSet());
        for (LocalDate day = from.plusDays(1); !day.isAfter(until); day = day.plusDays(1)) {
            for (Target target : targets(day, slots, planned, Set.of())) {
                if (!target.pickupDate().isAfter(now) || existing.contains(target.pickupDate())
                        || (target.scheduleDate() != null && existing.contains(target.scheduleDate()))) continue;
                applyTarget(portal, null, target, note);
            }
        }
        portal.setGeneratedUntil(until);
    }

    private static StorePortalPickup newGeneratedPickup(StorePortal portal, Occurrence occurrence) {
        StorePortalPickup pickup = new StorePortalPickup();
        pickup.setPortal(portal);
        pickup.setPickupDate(occurrence.date());
        pickup.setScheduleDate(occurrence.date());
        pickup.setTotalSlots(occurrence.totalSlots());
        pickup.setDescription(occurrence.description());
        pickup.setSyncStatus(StorePortalSyncStatus.PENDING);
        return pickup;
    }

    record Occurrence(Instant date, int totalSlots, String description) {}

    /** Occurrences of the weekly slots on the days {@code from} to {@code until} (both included), Swiss time. */
    static List<Occurrence> occurrences(List<FoodsharingPickupApiClient.RegularPickupSlot> slots, LocalDate from, LocalDate until) {
        List<Occurrence> result = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(until); day = day.plusDays(1)) {
            int weekday = day.getDayOfWeek().getValue();
            for (FoodsharingPickupApiClient.RegularPickupSlot slot : slots) {
                if (slot.isoWeekday() != weekday) continue;
                Instant date = day.atTime(LocalTime.parse(slot.startTime())).atZone(ZONE).toInstant();
                result.add(new Occurrence(date, slot.totalSlots(), emptyToNull(slot.description())));
            }
        }
        result.sort(Comparator.comparing(Occurrence::date));
        return result;
    }

    FoodsharingAdminConnection requireConnection(StorePortal portal) {
        return connectionRepository.findByAdminUser(portal.getOwner())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.STORE_PORTAL_FOODSHARING_NOT_CONNECTED));
    }

    private static void markSynced(StorePortalPickup pickup, String message, Instant now) {
        pickup.setSyncStatus(StorePortalSyncStatus.SYNCED);
        pickup.setSyncMessage(message);
        pickup.setSyncedAt(now);
    }

    static String timeChangeComment(Instant oldDate, Instant newDate, String description) {
        boolean sameDay = oldDate.atZone(ZONE).toLocalDate().equals(newDate.atZone(ZONE).toLocalDate());
        String comment = "Neue Zeit: " + (sameDay ? MESSAGE_TIME.format(newDate) : COMMENT_DATE_TIME.format(newDate)) + " Uhr";
        if (description != null && !description.isBlank()) {
            comment += " · " + description.trim();
        }
        return truncate(comment, MAX_DESCRIPTION_LENGTH);
    }

    static String timeChangeMessage(StorePortal portal, Instant oldDate, Instant newDate, String note) {
        return "Hallo! Die Abholung bei " + storeName(portal) + " am " + MESSAGE_DATE.format(oldDate)
                + " findet neu am " + MESSAGE_DATE.format(newDate) + " statt. Du bleibst eingetragen; "
                + "falls dir die neue Zeit nicht passt, trage dich bitte aus." + reason(note);
    }

    static String timeRevertMessage(StorePortal portal, Instant date, String note) {
        return "Hallo! Die Abholung bei " + storeName(portal) + " findet nun doch wie ursprünglich am " + MESSAGE_DATE.format(date)
                + " statt. Du bleibst eingetragen." + reason(note);
    }

    static String moveMessage(StorePortal portal, Instant oldDate, Instant newDate, String note) {
        return "Die Abholung bei " + storeName(portal) + " am " + MESSAGE_DATE.format(oldDate)
                + " wurde auf " + MESSAGE_DATE.format(newDate) + " verschoben. Du wurdest deshalb ausgetragen; "
                + "bitte trage dich für den neuen Termin ein, falls er dir passt." + reason(note);
    }

    static String removalMessage(StorePortal portal, Instant date, String note) {
        return "Die Abholung bei " + storeName(portal) + " am " + MESSAGE_DATE.format(date)
                + " findet nicht statt, sie wurde abgesagt. Du wurdest deshalb ausgetragen." + reason(note);
    }

    private static String reason(String note) {
        return note == null || note.isBlank() ? "" : " Grund: " + note.trim();
    }

    private static String storeName(StorePortal portal) {
        return portal.getStoreName() == null || portal.getStoreName().isBlank() ? "dem Betrieb" : portal.getStoreName();
    }

    private static List<String> splitIds(String ids) {
        return ids == null || ids.isBlank() ? List.of() : Arrays.stream(ids.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    static String describe(RuntimeException exception) {
        if (exception instanceof HttpStatusCodeException http) {
            String body = http.getResponseBodyAsString();
            return "Foodsharing: " + http.getStatusCode().value() + (body == null || body.isBlank() ? "" : " " + truncate(body, 300));
        }
        if (exception instanceof ApiException api) {
            return api.getCode().name();
        }
        return Optional.ofNullable(exception.getMessage()).orElse(exception.getClass().getSimpleName());
    }

    static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
