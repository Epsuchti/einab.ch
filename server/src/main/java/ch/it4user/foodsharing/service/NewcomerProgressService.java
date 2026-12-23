package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.EinAbCategory;
import ch.it4user.foodsharing.domain.entity.Slot;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.SlotStatus;
import ch.it4user.foodsharing.repository.EinAbRepository;
import ch.it4user.foodsharing.repository.SlotRepository;
import ch.it4user.foodsharing.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Newcomer progress towards verification, computed from the EinAb bookings of a Bezirk.
 * What a newcomer needs and may book comes from the Bezirk's {@link CategoryRules}.
 */
@Service
public class NewcomerProgressService {

    /** A newcomer without an upcoming EinAb and no progress for this long counts as stalled. */
    static final Duration STALLED_AFTER = Duration.ofDays(30);
    /** Open EinAb places are counted this far ahead for the gap analysis. */
    static final Duration GAP_HORIZON = Duration.ofDays(30);
    /** A newcomer who still needs EinAbs and has not progressed for this long counts as waiting long. */
    static final Duration WAITING_LONG_AFTER = Duration.ofDays(14);

    private static final List<SlotStatus> COUNTING_STATUSES = List.of(SlotStatus.BOOKED, SlotStatus.DONE);

    private final BezirkService bezirkService;
    private final BezirkCategoryService categoryService;
    private final BookingUserService bookingUserService;
    private final EinAbRepository einAbRepository;
    private final SlotRepository slotRepository;
    private final UserRepository userRepository;

    public NewcomerProgressService(BezirkService bezirkService,
                                   BezirkCategoryService categoryService,
                                   BookingUserService bookingUserService,
                                   EinAbRepository einAbRepository,
                                   SlotRepository slotRepository,
                                   UserRepository userRepository) {
        this.bezirkService = bezirkService;
        this.categoryService = categoryService;
        this.bookingUserService = bookingUserService;
        this.einAbRepository = einAbRepository;
        this.slotRepository = slotRepository;
        this.userRepository = userRepository;
    }

    public enum Stage {
        REGISTERED,
        FIRST_BOOKED,
        IN_PROGRESS,
        FAIRTEILER_MISSING,
        COMPLETE,
        VERIFIED
    }

    public enum NextStep {
        BOOK_EINAB,
        BOOK_FAIRTEILER_EINAB,
        ATTEND_BOOKED,
        WAIT_FOR_VERIFICATION,
        DONE
    }

    public enum GapSeverity {
        MISSING,
        LOW,
        OK
    }

    public enum NeedKind {
        /** An EinAb of the need's category would help. */
        CATEGORY,
        /** An EinAb with a Fairteiler visit would help, in any category the newcomers may still book. */
        FAIRTEILER,
        /**
         * An EinAb of the need's category with a Fairteiler visit: helps the newcomers of the category and those who need
         * the Fairteiler visit next and may book the category. Only listed when it lets newcomers of both groups book again.
         */
        COMBINED
    }

    /** Why a newcomer who still needs EinAbs cannot book any open place, checked in this order. */
    public enum BlockReason {
        /** The next EinAb must include a Fairteiler visit and no such place is open to them. */
        FAIRTEILER,
        /** No open place in any category the newcomer may still book. */
        NO_PLACE_IN_CATEGORY,
        /** Open places in their categories exist, but all require more experience (and some giver is still possible). */
        EXPERIENCE,
        /** Open places in their categories exist, but only with givers they already had. */
        GIVER
    }

    public record Blocked(BlockReason reason, int newcomers) {
    }

    public record Progress(User user,
                           int targetEinAbs,
                           int countedEinAbs,
                           int upcomingEinAbs,
                           boolean fairteilerRequired,
                           boolean fairteilerDone,
                           boolean fairteilerBooked,
                           Set<EinAbCategory> doneCategories,
                           Set<EinAbCategory> bookableCategories,
                           ch.it4user.foodsharing.domain.enumtype.FairteilerVisitMode visitMode,
                           List<RequirementLine> requirements,
                           CategoryRules.State state,
                           Instant lastActivityAt,
                           Stage stage,
                           NextStep nextStep,
                           boolean stalled) {

        /** EinAbs still to book, a separate Fairteiler visit included. */
        int remainingToBook() {
            return state.remaining();
        }

        boolean needsFairteilerBooking() {
            return fairteilerRequired && !fairteilerDone && !fairteilerBooked;
        }

        boolean inTraining() {
            return stage != Stage.COMPLETE && stage != Stage.VERIFIED;
        }

        /** The booking rules only let this newcomer book EinAbs with a Fairteiler visit next. */
        boolean restrictedToFairteiler() {
            return !state.bookableCategories().isEmpty() && state.bookableWithoutVisit().isEmpty();
        }
    }

    /** A requirement with all EinAbs of the newcomer, and how much of it is done already. */
    public record RequirementLine(CategoryRules.Requirement all, int done) {
    }

    /** One step of the funnel. {@code einAbCount} is set for IN_PROGRESS steps only; {@code users} is empty unless names were requested. */
    public record FunnelStep(Stage stage,
                             Integer einAbCount,
                             int userCount,
                             int reachedCount,
                             int stalledCount,
                             Integer medianDaysInStep,
                             List<Progress> users) {
    }

    public record Gap(EinAbCategory category,
                      boolean withFairteiler,
                      int students,
                      int openSlots,
                      GapSeverity severity) {
    }

    /**
     * What one more EinAb would do for the newcomers. {@code newcomers} counts the newcomers in training who still need
     * EinAbs and could book it, {@code withoutPlace} those of them who cannot book any open place at the moment, and
     * {@code waitingLong} those of them without progress for {@link #WAITING_LONG_AFTER}. {@code unblocks} counts the
     * newcomers without a place this need lets book again that no need ranked above it already does, and
     * {@code unblocksViaFairteiler} those of them who need the Fairteiler visit next.
     */
    public record Need(NeedKind kind,
                       EinAbCategory category,
                       int newcomers,
                       int withoutPlace,
                       int unblocks,
                       int unblocksViaFairteiler,
                       int waitingLong,
                       int openSlots,
                       GapSeverity severity) {
    }

    public record Funnel(int targetEinAbs,
                         boolean fairteilerRequired,
                         Integer days,
                         int totalUsers,
                         int inTrainingUsers,
                         int stalledUsers,
                         int einAbsStillNeeded,
                         int openSlots,
                         int fairteilerVisitsStillNeeded,
                         int openFairteilerSlots,
                         int gapHorizonDays,
                         int newcomersNeedingEinAbs,
                         int newcomersWithoutPlace,
                         int waitingLongDays,
                         List<FunnelStep> steps,
                         List<Gap> gaps,
                         List<Need> needs,
                         List<Blocked> blocked) {
    }

    @Transactional(readOnly = true)
    public Progress getMyProgress(String bezirkSlug, String foodsharingId) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        User user = bookingUserService.getByFoodsharingId(foodsharingId);
        if (user.getBezirk() != null && user.getBezirk().isActive()
                && !user.getBezirk().getId().equals(bezirk.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.USER_BEZIRK_MISMATCH);
        }
        List<Slot> bookings = slotRepository.findAllByBookingUserAndStatusesAndBezirk(
                user, COUNTING_STATUSES, bezirk, PageRequest.of(0, 500)).getContent();
        return progress(user, bookings, categoryService.rules(bezirk), Instant.now());
    }

    /**
     * Funnel of the newcomers of a Bezirk. Newcomers are active users of the Bezirk who do not give EinAbs;
     * verified users without any EinAb in this tool are left out, since they were never newcomers here.
     *
     * @param days       only users registered in the last {@code days} days, or all when {@code null}
     * @param withNames  whether each step lists its users (admins) or only counts (EinAb givers)
     * @param viewer     the EinAb giver looking at the funnel, whose upcoming EinAb categories are not recommended to them again
     */
    @Transactional(readOnly = true)
    public Funnel getFunnel(String bezirkSlug, Integer days, boolean withNames, Optional<User> viewer) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        CategoryRules rules = categoryService.rules(bezirk);
        Instant now = Instant.now();
        Instant registeredAfter = days == null ? null : now.minus(Duration.ofDays(days));
        // Filtered in the database, so the whole Bezirk is not loaded for every dashboard view.
        List<User> users = userRepository.findActiveNewcomersByBezirk(bezirk, registeredAfter == null ? Instant.EPOCH : registeredAfter);
        Map<UUID, List<Slot>> bookingsByUser = users.isEmpty()
                ? Map.of()
                : slotRepository.findAllByActiveBookingUsersAndStatusesAndBezirk(users, COUNTING_STATUSES, bezirk).stream()
                .collect(Collectors.groupingBy(slot -> slot.getBookingUser().getId()));
        List<Progress> progresses = users.stream()
                .filter(user -> !user.isVerified() || bookingsByUser.containsKey(user.getId()))
                .map(user -> progress(user, bookingsByUser.getOrDefault(user.getId(), List.of()), rules, now))
                .toList();

        int target = rules.target();
        boolean fairteilerRequired = rules.visitRequired();
        List<FunnelStep> steps = buildSteps(progresses, target, fairteilerRequired, withNames, now);

        // Places in voluntary categories bring nobody further.
        Set<EinAbCategory> usefulCategories = rules.categoriesWithPlaces().stream()
                .filter(category -> !category.isVoluntary())
                .collect(Collectors.toSet());
        List<Slot> openSlots = slotRepository.findAllByEinAbBezirkAndEinAbStartDateTimeBetween(bezirk, now, now.plus(GAP_HORIZON)).stream()
                .filter(slot -> slot.getStatus() == SlotStatus.AVAILABLE)
                .filter(slot -> usefulCategories.contains(slot.getEinAb().getCategory()))
                .toList();
        List<Progress> inTraining = progresses.stream().filter(Progress::inTraining).toList();
        List<Progress> needingEinAbs = inTraining.stream().filter(progress -> progress.remainingToBook() > 0).toList();
        Set<UUID> withoutPlace = needingEinAbs.stream()
                .filter(progress -> openSlots.stream().noneMatch(slot -> canBook(progress, slot)))
                .map(progress -> progress.user().getId())
                .collect(Collectors.toSet());
        Set<EinAbCategory> viewerCategories = viewer
                .map(user -> Set.copyOf(einAbRepository.findUpcomingCategoriesByTeacherAndBezirk(user, bezirk, now)))
                .orElse(Set.of());

        return new Funnel(
                target,
                fairteilerRequired,
                days,
                progresses.size(),
                inTraining.size(),
                (int) progresses.stream().filter(Progress::stalled).count(),
                inTraining.stream().mapToInt(Progress::remainingToBook).sum(),
                openSlots.size(),
                (int) inTraining.stream().filter(Progress::needsFairteilerBooking).count(),
                (int) openSlots.stream().filter(slot -> includesVisit(rules, slot)).count(),
                (int) GAP_HORIZON.toDays(),
                needingEinAbs.size(),
                withoutPlace.size(),
                (int) WAITING_LONG_AFTER.toDays(),
                steps,
                computeGaps(rules, inTraining, openSlots),
                computeNeeds(rules, needingEinAbs, openSlots, withoutPlace, viewer, viewerCategories, now),
                computeBlocked(needingEinAbs, openSlots, withoutPlace));
    }

    /** A place where the Fairteiler visit happens: during the EinAb, or because the category is the visit. */
    private static boolean includesVisit(CategoryRules rules, Slot slot) {
        return slot.getEinAb().isVisitFairteiler() || rules.isVisitCategory(slot.getEinAb().getCategory());
    }

    /** Whether the newcomer may book this open place under the booking rules of the Bezirk (see PublicService). */
    private static boolean canBook(Progress progress, Slot slot) {
        return progress.state().refusal(slot.getEinAb(), slot.getTeacher()) == null
                && progress.state().hasExperienceFor(slot.getEinAb())
                && !progress.state().einAbIds().contains(slot.getEinAb().getId());
    }

    /** Counts the newcomers without a place by the reason they cannot book, most frequent first. */
    private static List<Blocked> computeBlocked(List<Progress> needingEinAbs, List<Slot> openSlots, Set<UUID> withoutPlace) {
        Map<BlockReason, Integer> counts = new EnumMap<>(BlockReason.class);
        needingEinAbs.stream()
                .filter(progress -> withoutPlace.contains(progress.user().getId()))
                .forEach(progress -> counts.merge(blockReason(progress, openSlots), 1, Integer::sum));
        return counts.entrySet().stream()
                .map(entry -> new Blocked(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(Blocked::newcomers, Comparator.reverseOrder()).thenComparing(Blocked::reason))
                .toList();
    }

    /** The main reason a newcomer who can book no open place is stuck; see {@link #canBook}. */
    private static BlockReason blockReason(Progress progress, List<Slot> openSlots) {
        List<Slot> candidates = openSlots.stream()
                .filter(slot -> progress.state().categoriesWithBookablePlaces().contains(slot.getEinAb().getCategory()))
                .filter(slot -> !progress.state().einAbIds().contains(slot.getEinAb().getId()))
                .filter(slot -> !progress.restrictedToFairteiler() || slot.getEinAb().isVisitFairteiler())
                .toList();
        if (candidates.isEmpty()) {
            return progress.restrictedToFairteiler() ? BlockReason.FAIRTEILER : BlockReason.NO_PLACE_IN_CATEGORY;
        }
        return candidates.stream().anyMatch(slot -> !blockedByGiver(progress, slot))
                ? BlockReason.EXPERIENCE
                : BlockReason.GIVER;
    }

    /** The category of the place wants an EinAb-Geber:in the newcomer had no EinAb with yet. */
    private static boolean blockedByGiver(Progress progress, Slot slot) {
        return progress.state().blockedByTeacher(slot.getEinAb().getCategory(), slot.getTeacher());
    }

    /**
     * Ranks what an EinAb giver can offer: one need per category the newcomers may still book (an EinAb without a
     * Fairteiler visit, so newcomers who now need the Fairteiler visit are left out there) and one need for Fairteiler
     * visits. Needs that let the most newcomers without a place book again come first, each such newcomer counted
     * for the first need that helps them only, then those with the largest shortage.
     * Newcomers who already had an EinAb with the viewer are left out in the categories that want a new giver, since a
     * new EinAb of the viewer would not help them. Categories the viewer already has upcoming EinAbs in are
     * left out, since they already offer those.
     */
    private List<Need> computeNeeds(CategoryRules rules, List<Progress> needingEinAbs, List<Slot> openSlots, Set<UUID> withoutPlace,
                                    Optional<User> viewer, Set<EinAbCategory> viewerCategories, Instant now) {
        // A new EinAb by the viewer only helps newcomers who may still book that category with them.
        java.util.function.BiPredicate<Progress, EinAbCategory> helps = (progress, category) ->
                progress.bookableCategories().contains(category)
                        && viewer.filter(user -> progress.state().blockedByTeacher(category, user)).isEmpty();
        Instant waitingSince = now.minus(WAITING_LONG_AFTER);
        Map<EinAbCategory, Integer> slots = new HashMap<>();
        openSlots.forEach(slot -> slots.merge(slot.getEinAb().getCategory(), 1, Integer::sum));

        Map<Need, Set<UUID>> stuckByNeed = new HashMap<>();
        List<Need> needs = new ArrayList<>();
        // Categories the viewer already has upcoming EinAbs in are not recommended to them again.
        List<EinAbCategory> candidates = rules.countingCategories().stream()
                .filter(category -> !viewerCategories.contains(category))
                .toList();
        for (EinAbCategory category : candidates) {
            List<Progress> helped = needingEinAbs.stream()
                    .filter(progress -> !progress.restrictedToFairteiler())
                    .filter(progress -> helps.test(progress, category))
                    .toList();
            if (!helped.isEmpty()) {
                Need need = need(NeedKind.CATEGORY, category, helped, withoutPlace, waitingSince, slots.getOrDefault(category, 0));
                needs.add(need);
                stuckByNeed.put(need, stuckIds(helped, withoutPlace));
            }
        }
        // Categories where a visit can be part of the EinAb.
        List<EinAbCategory> visitCandidates = candidates.stream().filter(category -> !category.isOnline()).toList();
        List<Progress> fairteiler = needingEinAbs.stream()
                .filter(Progress::restrictedToFairteiler)
                .filter(progress -> visitCandidates.stream().anyMatch(category -> helps.test(progress, category)))
                .toList();
        if (!fairteiler.isEmpty()) {
            int fairteilerSlots = (int) openSlots.stream().filter(slot -> slot.getEinAb().isVisitFairteiler()).count();
            Need need = need(NeedKind.FAIRTEILER, null, fairteiler, withoutPlace, waitingSince, fairteilerSlots);
            needs.add(need);
            stuckByNeed.put(need, stuckIds(fairteiler, withoutPlace));
        }
        // One EinAb of a category with a Fairteiler visit can free both groups at once.
        for (EinAbCategory category : visitCandidates) {
            List<Progress> byCategory = needingEinAbs.stream()
                    .filter(progress -> helps.test(progress, category))
                    .toList();
            Set<UUID> stuck = stuckIds(byCategory, withoutPlace);
            boolean freesBoth = byCategory.stream().anyMatch(progress -> progress.restrictedToFairteiler() && stuck.contains(progress.user().getId()))
                    && byCategory.stream().anyMatch(progress -> !progress.restrictedToFairteiler() && stuck.contains(progress.user().getId()));
            if (freesBoth) {
                int combinedSlots = (int) openSlots.stream()
                        .filter(slot -> slot.getEinAb().getCategory().equals(category) && slot.getEinAb().isVisitFairteiler())
                        .count();
                Need need = need(NeedKind.COMBINED, category, byCategory, withoutPlace, waitingSince, combinedSlots);
                needs.add(need);
                stuckByNeed.put(need, stuck);
            }
        }
        Set<UUID> needFairteiler = needingEinAbs.stream()
                .filter(Progress::restrictedToFairteiler)
                .map(progress -> progress.user().getId())
                .collect(Collectors.toSet());
        needs.sort(Comparator
                .comparing(Need::withoutPlace, Comparator.reverseOrder())
                .thenComparing(Need::severity)
                .thenComparing((Need need) -> need.newcomers() - need.openSlots(), Comparator.reverseOrder())
                .thenComparing(Need::waitingLong, Comparator.reverseOrder())
                .thenComparing(Need::kind));
        return rankByUnblocked(needs, stuckByNeed, needFairteiler).stream()
                .filter(need -> need.kind() != NeedKind.COMBINED || need.unblocks() > 0)
                .toList();
    }

    /**
     * Greedy ranking: repeatedly takes the need that lets the most not yet counted newcomers without a place book
     * again (ties keep the order of {@code needs}), so {@link Need#unblocks} adds up to each newcomer once.
     * Needs that unblock nobody new follow in their original order.
     */
    private static List<Need> rankByUnblocked(List<Need> needs, Map<Need, Set<UUID>> stuckByNeed, Set<UUID> needFairteiler) {
        List<Need> remaining = new ArrayList<>(needs);
        List<Need> ranked = new ArrayList<>();
        Set<UUID> counted = new HashSet<>();
        while (!remaining.isEmpty()) {
            Need best = null;
            int bestCount = 0;
            for (Need need : remaining) {
                int count = (int) stuckByNeed.get(need).stream().filter(id -> !counted.contains(id)).count();
                if (count > bestCount) {
                    best = need;
                    bestCount = count;
                }
            }
            if (best == null) {
                break;
            }
            Set<UUID> freed = stuckByNeed.get(best).stream().filter(id -> !counted.contains(id)).collect(Collectors.toSet());
            int viaFairteiler = (int) freed.stream().filter(needFairteiler::contains).count();
            remaining.remove(best);
            counted.addAll(freed);
            ranked.add(withUnblocks(best, freed.size(), viaFairteiler));
        }
        remaining.forEach(need -> ranked.add(withUnblocks(need, 0, 0)));
        return ranked;
    }

    private static Need withUnblocks(Need need, int unblocks, int viaFairteiler) {
        return new Need(need.kind(), need.category(), need.newcomers(), need.withoutPlace(), unblocks, viaFairteiler,
                need.waitingLong(), need.openSlots(), need.severity());
    }

    private static Set<UUID> stuckIds(List<Progress> helped, Set<UUID> withoutPlace) {
        return helped.stream()
                .map(progress -> progress.user().getId())
                .filter(withoutPlace::contains)
                .collect(Collectors.toSet());
    }

    private static Need need(NeedKind kind, EinAbCategory category, List<Progress> helped, Set<UUID> withoutPlace,
                             Instant waitingSince, int openSlots) {
        int stuck = (int) helped.stream().filter(progress -> withoutPlace.contains(progress.user().getId())).count();
        int waiting = (int) helped.stream().filter(progress -> progress.lastActivityAt().isBefore(waitingSince)).count();
        return new Need(kind, category, helped.size(), stuck, 0, 0, waiting, openSlots, severity(helped.size(), openSlots));
    }

    private static boolean sameRequirement(CategoryRules.Requirement one, CategoryRules.Requirement other) {
        return one.kind() == other.kind()
                && java.util.Objects.equals(one.group(), other.group())
                && java.util.Objects.equals(one.category(), other.category());
    }

    private Progress progress(User user, Collection<Slot> bookings, CategoryRules rules, Instant now) {
        CategoryRules.State all = rules.state(bookings);
        CategoryRules.State past = rules.pastState(bookings, now);
        List<Slot> relevant = all.bookings();
        boolean hasUpcoming = relevant.size() > past.bookings().size();
        int counted = past.counted();
        int upcoming = all.counted() - counted;

        boolean fairteilerRequired = rules.visitRequired();
        boolean fairteilerDone = past.visitDone();
        boolean fairteilerBooked = !fairteilerDone && all.visitDone();

        List<CategoryRules.Requirement> allLines = all.requirements();
        List<CategoryRules.Requirement> pastLines = past.requirements();
        List<RequirementLine> requirements = java.util.stream.IntStream.range(0, allLines.size())
                .mapToObj(index -> new RequirementLine(allLines.get(index), pastLines.stream()
                        .filter(line -> sameRequirement(line, allLines.get(index)))
                        .mapToInt(CategoryRules.Requirement::fulfilled)
                        .findFirst().orElse(0)))
                .toList();

        Instant lastActivityAt = relevant.stream()
                .map(slot -> slot.getEinAb().getStartDateTime().isBefore(now)
                        ? slot.getEinAb().getStartDateTime()
                        : slot.getBookedAt() == null ? slot.getCreatedAt() : slot.getBookedAt())
                .max(Comparator.naturalOrder())
                .orElse(user.getCreatedAt());

        Stage stage;
        if (user.isVerified()) {
            stage = Stage.VERIFIED;
        } else if (past.complete()) {
            stage = Stage.COMPLETE;
        } else if (counted > 0) {
            // With a visit category of its own the visit is one of the usual steps, not something that was missed.
            stage = past.completeWithoutVisit() && rules.visitMode() != ch.it4user.foodsharing.domain.enumtype.FairteilerVisitMode.OWN_CATEGORY
                    ? Stage.FAIRTEILER_MISSING
                    : Stage.IN_PROGRESS;
        } else if (hasUpcoming) {
            stage = Stage.FIRST_BOOKED;
        } else {
            stage = Stage.REGISTERED;
        }

        NextStep nextStep;
        if (stage == Stage.VERIFIED) {
            nextStep = NextStep.DONE;
        } else if (stage == Stage.COMPLETE) {
            nextStep = NextStep.WAIT_FOR_VERIFICATION;
        } else if (fairteilerRequired && !all.visitDone() && all.openWithoutVisit() <= 1) {
            // The last EinAb should include the visit; without a place left only a separate visit is open.
            nextStep = NextStep.BOOK_FAIRTEILER_EINAB;
        } else if (all.remaining() > 0) {
            nextStep = NextStep.BOOK_EINAB;
        } else {
            nextStep = NextStep.ATTEND_BOOKED;
        }

        boolean stalled = stage != Stage.VERIFIED && stage != Stage.COMPLETE
                && !hasUpcoming
                && lastActivityAt.isBefore(now.minus(STALLED_AFTER));

        return new Progress(user, all.target(), counted, upcoming, fairteilerRequired, fairteilerDone,
                fairteilerBooked, all.usedCategories(), all.bookableCategories(), rules.visitMode(), requirements, all,
                lastActivityAt, stage, nextStep, stalled);
    }

    private List<FunnelStep> buildSteps(List<Progress> progresses, int target, boolean fairteilerRequired,
                                        boolean withNames, Instant now) {
        Map<StepKey, List<Progress>> byStep = progresses.stream().collect(Collectors.groupingBy(progress -> stepKey(progress, target)));
        List<StepKey> keys = new ArrayList<>();
        keys.add(new StepKey(Stage.REGISTERED, null));
        keys.add(new StepKey(Stage.FIRST_BOOKED, null));
        for (int count = 1; count < target; count++) {
            keys.add(new StepKey(Stage.IN_PROGRESS, count));
        }
        // Booking rules normally prevent this state, so the step is only shown when someone is in it.
        if (fairteilerRequired && byStep.containsKey(new StepKey(Stage.FAIRTEILER_MISSING, null))) {
            keys.add(new StepKey(Stage.FAIRTEILER_MISSING, null));
        }
        keys.add(new StepKey(Stage.COMPLETE, null));
        keys.add(new StepKey(Stage.VERIFIED, null));

        List<FunnelStep> steps = new ArrayList<>();
        int reached = progresses.size();
        for (StepKey key : keys) {
            List<Progress> inStep = byStep.getOrDefault(key, List.of()).stream()
                    .sorted(Comparator.comparing(Progress::lastActivityAt))
                    .toList();
            steps.add(new FunnelStep(
                    key.stage(),
                    key.einAbCount(),
                    inStep.size(),
                    reached,
                    (int) inStep.stream().filter(Progress::stalled).count(),
                    medianDays(inStep, now),
                    withNames ? inStep : List.of()));
            reached -= inStep.size();
        }
        return steps;
    }

    private static StepKey stepKey(Progress progress, int target) {
        return progress.stage() == Stage.IN_PROGRESS
                ? new StepKey(Stage.IN_PROGRESS, Math.max(1, Math.min(progress.countedEinAbs(), target - 1)))
                : new StepKey(progress.stage(), null);
    }

    private Integer medianDays(List<Progress> progresses, Instant now) {
        if (progresses.isEmpty()) {
            return null;
        }
        List<Long> days = progresses.stream()
                .map(progress -> Duration.between(progress.lastActivityAt(), now).toDays())
                .map(value -> Math.max(0, value))
                .sorted()
                .toList();
        int middle = days.size() / 2;
        long median = days.size() % 2 == 1 ? days.get(middle) : (days.get(middle - 1) + days.get(middle)) / 2;
        return (int) median;
    }

    /**
     * Compares what newcomers in training can still book with the open EinAb places of the next {@link #GAP_HORIZON}.
     * A row per category counts the newcomers who still need EinAbs and may still book that category; a Fairteiler row
     * per category counts the newcomers who still need a Fairteiler visit.
     */
    private List<Gap> computeGaps(CategoryRules rules, List<Progress> inTraining, List<Slot> openSlots) {
        Map<EinAbCategory, Integer> students = new HashMap<>();
        Map<EinAbCategory, Integer> fairteilerStudents = new HashMap<>();
        for (Progress progress : inTraining) {
            if (progress.remainingToBook() <= 0) {
                continue;
            }
            for (EinAbCategory category : progress.bookableCategories()) {
                students.merge(category, 1, Integer::sum);
                if (progress.needsFairteilerBooking() && rules.visitMode().duringEinAb()
                        && !category.isOnline() && !rules.isVisitCategory(category)) {
                    fairteilerStudents.merge(category, 1, Integer::sum);
                }
            }
        }
        Map<EinAbCategory, Integer> slots = new HashMap<>();
        Map<EinAbCategory, Integer> fairteilerSlots = new HashMap<>();
        for (Slot slot : openSlots) {
            EinAbCategory category = slot.getEinAb().getCategory();
            slots.merge(category, 1, Integer::sum);
            if (slot.getEinAb().isVisitFairteiler()) {
                fairteilerSlots.merge(category, 1, Integer::sum);
            }
        }

        List<Gap> gaps = new ArrayList<>();
        for (EinAbCategory category : rules.activeCategories()) {
            int demand = students.getOrDefault(category, 0);
            if (demand > 0) {
                int supply = slots.getOrDefault(category, 0);
                gaps.add(new Gap(category, false, demand, supply, severity(demand, supply)));
            }
            int fairteilerDemand = fairteilerStudents.getOrDefault(category, 0);
            if (fairteilerDemand > 0) {
                int supply = fairteilerSlots.getOrDefault(category, 0);
                gaps.add(new Gap(category, true, fairteilerDemand, supply, severity(fairteilerDemand, supply)));
            }
        }
        gaps.sort(Comparator
                .comparing(Gap::severity)
                .thenComparing((Gap gap) -> gap.students() - gap.openSlots(), Comparator.reverseOrder())
                .thenComparing(gap -> gap.category().getSortOrder()));
        return gaps;
    }

    private static GapSeverity severity(int students, int openSlots) {
        if (openSlots == 0) {
            return GapSeverity.MISSING;
        }
        return openSlots < students ? GapSeverity.LOW : GapSeverity.OK;
    }

    private record StepKey(Stage stage, Integer einAbCount) {
    }
}
