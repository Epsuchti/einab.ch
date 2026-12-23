package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.EinAbCategory;
import ch.it4user.foodsharing.domain.entity.EinAbCategoryGroup;
import ch.it4user.foodsharing.domain.entity.StandardEinAbCategory;
import ch.it4user.foodsharing.domain.enumtype.FairteilerVisitMode;
import ch.it4user.foodsharing.domain.enumtype.SlotStatus;
import ch.it4user.foodsharing.repository.BezirkRepository;
import ch.it4user.foodsharing.repository.EinAbCategoryGroupRepository;
import ch.it4user.foodsharing.repository.EinAbCategoryRepository;
import ch.it4user.foodsharing.repository.SlotRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The EinAb categories and groups of a Bezirk: loading them as {@link CategoryRules} and changing the settings. */
@Service
public class BezirkCategoryService {

    static final int MAX_REQUIRED_COUNT = 20;
    private static final int DEFAULT_REQUIRED_COUNT = 3;
    private static final int MAX_CATEGORIES = 200;

    private final BezirkRepository bezirkRepository;
    private final EinAbCategoryRepository categoryRepository;
    private final EinAbCategoryGroupRepository groupRepository;
    private final SlotRepository slotRepository;

    public BezirkCategoryService(BezirkRepository bezirkRepository,
                                 EinAbCategoryRepository categoryRepository,
                                 EinAbCategoryGroupRepository groupRepository,
                                 SlotRepository slotRepository) {
        this.bezirkRepository = bezirkRepository;
        this.categoryRepository = categoryRepository;
        this.groupRepository = groupRepository;
        this.slotRepository = slotRepository;
    }

    @Transactional(readOnly = true)
    public CategoryRules rules(Bezirk bezirk) {
        return new CategoryRules(bezirk,
                categoryRepository.findAllByBezirkOrderBySortOrderAscNameAsc(bezirk),
                groupRepository.findAllByBezirkOrderBySortOrderAscNameAsc(bezirk));
    }

    /** Active categories per Bezirk id, in the order of the settings. */
    @Transactional(readOnly = true)
    public Map<UUID, List<EinAbCategory>> activeCategories(Collection<Bezirk> bezirke) {
        return bezirke.isEmpty() ? Map.of()
                : categoryRepository.findAllByBezirkInAndDeletedAtIsNullOrderBySortOrderAscNameAsc(bezirke).stream()
                .collect(Collectors.groupingBy(category -> category.getBezirk().getId()));
    }

    /**
     * The category for an EinAb. Deleted ones are refused, except the one the EinAb already has, so EinAbs planned
     * before can still be edited.
     */
    @Transactional(readOnly = true)
    public EinAbCategory requireUsable(Bezirk bezirk, UUID categoryId, EinAbCategory current) {
        EinAbCategory category = categoryId == null ? null : categoryRepository.findById(categoryId)
                .filter(found -> found.getBezirk().getId().equals(bezirk.getId()))
                .orElse(null);
        if (category == null || (category.isDeleted() && !category.equals(current))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.CATEGORY_DISABLED);
        }
        return category;
    }

    /** Standard categories for a new Bezirk: one group with all of them, no mandatory Fairteiler visit. */
    @Transactional
    public void createStandardCategories(Bezirk bezirk) {
        EinAbCategoryGroup group = new EinAbCategoryGroup();
        group.setBezirk(bezirk);
        group.setName(StandardEinAbCategory.GROUP_DE);
        group.setNameEn(StandardEinAbCategory.GROUP_EN);
        group.setNameGws(StandardEinAbCategory.GROUP_GWS);
        group.setRequiredCount(DEFAULT_REQUIRED_COUNT);
        UUID groupId = groupRepository.saveAndFlush(group).getId();
        for (StandardEinAbCategory standard : StandardEinAbCategory.values()) {
            EinAbCategory category = new EinAbCategory();
            category.setBezirk(bezirk);
            category.setName(standard.de());
            category.setNameEn(standard.en());
            category.setNameGws(standard.gws());
            category.setOnline(standard.online());
            category.setGroupId(groupId);
            category.setSortOrder(standard.ordinal());
            category.setStandardCode(standard.name());
            categoryRepository.save(category);
        }
    }

    /** {@code revision} changes with every save, so an outdated settings page cannot undo someone else's changes. */
    public record Settings(String revision, FairteilerVisitMode visitMode, List<EinAbCategoryGroup> groups,
                           List<EinAbCategory> categories, Set<UUID> usedCategoryIds) {
    }

    /** {@code key} is the id of an existing group, or any other text for a new one. */
    public record GroupInput(String key, String name, String nameEn, String nameGws, int requiredCount) {
    }

    /** {@code key} is the id of an existing category, or any other text for a new one; no group means mandatory, unless voluntary. */
    public record CategoryInput(String key, String groupKey, String name, String nameEn, String nameGws,
                                boolean sameTeacherAllowed, boolean repeatable, boolean voluntary, boolean online,
                                boolean deleted) {
    }

    /** The whole settings page. Categories left out are removed: completely when unused, else marked as deleted. */
    public record SettingsInput(String revision, FairteilerVisitMode visitMode, String visitCategoryKey,
                                List<GroupInput> groups, List<CategoryInput> categories) {
    }

    @Transactional(readOnly = true)
    public Settings settings(Bezirk bezirk) {
        List<EinAbCategoryGroup> groups = groupRepository.findAllByBezirkOrderBySortOrderAscNameAsc(bezirk);
        List<EinAbCategory> categories = categoryRepository.findAllByBezirkOrderBySortOrderAscNameAsc(bezirk);
        return new Settings(revision(bezirk, groups, categories), bezirk.getFairteilerVisitMode(), groups, categories,
                Set.copyOf(categoryRepository.findUsedIds(bezirk)));
    }

    @Transactional
    public Settings saveSettings(Bezirk selected, SettingsInput input) {
        // The lock makes the revision check safe against two admins saving at the same time.
        Bezirk bezirk = bezirkRepository.findForUpdateById(selected.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BEZIRK_NOT_FOUND));
        Settings before = settings(bezirk);
        if (!before.revision().equals(input.revision())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.CATEGORY_SETTINGS_CHANGED);
        }
        validate(input, before);

        Map<String, EinAbCategoryGroup> oldGroups = before.groups().stream()
                .collect(Collectors.toMap(group -> group.getId().toString(), group -> group));
        Map<String, UUID> groupIds = new HashMap<>();
        for (int index = 0; index < input.groups().size(); index++) {
            GroupInput item = input.groups().get(index);
            EinAbCategoryGroup group = oldGroups.remove(item.key());
            if (group == null) {
                group = new EinAbCategoryGroup();
                group.setBezirk(bezirk);
            }
            group.setName(item.name().trim());
            group.setNameEn(blankToNull(item.nameEn()));
            group.setNameGws(blankToNull(item.nameGws()));
            group.setRequiredCount(item.requiredCount());
            group.setSortOrder(index);
            groupIds.put(item.key(), groupRepository.saveAndFlush(group).getId());
        }

        Map<String, EinAbCategory> oldCategories = before.categories().stream()
                .collect(Collectors.toMap(category -> category.getId().toString(), category -> category));
        for (int index = 0; index < input.categories().size(); index++) {
            CategoryInput item = input.categories().get(index);
            EinAbCategory category = oldCategories.remove(item.key());
            boolean isNew = category == null;
            if (isNew) {
                category = new EinAbCategory();
                category.setBezirk(bezirk);
            }
            if (item.deleted() && (isNew || !before.usedCategoryIds().contains(category.getId()))) {
                remove(category, isNew);
                continue;
            }
            category.setName(item.name().trim());
            category.setNameEn(blankToNull(item.nameEn()));
            category.setNameGws(blankToNull(item.nameGws()));
            category.setGroupId(item.groupKey() == null ? null : groupIds.get(item.groupKey()));
            category.setSameTeacherAllowed(item.sameTeacherAllowed());
            category.setRepeatable(item.repeatable());
            category.setVoluntary(item.voluntary());
            category.setOnline(item.online());
            category.setSortOrder(index);
            if (item.deleted()) {
                markDeleted(category);
            } else {
                category.setDeletedAt(null);
                boolean visit = input.visitMode().usesCategory() && item.key().equals(input.visitCategoryKey());
                if (category.isFairteilerVisit() && !visit) {
                    // Visits done or booked here still count, although the category is no longer the visit.
                    slotRepository.findAllByEinAbCategoryAndStatusIn(category, List.of(SlotStatus.BOOKED, SlotStatus.DONE))
                            .forEach(slot -> slot.setFairteilerVisited(true));
                }
                category.setFairteilerVisit(visit);
            }
            categoryRepository.save(category);
        }
        for (EinAbCategory category : oldCategories.values()) {
            if (before.usedCategoryIds().contains(category.getId())) {
                markDeleted(category);
                if (category.getGroupId() != null && !groupIds.containsValue(category.getGroupId())) {
                    category.setGroupId(null);
                }
            } else {
                remove(category, false);
            }
        }
        // The categories must have left a dissolved group before it goes.
        categoryRepository.flush();
        groupRepository.deleteAll(oldGroups.values());
        bezirk.setFairteilerVisitMode(input.visitMode());
        groupRepository.flush();
        return settings(bezirk);
    }

    private void remove(EinAbCategory category, boolean isNew) {
        if (!isNew) {
            categoryRepository.delete(category);
        }
    }

    /** Keeps {@code fairteilerVisit}: a visit done in this category stays a visit. */
    private static void markDeleted(EinAbCategory category) {
        if (!category.isDeleted()) {
            category.setDeletedAt(Instant.now());
        }
    }

    private static void validate(SettingsInput input, Settings before) {
        if (input.categories().size() > MAX_CATEGORIES || input.groups().size() > MAX_CATEGORIES) {
            throw invalid("Too many categories or groups.");
        }
        Set<String> groupKeys = new HashSet<>();
        Set<String> groupNames = new HashSet<>();
        for (GroupInput group : input.groups()) {
            requireName(group.name(), group.nameEn(), group.nameGws());
            if (!groupKeys.add(group.key()) || !groupNames.add(normalized(group.name()))) {
                throw invalid("Every group needs its own name.");
            }
            if (group.requiredCount() < 1 || group.requiredCount() > MAX_REQUIRED_COUNT) {
                throw invalid("The number of EinAbs of a group must be between 1 and " + MAX_REQUIRED_COUNT + ".");
            }
        }
        Set<String> categoryKeys = new HashSet<>();
        Set<String> categoryNames = new HashSet<>();
        for (CategoryInput category : input.categories()) {
            requireName(category.name(), category.nameEn(), category.nameGws());
            if (!categoryKeys.add(category.key()) || !categoryNames.add(normalized(category.name()))) {
                throw invalid("Every category needs its own name; restore a deleted category to use its name again.");
            }
            if (!category.deleted() && category.groupKey() != null && !groupKeys.contains(category.groupKey())) {
                throw invalid("A category belongs to an unknown group.");
            }
            if (category.voluntary() && category.groupKey() != null) {
                throw invalid("A voluntary category has no group.");
            }
        }
        // Used categories left out of the request stay as deleted ones, so their names are taken as well.
        for (EinAbCategory category : before.categories()) {
            if (before.usedCategoryIds().contains(category.getId()) && !categoryKeys.contains(category.getId().toString())
                    && !categoryNames.add(normalized(category.getName()))) {
                throw invalid("Every category needs its own name; restore a deleted category to use its name again.");
            }
        }
        List<CategoryInput> active = input.categories().stream().filter(category -> !category.deleted()).toList();
        for (GroupInput group : input.groups()) {
            List<CategoryInput> members = active.stream()
                    .filter(category -> group.key().equals(category.groupKey()))
                    .toList();
            if (members.isEmpty()) {
                throw invalid("The group \"" + group.name().trim() + "\" has no category.");
            }
            if (group.requiredCount() > members.size() && members.stream().noneMatch(CategoryInput::repeatable)) {
                throw invalid("The group \"" + group.name().trim() + "\" needs more EinAbs than its categories allow.");
            }
        }
        if (input.visitMode().usesCategory()) {
            boolean valid = active.stream()
                    .filter(category -> category.key().equals(input.visitCategoryKey()))
                    .anyMatch(category -> category.groupKey() == null && !category.voluntary() && !category.online());
            if (!valid) {
                throw invalid("Choose the category that counts as the Fairteiler visit. It has no group, is not voluntary and not online.");
            }
        }
        List<CategoryInput> counting = active.stream().filter(category -> !category.voluntary()).toList();
        if (input.visitMode() == FairteilerVisitMode.DURING_EINAB && !counting.isEmpty()
                && counting.stream().allMatch(CategoryInput::online)) {
            throw invalid("All categories are online, so no EinAb can include the Fairteiler visit.");
        }
    }

    private static void requireName(String name, String nameEn, String nameGws) {
        if (name == null || name.isBlank()) {
            throw invalid("The name is missing.");
        }
        for (String value : new String[] {name, nameEn, nameGws}) {
            if (value != null && value.trim().length() > EinAbCategory.MAX_NAME_LENGTH) {
                throw invalid("A name is longer than " + EinAbCategory.MAX_NAME_LENGTH + " characters.");
            }
        }
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of(message));
    }

    private static String normalized(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String revision(Bezirk bezirk, List<EinAbCategoryGroup> groups, List<EinAbCategory> categories) {
        StringBuilder state = new StringBuilder(bezirk.getFairteilerVisitMode().name());
        groups.forEach(group -> state.append('|').append(group.getId()).append(':').append(group.getVersion()));
        categories.forEach(category -> state.append('|').append(category.getId()).append(':').append(category.getVersion()));
        return UUID.nameUUIDFromBytes(state.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }
}
