package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.EinAb;
import ch.it4user.foodsharing.domain.entity.EinAbCategory;
import ch.it4user.foodsharing.domain.entity.EinAbCategoryGroup;
import ch.it4user.foodsharing.domain.entity.Slot;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.FairteilerVisitMode;
import ch.it4user.foodsharing.domain.enumtype.SlotStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What newcomers of a Bezirk have to do and may still book. The single place for these rules: booking, the list of free
 * places, notifications, the newcomers' progress and the admin overview all ask here.
 *
 * <ul>
 *   <li>A group needs a fixed number of EinAbs; more cannot be booked. A category counts once, or as often as wanted
 *       when it is repeatable. EinAbs in deleted categories still count for their group.</li>
 *   <li>A category without a group is mandatory once, except the one that is the Fairteiler visit.</li>
 *   <li>A voluntary category counts for nothing and can always be booked.</li>
 *   <li>Free places in a deleted category can still be booked while its group needs EinAbs; new ones are not planned.</li>
 *   <li>Only EinAbs of this Bezirk count: someone who changes the Bezirk starts from zero.</li>
 * </ul>
 */
public final class CategoryRules {

    private static final Set<SlotStatus> COUNTING_STATUSES = Set.of(SlotStatus.BOOKED, SlotStatus.DONE);

    private final UUID bezirkId;
    private final FairteilerVisitMode visitMode;
    private final Map<UUID, EinAbCategory> categories = new LinkedHashMap<>();
    private final Map<UUID, EinAbCategoryGroup> groups = new LinkedHashMap<>();

    public CategoryRules(Bezirk bezirk, List<EinAbCategory> categories, List<EinAbCategoryGroup> groups) {
        this.bezirkId = bezirk.getId();
        this.visitMode = bezirk.getFairteilerVisitMode();
        categories.forEach(category -> this.categories.put(category.getId(), category));
        groups.forEach(group -> this.groups.put(group.getId(), group));
    }

    public FairteilerVisitMode visitMode() {
        return visitMode;
    }

    public boolean visitRequired() {
        return visitMode != FairteilerVisitMode.NONE;
    }

    /** All categories, deleted ones included. */
    public List<EinAbCategory> allCategories() {
        return List.copyOf(categories.values());
    }

    /** The categories that are offered, in the order of the settings. */
    public List<EinAbCategory> activeCategories() {
        return categories.values().stream().filter(category -> !category.isDeleted()).toList();
    }

    /** The categories newcomers make progress with. */
    public List<EinAbCategory> countingCategories() {
        return activeCategories().stream().filter(category -> !category.isVoluntary()).toList();
    }

    /** Categories whose free places can be booked: active ones, and deleted ones that still count for their group. */
    public List<EinAbCategory> categoriesWithPlaces() {
        return categories.values().stream().filter(this::placesUsable).toList();
    }

    private boolean placesUsable(EinAbCategory category) {
        return !category.isDeleted() || category.isVoluntary()
                || (category.getGroupId() != null && groups.containsKey(category.getGroupId()));
    }

    public List<EinAbCategoryGroup> groups() {
        return List.copyOf(groups.values());
    }

    public List<EinAbCategory> activeCategoriesOf(EinAbCategoryGroup group) {
        return activeCategories().stream().filter(category -> group.getId().equals(category.getGroupId())).toList();
    }

    public Optional<EinAbCategory> visitCategory() {
        return visitMode.usesCategory()
                ? activeCategories().stream().filter(EinAbCategory::isFairteilerVisit).findFirst()
                : Optional.empty();
    }

    /** Active categories every newcomer does once, without the visit category. */
    public List<EinAbCategory> mandatoryCategories() {
        return activeCategories().stream()
                .filter(category -> category.getGroupId() == null && !category.isVoluntary())
                .filter(category -> !isVisitCategory(category))
                .toList();
    }

    public boolean isVisitCategory(EinAbCategory category) {
        return visitMode.usesCategory() && !category.isDeleted() && category.isFairteilerVisit();
    }

    /**
     * Whether messages about this EinAb say that it includes a Fairteiler visit: yes for the visit category, yes or no
     * where a visit is possible during an EinAb, empty where the Bezirk does not offer that.
     */
    public static Optional<Boolean> visitNote(EinAb einAb) {
        FairteilerVisitMode mode = einAb.getBezirk().getFairteilerVisitMode();
        if (mode.usesCategory() && einAb.getCategory().isFairteilerVisit()) {
            return Optional.of(true);
        }
        return mode.duringEinAb() && !einAb.isOnline() ? Optional.of(einAb.isVisitFairteiler()) : Optional.empty();
    }

    /** EinAbs of the groups and the mandatory categories, without a separate Fairteiler visit. */
    public int requiredWithoutVisit() {
        return groups.values().stream().mapToInt(EinAbCategoryGroup::getRequiredCount).sum() + mandatoryCategories().size();
    }

    /** EinAbs a newcomer usually needs: a visit category of its own adds one. */
    public int target() {
        return Math.max(1, requiredWithoutVisit() + (visitMode == FairteilerVisitMode.OWN_CATEGORY ? 1 : 0));
    }

    /** The person's counting EinAbs (booked or done) of this Bezirk among {@code bookings}. */
    public List<Slot> counting(Collection<Slot> bookings) {
        return bookings.stream()
                .filter(slot -> COUNTING_STATUSES.contains(slot.getStatus()))
                .filter(slot -> slot.getEinAb().getBezirk().getId().equals(bezirkId))
                .toList();
    }

    public State state(Collection<Slot> bookings) {
        return new State(counting(bookings));
    }

    /** Like {@link #state}, but only with the EinAbs that have started. */
    public State pastState(Collection<Slot> bookings, Instant now) {
        return new State(counting(bookings).stream()
                .filter(slot -> slot.getEinAb().getStartDateTime().isBefore(now))
                .toList());
    }

    /** One line of what a newcomer needs: a group, a mandatory category or the Fairteiler visit. */
    public record Requirement(Kind kind, EinAbCategoryGroup group, EinAbCategory category, int required, int fulfilled,
                              List<EinAbCategory> fulfilledCategories, List<EinAbCategory> openCategories) {
        public enum Kind { GROUP, CATEGORY, FAIRTEILER }
    }

    /** Why a place cannot be booked, in the order the reasons are checked. */
    public enum Refusal {
        CATEGORY_DELETED,
        VISIT_ALREADY_PLANNED,
        SAME_TEACHER,
        CATEGORY_USED,
        GROUP_COMPLETE,
        /** After this booking no EinAb could include the mandatory Fairteiler visit any more. */
        VISIT_IMPOSSIBLE
    }

    public final class State {

        private final List<Slot> bookings;
        /** Bookings that count, so without voluntary categories. */
        private final List<Slot> counting;
        private final Map<UUID, Integer> counts;
        /** The part of {@link #counts} that counts although the category counts only once. */
        private final Map<UUID, Integer> countsAgain;
        private final Set<UUID> teacherIds;
        private final Set<UUID> einAbIds;
        private final boolean visitByCategory;
        private final boolean visitDuringEinAb;

        private State(List<Slot> bookings) {
            this.bookings = bookings;
            this.counts = new HashMap<>();
            this.countsAgain = new HashMap<>();
            this.counting = bookings.stream().filter(slot -> !current(slot.getEinAb().getCategory()).isVoluntary()).toList();
            counting.forEach(slot -> counts.merge(slot.getEinAb().getCategory().getId(), 1, Integer::sum));
            counting.stream().filter(Slot::isCountsAgain)
                    .forEach(slot -> countsAgain.merge(slot.getEinAb().getCategory().getId(), 1, Integer::sum));
            this.teacherIds = counting.stream().map(CategoryRules::teacherOf).map(User::getId).collect(Collectors.toSet());
            this.einAbIds = bookings.stream().map(slot -> slot.getEinAb().getId()).collect(Collectors.toSet());
            this.visitByCategory = counts.keySet().stream()
                    .map(categories::get)
                    .anyMatch(category -> category != null && category.isFairteilerVisit());
            this.visitDuringEinAb = bookings.stream().anyMatch(Slot::visitsFairteiler);
        }

        /** Without the EinAbs in voluntary categories. */
        public List<Slot> bookings() {
            return counting;
        }

        public Set<UUID> einAbIds() {
            return einAbIds;
        }

        /** Categories of these EinAbs, in the order of the settings. */
        public Set<EinAbCategory> usedCategories() {
            return categories.values().stream()
                    .filter(category -> counts.containsKey(category.getId()))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        }

        /**
         * A Fairteiler visit is among these EinAbs. A visit during an EinAb also counts when the Bezirk switched to a
         * visit category of its own later, so nobody has to repeat it.
         */
        public boolean visitDone() {
            return visitByCategory || visitDuringEinAb;
        }

        /**
         * Used categories that were mandatory (or lost their group) and are deleted now. Nobody needs them any more,
         * but whoever did one keeps it as a finished EinAb.
         */
        private List<EinAbCategory> keptDeletedCategories() {
            return usedCategories().stream()
                    .filter(category -> category.isDeleted() && !category.isFairteilerVisit())
                    .filter(category -> category.getGroupId() == null || !groups.containsKey(category.getGroupId()))
                    .toList();
        }

        private int fulfilled(EinAbCategoryGroup group) {
            return CategoryRules.this.fulfilled(group, counts, countsAgain);
        }

        /** Places left in the groups and mandatory categories, without a separate Fairteiler visit. */
        int openWithoutVisit() {
            return groups.values().stream().mapToInt(group -> group.getRequiredCount() - fulfilled(group)).sum()
                    + (int) mandatoryCategories().stream().filter(category -> !counts.containsKey(category.getId())).count();
        }

        /** The visit still needs an EinAb of its own, because no other open EinAb can include it. */
        private boolean separateVisitOpen() {
            return !visitDone() && (visitMode == FairteilerVisitMode.OWN_CATEGORY
                    || (visitMode == FairteilerVisitMode.EITHER && !visitPossibleDuringEinAb(counts)));
        }

        /** EinAbs still to book; 0 when everything is booked or done. */
        public int remaining() {
            return openWithoutVisit() + (separateVisitOpen() ? 1 : 0);
        }

        /** These EinAbs that count towards the target; surplus ones (entered afterwards) do not. */
        public int counted() {
            return requiredWithoutVisit() - openWithoutVisit() + keptDeletedCategories().size()
                    + (visitMode.usesCategory() && visitByCategory ? 1 : 0);
        }

        /** EinAbs this person needs in total: one more with a separate visit in the visit category. */
        public int target() {
            return Math.max(1, counted() + remaining());
        }

        /** Groups and mandatory categories are fulfilled; the Fairteiler visit may still be missing. */
        public boolean completeWithoutVisit() {
            return requiredWithoutVisit() + (visitMode.usesCategory() ? 1 : 0) > 0 && openWithoutVisit() == 0;
        }

        public boolean complete() {
            return completeWithoutVisit() && (!visitRequired() || visitDone());
        }

        public boolean hadTeacher(User teacher) {
            return teacher != null && teacherIds.contains(teacher.getId());
        }

        /** Whether the category's EinAb-Geber:in rule forbids another EinAb with this person. */
        public boolean blockedByTeacher(EinAbCategory category, User teacher) {
            return !current(category).isSameTeacherAllowed() && !current(category).isVoluntary() && hadTeacher(teacher);
        }

        /** Null when the EinAb fits the rules; the required experience is checked by the callers. */
        public Refusal refusal(EinAb einAb, User teacher) {
            EinAbCategory category = current(einAb.getCategory());
            if (!placesUsable(category)) {
                return Refusal.CATEGORY_DELETED;
            }
            if (category.isVoluntary()) {
                return null;
            }
            if (isVisitCategory(category) && visitDone()) {
                return Refusal.VISIT_ALREADY_PLANNED;
            }
            if (blockedByTeacher(category, teacher)) {
                return Refusal.SAME_TEACHER;
            }
            if (!hasPlace(category, counts, countsAgain)) {
                return category.getGroupId() != null && groups.containsKey(category.getGroupId())
                        && fulfilled(groups.get(category.getGroupId())) >= groups.get(category.getGroupId()).getRequiredCount()
                        ? Refusal.GROUP_COMPLETE
                        : Refusal.CATEGORY_USED;
            }
            return !einAb.isVisitFairteiler() && needsVisitIn(category) ? Refusal.VISIT_IMPOSSIBLE : null;
        }

        /**
         * "Erforderliche Erfahrung": enough EinAbs that start before this one. One booked for an earlier day counts
         * already, since it is done by then.
         */
        public boolean hasExperienceFor(EinAb einAb) {
            Integer minimum = einAb.getMinimumPickupCount();
            return minimum == null || current(einAb.getCategory()).isVoluntary() || counting.stream()
                    .filter(slot -> slot.getEinAb().getStartDateTime().isBefore(einAb.getStartDateTime()))
                    .count() >= minimum;
        }

        /** Active categories that bring the person further and that they may still book, whoever gives the EinAb. */
        public Set<EinAbCategory> bookableCategories() {
            return activeCategories().stream()
                    .filter(category -> !(isVisitCategory(category) && visitDone()))
                    .filter(category -> hasPlace(category, counts, countsAgain))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        }

        /** Categories whose free places the person can book: also voluntary ones and places planned in deleted ones. */
        public Set<EinAbCategory> categoriesWithBookablePlaces() {
            return categoriesWithPlaces().stream()
                    .filter(category -> !(isVisitCategory(category) && visitDone()))
                    .filter(category -> category.isVoluntary() || hasPlace(category, counts, countsAgain))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        }

        /** The part of {@link #categoriesWithBookablePlaces()} that also works with an EinAb without a Fairteiler visit. */
        public Set<EinAbCategory> categoriesWithBookablePlacesWithoutVisit() {
            return categoriesWithBookablePlaces().stream()
                    .filter(category -> category.isVoluntary() || !needsVisitIn(category))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        }

        /** The part of {@link #bookableCategories()} that also works with an EinAb without a Fairteiler visit. */
        public Set<EinAbCategory> bookableWithoutVisit() {
            return bookableCategories().stream()
                    .filter(category -> !needsVisitIn(category))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        }

        /**
         * Only for a visit during an EinAb: booking this category without a visit would use up the last place the visit
         * fits in. When the visit is already impossible (e.g. after a change of the settings), nothing is refused.
         */
        private boolean needsVisitIn(EinAbCategory category) {
            if (visitMode != FairteilerVisitMode.DURING_EINAB || visitDone() || !visitPossibleDuringEinAb(counts)) {
                return false;
            }
            Map<UUID, Integer> after = new HashMap<>(counts);
            after.merge(category.getId(), 1, Integer::sum);
            return !visitPossibleDuringEinAb(after);
        }

        private boolean visitPossibleDuringEinAb(Map<UUID, Integer> counts) {
            return activeCategories().stream()
                    .filter(category -> !category.isOnline() && !isVisitCategory(category))
                    .anyMatch(category -> hasPlace(category, counts, countsAgain));
        }

        /** What the person needs, line by line; finished EinAbs of deleted categories without a group come last. */
        public List<Requirement> requirements() {
            List<Requirement> lines = new java.util.ArrayList<>();
            Set<EinAbCategory> bookable = bookableCategories();
            for (EinAbCategory category : mandatoryCategories()) {
                boolean used = counts.containsKey(category.getId());
                lines.add(new Requirement(Requirement.Kind.CATEGORY, null, category, 1, used ? 1 : 0,
                        used ? List.of(category) : List.of(), used ? List.of() : List.of(category)));
            }
            for (EinAbCategoryGroup group : groups.values()) {
                lines.add(new Requirement(Requirement.Kind.GROUP, group, null, group.getRequiredCount(), fulfilled(group),
                        usedCategories().stream().filter(category -> group.getId().equals(category.getGroupId())).toList(),
                        bookable.stream().filter(category -> group.getId().equals(category.getGroupId())).toList()));
            }
            if (visitRequired()) {
                lines.add(new Requirement(Requirement.Kind.FAIRTEILER, null, visitCategory().orElse(null), 1,
                        visitDone() ? 1 : 0, List.of(), List.of()));
            }
            for (EinAbCategory category : keptDeletedCategories()) {
                lines.add(new Requirement(Requirement.Kind.CATEGORY, null, category, 1, 1, List.of(category), List.of()));
            }
            return lines;
        }
    }

    private int fulfilled(EinAbCategoryGroup group, Map<UUID, Integer> counts, Map<UUID, Integer> countsAgain) {
        int sum = categories.values().stream()
                .filter(category -> group.getId().equals(category.getGroupId()))
                .mapToInt(category -> {
                    int count = counts.getOrDefault(category.getId(), 0);
                    int again = countsAgain.getOrDefault(category.getId(), 0);
                    return category.isRepeatable() ? count : Math.min(count - again, 1) + again;
                })
                .sum();
        return Math.min(sum, group.getRequiredCount());
    }

    /** Whether one more EinAb in this category would count; never for a voluntary one. */
    private boolean hasPlace(EinAbCategory category, Map<UUID, Integer> counts, Map<UUID, Integer> countsAgain) {
        if (category.isVoluntary()) {
            return false;
        }
        boolean used = counts.containsKey(category.getId());
        EinAbCategoryGroup group = category.getGroupId() == null ? null : groups.get(category.getGroupId());
        if (group == null) {
            return !used;
        }
        return fulfilled(group, counts, countsAgain) < group.getRequiredCount() && (category.isRepeatable() || !used);
    }

    /** The category with its current settings; the one of a booking may come from an older load. */
    private EinAbCategory current(EinAbCategory category) {
        return categories.getOrDefault(category.getId(), category);
    }

    static User teacherOf(Slot slot) {
        return slot.getTeacher() != null ? slot.getTeacher() : slot.getEinAb().getTeacher();
    }

    /** Categories with more EinAbs than count: used more than once although not repeatable. */
    public List<EinAbCategory> duplicateCategories(Collection<Slot> bookings) {
        Map<UUID, Long> perCategory = counting(bookings).stream()
                .collect(Collectors.groupingBy(slot -> slot.getEinAb().getCategory().getId(), Collectors.counting()));
        return categories.values().stream()
                .filter(category -> !category.isVoluntary())
                .filter(category -> !category.isRepeatable() || category.getGroupId() == null)
                .filter(category -> perCategory.getOrDefault(category.getId(), 0L) > 1)
                .toList();
    }

    /**
     * Names of the EinAb-Geber:innen the person has several EinAbs with against the rules. The order of booking is not
     * known for EinAbs entered afterwards, so one EinAb in a category that wants a new EinAb-Geber:in may be the first.
     */
    public List<String> duplicateTeachers(Collection<Slot> bookings) {
        Map<User, Long> perTeacher = counting(bookings).stream()
                .filter(slot -> !current(slot.getEinAb().getCategory()).isVoluntary())
                .filter(slot -> !current(slot.getEinAb().getCategory()).isSameTeacherAllowed())
                .collect(Collectors.groupingBy(CategoryRules::teacherOf, LinkedHashMap::new, Collectors.counting()));
        return perTeacher.entrySet().stream()
                .filter(entry -> entry.getValue() > 1)
                .map(entry -> entry.getKey().getName())
                .sorted()
                .toList();
    }
}
