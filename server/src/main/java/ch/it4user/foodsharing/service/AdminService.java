package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.BookingCancellation;
import ch.it4user.foodsharing.domain.entity.BookingComment;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.entity.EinAb;
import ch.it4user.foodsharing.domain.entity.EinAbCategory;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.domain.entity.Slot;
import ch.it4user.foodsharing.domain.enumtype.SlotStatus;
import ch.it4user.foodsharing.repository.BookingCancellationRepository;
import ch.it4user.foodsharing.repository.BookingCommentRepository;
import ch.it4user.foodsharing.repository.EinAbRepository;
import ch.it4user.foodsharing.repository.UserRepository;
import ch.it4user.foodsharing.repository.SlotRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminService {

    private static final List<SlotStatus> ACTIVE_BOOKING_STATUSES = List.of(SlotStatus.BOOKED, SlotStatus.DONE);
    private static final List<SlotStatus> USER_BOOKING_DISPLAY_STATUSES = List.of(SlotStatus.BOOKED, SlotStatus.DONE, SlotStatus.CANCELLED);
    private static final int MAX_DELETE_REASON_LENGTH = 1000;
    private static final int RECENT_ACTIVITY_DAYS = 30;
    private static final int MAX_COMMENT_LENGTH = 4000;
    private static final ZoneId ZURICH = ZoneId.of("Europe/Zurich");
    /** Users whose bookings and comments are loaded at once when the admin list filters on derived values in Java. */
    private static final int USER_CHUNK_SIZE = 500;

    private final TeacherService teacherService;
    private final BezirkService bezirkService;
    private final BezirkCategoryService categoryService;
    private final BookingUserService bookingUserService;
    private final SlotRepository slotRepository;
    private final UserRepository userRepository;
    private final BookingCommentRepository bookingCommentRepository;
    private final BookingCancellationRepository bookingCancellationRepository;
    private final EinAbRepository einAbRepository;
    private final FoodsharingMessageService foodsharingMessageService;
    private final MessageTemplateService messageTemplateService;
    private final UserRefreshQueueService userRefreshQueueService;
    private final EntityManager entityManager;

    public AdminService(TeacherService teacherService,
                        BezirkService bezirkService,
                        BezirkCategoryService categoryService,
                        BookingUserService bookingUserService,
                        SlotRepository slotRepository,
                        UserRepository userRepository,
                        BookingCommentRepository bookingCommentRepository,
                        BookingCancellationRepository bookingCancellationRepository,
                        EinAbRepository einAbRepository,
                        FoodsharingMessageService foodsharingMessageService,
                        MessageTemplateService messageTemplateService,
                        UserRefreshQueueService userRefreshQueueService,
                        EntityManager entityManager) {
        this.teacherService = teacherService;
        this.bezirkService = bezirkService;
        this.categoryService = categoryService;
        this.bookingUserService = bookingUserService;
        this.slotRepository = slotRepository;
        this.userRepository = userRepository;
        this.bookingCommentRepository = bookingCommentRepository;
        this.bookingCancellationRepository = bookingCancellationRepository;
        this.einAbRepository = einAbRepository;
        this.foodsharingMessageService = foodsharingMessageService;
        this.messageTemplateService = messageTemplateService;
        this.userRefreshQueueService = userRefreshQueueService;
        this.entityManager = entityManager;
    }

    public Page<User> getTeachers(String bezirkSlug, int page, int size) {
        return teacherService.findAllTeachers(bezirkSlug, page, size);
    }

    public Page<User> getAdmins(int page, int size) {
        return userRepository.findAllByCanManageUsersTrueOrderByNameAsc(
                org.springframework.data.domain.PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
    }

    public User setTeacherActive(java.util.UUID teacherId, boolean active) {
        return teacherService.setTeacherActive(teacherId, active);
    }

    public User setTeacherAdmin(UUID teacherId, boolean admin) {
        return teacherService.setTeacherAdmin(teacherId, admin);
    }

    @Transactional
    public User createBookingUser(String foodsharingId, String bezirkSlug) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        User user = bookingUserService.getOrCreate(foodsharingId, LanguageCode.DE, bezirk);
        bookingUserService.assignToBezirk(user, bezirk);
        user.setActive(true);
        return user;
    }

    /**
     * Makes the user with this Foodsharing ID a teacher ("EinAbs geben") in the Bezirk, creating the user first when
     * it does not exist yet. Existing users keep their name and language; only new users are looked up on Foodsharing.
     */
    @Transactional
    public TeacherGrantResult addTeacherByFoodsharingId(String foodsharingId, String bezirkSlug) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        String normalizedFoodsharingId = foodsharingId == null ? "" : foodsharingId.trim();
        if (!normalizedFoodsharingId.matches("\\d+")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED);
        }
        User existing = userRepository.findByFoodsharingIdIgnoreCaseForUpdate(normalizedFoodsharingId).orElse(null);
        if (existing != null) {
            bookingUserService.assignToBezirk(existing, bezirk);
            boolean alreadyTeacher = existing.isCanGiveEinAbs() && existing.isActive();
            existing.setCanGiveEinAbs(true);
            existing.setActive(true);
            return new TeacherGrantResult(existing, false, alreadyTeacher);
        }
        User created = bookingUserService.getOrCreate(normalizedFoodsharingId, LanguageCode.DE, bezirk);
        bookingUserService.assignToBezirk(created, bezirk);
        created.setCanGiveEinAbs(true);
        created.setActive(true);
        return new TeacherGrantResult(created, true, false);
    }

    /**
     * Queues a background refresh from Foodsharing for teachers added in bulk who already existed here, so their name,
     * phone number and verification are current. New users are not queued: they were just read from Foodsharing.
     */
    public int queueTeacherRefresh(String bezirkSlug, Collection<User> existingTeachers) {
        if (existingTeachers.isEmpty()) {
            return 0;
        }
        return userRefreshQueueService.enqueue(bezirkService.requireActive(bezirkSlug), existingTeachers);
    }

    public Page<EinAb> getEinAbs(String bezirkSlug, int page, int size) {
        return einAbRepository.findAllByBezirkAndStartDateTimeGreaterThanEqualOrderByStartDateTimeAsc(
                bezirkService.requireActive(bezirkSlug),
                Instant.now(),
                org.springframework.data.domain.PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
    }

    /** Booked and done slots of the given EinAbs, grouped by EinAb id. */
    public Map<UUID, List<Slot>> findBookedSlotsByEinAb(Collection<EinAb> einAbs) {
        if (einAbs.isEmpty()) {
            return Map.of();
        }
        return slotRepository.findAllByEinAbInAndStatusInOrderByBookedAtAsc(einAbs, TeacherService.BLOCKING_STATUSES).stream()
                .filter(slot -> slot.getBookingUser() != null)
                .collect(Collectors.groupingBy(slot -> slot.getEinAb().getId()));
    }

    public void removeBooking(String bezirkSlug, User admin, UUID slotId) {
        teacherService.removeBookingAsAdmin(bezirkSlug, admin, slotId);
    }

    public void deleteEinAb(String bezirkSlug, User admin, UUID einAbId, String reason) {
        EinAb einAb = einAbRepository.findWithTeacherByIdAndBezirk(einAbId, bezirkService.requireActive(bezirkSlug))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.EINAB_NOT_FOUND));
        boolean ownEinAb = einAb.getTeacher().getId().equals(admin.getId());
        String normalizedReason = reason == null || reason.isBlank() ? null : reason.trim();
        if (!ownEinAb && (normalizedReason == null || normalizedReason.length() > MAX_DELETE_REASON_LENGTH)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("reason"));
        }
        teacherService.deleteEinAbAsAdmin(bezirkSlug, admin, einAbId);
        if (!ownEinAb) {
            sendEinAbDeletedMessage(einAb, admin, normalizedReason);
        }
    }

    private void sendEinAbDeletedMessage(EinAb einAb, User admin, String reason) {
        User teacher = einAb.getTeacher();
        LanguageCode language = teacher.getPreferredLanguage() == null ? LanguageCode.DE : teacher.getPreferredLanguage();
        foodsharingMessageService.send(
                teacher.getFoodsharingId(),
                messageTemplateService.adminEinAbDeletedSubject(language),
                messageTemplateService.adminEinAbDeletedBody(language, einAb, admin.getName(), reason));
    }

    public List<User> findAssignableTeachers(String bezirkSlug) {
        return userRepository.findAllAssignableTeachersByBezirk(bezirkService.requireActive(bezirkSlug));
    }

    /**
     * Records a past EinAb for a person. The giver is the admin, or, when {@code teacherId} is given, an active
     * EinAb-Geber:in of the Bezirk. The admin stays the author of the comment.
     */
    @Transactional
    public EinAb createHistoricalEinAb(String bezirkSlug, User admin, UUID bookingUserId, UUID teacherId,
                                       ch.it4user.foodsharing.openapi.model.CreateHistoricalEinAbRequest request) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        User giver = admin;
        if (teacherId != null && !teacherId.equals(admin.getId())) {
            giver = userRepository.findWithBezirkById(teacherId)
                    .filter(User::isActive)
                    .filter(User::isCanGiveEinAbs)
                    .filter(user -> user.getBezirk() != null && user.getBezirk().getId().equals(bezirk.getId()))
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.ASSIGNABLE_TEACHER_NOT_FOUND));
        }
        User bookingUser = userRepository.findWithBezirkById(bookingUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        if (bookingUser.getBezirk() != null && bookingUser.getBezirk().isActive()
                && !bookingUser.getBezirk().getId().equals(bezirk.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.USER_BEZIRK_MISMATCH);
        }
        EinAb einAb = teacherService.createHistoricalEinAb(
                bezirkSlug, giver,
                request.getCategoryId(),
                request.getStartDateTime().toInstant(), request.getBusinessName(),
                Boolean.TRUE.equals(request.getVisitFairteiler()));
        Slot slot = slotRepository.findAllByEinAbOrderByCreatedAtAsc(einAb).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, ApiErrorCode.BOOKING_NOT_FOUND));
        slot.setBookingUser(bookingUser);
        slot.setStatus(SlotStatus.DONE);
        slot.setDoneAt(Instant.now());
        String comment = request.getComment() == null ? "" : request.getComment().trim();
        if (!comment.isEmpty()) {
            BookingComment bookingComment = new BookingComment();
            bookingComment.setBookingUser(bookingUser);
            bookingComment.setSlot(slot);
            bookingComment.setTeacher(admin);
            bookingComment.setComment(comment);
            bookingCommentRepository.save(bookingComment);
        }
        return einAb;
    }

    public Page<Slot> getBookings(String bezirkSlug, int page, int size) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        return slotRepository.findAllByStatusInAndBezirkOrderByEinAbStartDateTimeAsc(
                ACTIVE_BOOKING_STATUSES,
                bezirk,
                org.springframework.data.domain.PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
    }

    public Slot setFairteilerVisited(String bezirkSlug, User admin, UUID slotId, boolean visited) {
        return teacherService.setFairteilerVisited(bezirkSlug, admin, slotId, visited, true);
    }

    /** When the pickup no longer counts, an optional reason is saved as the admin's comment on the EinAb. */
    @Transactional
    public Slot setBookingCounted(String bezirkSlug, UUID slotId, boolean counted, User admin, String reason) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        Slot slot = slotRepository.findForUpdateByIdAndBezirk(slotId, bezirk)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_NOT_FOUND));
        if (slot.getBookingUser() == null) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.BOOKING_NOT_FOUND);
        }
        if (!slot.getEinAb().getStartDateTime().isBefore(java.time.Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.ONLY_PAST_APPOINTMENTS_COUNTABLE);
        }
        if (counted) {
            if (slot.getStatus() != SlotStatus.CANCELLED) {
                throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.ONLY_CANCELLED_APPOINTMENTS_COUNTABLE);
            }
            slot.setStatus(SlotStatus.BOOKED);
        } else {
            if (slot.getStatus() != SlotStatus.BOOKED && slot.getStatus() != SlotStatus.DONE) {
                throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.ONLY_COUNTED_APPOINTMENTS_NOT_COUNTABLE);
            }
            slot.setStatus(SlotStatus.CANCELLED);
            String text = reason == null ? "" : reason.trim();
            if (admin != null && !text.isEmpty()) {
                BookingComment bookingComment = new BookingComment();
                bookingComment.setBookingUser(slot.getBookingUser());
                bookingComment.setSlot(slot);
                bookingComment.setTeacher(admin);
                bookingComment.setComment(requireCommentText(text));
                bookingComment.setNotCountedReason(true);
                bookingCommentRepository.save(bookingComment);
            }
        }
        slot.setDoneAt(null);
        return slot;
    }

    @Transactional
    public BookingComment addBookingComment(String bezirkSlug, UUID slotId, User admin, String comment) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        Slot slot = slotRepository.findByIdAndEinAbBezirk(slotId, bezirk)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.SLOT_NOT_FOUND));
        if (slot.getBookingUser() == null) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.BOOKING_NOT_FOUND);
        }
        BookingComment bookingComment = new BookingComment();
        bookingComment.setBookingUser(slot.getBookingUser());
        bookingComment.setSlot(slot);
        bookingComment.setTeacher(admin);
        bookingComment.setComment(comment.trim());
        return bookingCommentRepository.save(bookingComment);
    }

    /** An admin comment on the person, not tied to an EinAb. While {@code checkAgainOn} is today or later, the person is "waiting for user". */
    @Transactional
    public BookingComment addAdminComment(UUID bookingUserId, User admin, String comment, LocalDate checkAgainOn) {
        User bookingUser = userRepository.findWithBezirkById(bookingUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        BookingComment bookingComment = new BookingComment();
        bookingComment.setBookingUser(bookingUser);
        bookingComment.setTeacher(admin);
        bookingComment.setAdminComment(true);
        bookingComment.setComment(requireCommentText(comment));
        bookingComment.setCheckAgainOn(checkAgainOn);
        return bookingCommentRepository.save(bookingComment);
    }

    /** Admins may edit any comment; the check-again date only applies to admin comments. */
    @Transactional
    public BookingComment updateComment(UUID commentId, String comment, LocalDate checkAgainOn) {
        BookingComment bookingComment = bookingCommentRepository.findWithDetailsById(commentId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
        bookingComment.setComment(requireCommentText(comment));
        bookingComment.setCheckAgainOn(bookingComment.isAdminComment() ? checkAgainOn : null);
        return bookingComment;
    }

    @Transactional
    public void deleteComment(UUID commentId) {
        BookingComment bookingComment = bookingCommentRepository.findById(commentId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
        bookingCommentRepository.delete(bookingComment);
    }

    private static String requireCommentText(String comment) {
        String text = comment == null ? "" : comment.trim();
        if (text.isEmpty() || text.length() > MAX_COMMENT_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("comment"));
        }
        return text;
    }

    @Transactional(readOnly = true)
    public AdminUsersView getUsers(String bezirkSlug,
                                   String search,
                                   boolean unassigned,
                                   boolean allBezirke,
                                   int page,
                                   int size,
                                   boolean threePickupsOnly,
                                   boolean activeOnly,
                                   boolean recentlyActiveOnly,
                                   boolean unverifiedOnly,
                                   boolean verifiedOnly,
                                   boolean openTodosOnly,
                                   boolean problemsOnly,
                                   LocalDate verifiedFrom,
                                   LocalDate verifiedTo) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String normalizedSearch = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        Bezirk bezirk = unassigned || allBezirke ? null : bezirkService.requireActive(bezirkSlug);
        // The list "without an active Bezirk" never loads bookings, so all values derived from bookings see none there.
        boolean withBookings = allBezirke || bezirk != null;
        RulesOfUser rules = new RulesOfUser(bezirk);
        LocalDate today = LocalDate.now(ZURICH);
        Instant now = Instant.now();
        Instant recentSince = now.minus(RECENT_ACTIVITY_DAYS, java.time.temporal.ChronoUnit.DAYS);
        org.springframework.data.domain.PageRequest pageRequest = org.springframework.data.domain.PageRequest.of(safePage, safeSize);
        // "Bereit zum Verifizieren" and "Probleme" need counting EinAbs, which the list without a Bezirk never has.
        if (!withBookings && (threePickupsOnly || problemsOnly)) {
            return emptyUsersView(pageRequest);
        }

        // Search, active/verified flags, the verification date range, "recently active" and the sort order (latest
        // pickup, then newest account) are done in SQL. "Bereit zum Verifizieren", "Offene Todos" and "Probleme" depend
        // on comments per EinAb, Fairteiler visits and duplicate categories/givers; SQL only narrows the candidates for
        // those (necessary, not sufficient conditions) and the exact check runs in Java on chunks of the narrowed set.
        UserListQuery listQuery = userListQuery(bezirk, unassigned, allBezirke, withBookings, normalizedSearch,
                activeOnly, recentlyActiveOnly, unverifiedOnly, verifiedOnly, threePickupsOnly, openTodosOnly,
                problemsOnly, verifiedFrom, verifiedTo, now, recentSince);
        boolean derivedFilter = threePickupsOnly || openTodosOnly || problemsOnly;
        List<UUID> pageIds;
        long total;
        if (!derivedFilter) {
            total = listQuery.count(entityManager);
            pageIds = listQuery.ids(entityManager, (int) Math.min((long) safePage * safeSize, Integer.MAX_VALUE), safeSize);
        } else {
            List<UUID> candidateIds = listQuery.ids(entityManager, 0, -1);
            List<UUID> matchingIds = new ArrayList<>();
            for (int chunkStart = 0; chunkStart < candidateIds.size(); chunkStart += USER_CHUNK_SIZE) {
                List<User> chunk = loadUsersInOrder(
                        candidateIds.subList(chunkStart, Math.min(chunkStart + USER_CHUNK_SIZE, candidateIds.size())));
                Map<UUID, List<Slot>> chunkBookings = groupBookings(chunk, bezirk, allBezirke);
                Map<UUID, List<BookingComment>> chunkComments = groupComments(chunk);
                for (User user : chunk) {
                    if ((!threePickupsOnly || isReadyToVerify(user, rules, chunkBookings, chunkComments))
                            && (!openTodosOnly || isOpenTodo(user, rules, chunkBookings, chunkComments, today))
                            && (!problemsOnly || hasProblem(user, rules, chunkBookings, chunkComments))) {
                        matchingIds.add(user.getId());
                    }
                }
            }
            total = matchingIds.size();
            int fromIndex = (int) Math.min((long) safePage * safeSize, matchingIds.size());
            int toIndex = Math.min(fromIndex + safeSize, matchingIds.size());
            pageIds = matchingIds.subList(fromIndex, toIndex);
        }
        List<User> pageUsers = loadUsersInOrder(pageIds);
        // Bookings and comments only for the people on this page (at most 100).
        Map<UUID, List<Slot>> bookingsByUser = groupBookings(pageUsers, bezirk, allBezirke);
        Map<UUID, List<BookingComment>> commentsByUser = groupComments(pageUsers);
        Page<User> bookingUsers = new org.springframework.data.domain.PageImpl<>(pageUsers, pageRequest, total);
        // Same check as the "Bereit zum Verifizieren" filter, so the list only offers Verifizieren where the filter would show the user.
        Set<UUID> readyToVerifyUserIds = bookingUsers.getContent().stream()
                .filter(user -> isReadyToVerify(user, rules, bookingsByUser, commentsByUser))
                .map(User::getId)
                .collect(Collectors.toSet());
        Map<UUID, LocalDate> waitingUntilByUser = new java.util.HashMap<>();
        Set<UUID> fairteilerMissingUserIds = new HashSet<>();
        Set<UUID> commentMissingUserIds = new HashSet<>();
        Map<UUID, List<EinAbCategory>> duplicateCategoriesByUser = new java.util.HashMap<>();
        Map<UUID, List<String>> duplicateTeachersByUser = new java.util.HashMap<>();
        for (User user : bookingUsers.getContent()) {
            waitingUntil(commentsByUser.getOrDefault(user.getId(), List.of()), today)
                    .ifPresent(until -> waitingUntilByUser.put(user.getId(), until));
            if (isFairteilerMissing(user, rules, bookingsByUser.getOrDefault(user.getId(), List.of()))) {
                fairteilerMissingUserIds.add(user.getId());
            }
            if (isCommentMissing(user, rules, bookingsByUser.getOrDefault(user.getId(), List.of()),
                    commentsByUser.getOrDefault(user.getId(), List.of()))) {
                commentMissingUserIds.add(user.getId());
            }
            List<EinAbCategory> duplicates =
                    duplicateCategories(user, rules, bookingsByUser.getOrDefault(user.getId(), List.of()));
            if (!duplicates.isEmpty()) {
                duplicateCategoriesByUser.put(user.getId(), duplicates);
            }
            List<String> duplicateTeachers = duplicateTeachers(user, rules, bookingsByUser.getOrDefault(user.getId(), List.of()));
            if (!duplicateTeachers.isEmpty()) {
                duplicateTeachersByUser.put(user.getId(), duplicateTeachers);
            }
        }
        Map<UUID, List<BookingCancellation>> cancellationsByUser = groupCancellations(bookingUsers.getContent(), bezirk, allBezirke);
        return new AdminUsersView(bookingUsers, bookingsByUser, cancellationsByUser, commentsByUser, readyToVerifyUserIds,
                waitingUntilByUser, fairteilerMissingUserIds, commentMissingUserIds, duplicateCategoriesByUser,
                duplicateTeachersByUser);
    }

    private static AdminUsersView emptyUsersView(org.springframework.data.domain.PageRequest pageRequest) {
        return new AdminUsersView(new org.springframework.data.domain.PageImpl<>(List.of(), pageRequest, 0),
                Map.of(), Map.of(), Map.of(), Set.of(), Map.of(), Set.of(), Set.of(), Map.of(), Map.of());
    }

    /** The users with these ids (one page or chunk), in the order of the ids; users deleted meanwhile are skipped. */
    private List<User> loadUsersInOrder(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, User> byId = userRepository.findAllWithBezirkByIdIn(ids).stream()
                .collect(Collectors.toMap(User::getId, user -> user));
        return ids.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
    }

    /**
     * The SQL part of the admin user list. Every condition here is exactly the Java check it replaces, except the
     * ones marked as narrowing: those only drop people the Java check of a derived filter would drop anyway.
     * Bookings (latest pickup, recent activity) count like {@link #groupBookings}: only for active people, only
     * booked/done/cancelled, only in the selected Bezirk (any Bezirk for all Bezirke, none for the list without a Bezirk).
     */
    private UserListQuery userListQuery(Bezirk bezirk,
                                               boolean unassigned,
                                               boolean allBezirke,
                                               boolean withBookings,
                                               String normalizedSearch,
                                               boolean activeOnly,
                                               boolean recentlyActiveOnly,
                                               boolean unverifiedOnly,
                                               boolean verifiedOnly,
                                               boolean threePickupsOnly,
                                               boolean openTodosOnly,
                                               boolean problemsOnly,
                                               LocalDate verifiedFrom,
                                               LocalDate verifiedTo,
                                               Instant now,
                                               Instant recentSince) {
        StringBuilder where = new StringBuilder(" where 1 = 1");
        Map<String, Object> params = new java.util.HashMap<>();
        // Slots of the person that groupBookings would load, joined to their EinAb as e.
        String bookingScope = " s.bookingUser = u and u.active = true" + (allBezirke ? "" : " and e.bezirk = :bezirk");
        // All Bezirke: everyone; otherwise the people without an active Bezirk or those of the selected one.
        if (!allBezirke) {
            where.append(unassigned ? " and (b is null or b.active = false)" : " and u.bezirk = :bezirk");
        }
        if (withBookings && !allBezirke) {
            params.put("bezirk", bezirk);
        }
        if (!normalizedSearch.isBlank()) {
            String escaped = normalizedSearch.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
            where.append(" and (lower(u.name) like :search escape '\\' or lower(u.foodsharingId) like :search escape '\\')");
            params.put("search", "%" + escaped + "%");
        }
        if (activeOnly) {
            where.append(" and u.active = true");
        }
        if (unverifiedOnly) {
            where.append(" and u.verified = false");
        }
        if (verifiedOnly) {
            where.append(" and u.verified = true");
        }
        if (verifiedFrom != null || verifiedTo != null) {
            // Day of the last verification in Zurich time between from and to (inclusive).
            where.append(" and u.lastVerifiedAt is not null");
            if (verifiedFrom != null) {
                where.append(" and u.lastVerifiedAt >= :verifiedFrom");
                params.put("verifiedFrom", verifiedFrom.atStartOfDay(ZURICH).toInstant());
            }
            if (verifiedTo != null) {
                where.append(" and u.lastVerifiedAt < :verifiedToExclusive");
                params.put("verifiedToExclusive", verifiedTo.plusDays(1).atStartOfDay(ZURICH).toInstant());
            }
        }
        if (recentlyActiveOnly) {
            // Logged in, booked an EinAb or had a booked or done EinAb since recentSince.
            where.append(" and (u.lastLoginAt >= :recentSince");
            if (withBookings) {
                where.append(" or exists (select s.id from Slot s join s.einAb e where").append(bookingScope)
                        .append(" and s.status in :displayStatuses and (s.bookedAt >= :recentSince or s.doneAt >= :recentSince")
                        .append(" or (s.status in :activeStatuses and e.startDateTime >= :recentSince and e.startDateTime < :now)))");
                params.put("displayStatuses", USER_BOOKING_DISPLAY_STATUSES);
                params.put("activeStatuses", ACTIVE_BOOKING_STATUSES);
                params.put("now", now);
            }
            where.append(")");
            params.put("recentSince", recentSince);
        }
        if (openTodosOnly) {
            // Narrowing for "Offene Todos": the Java check also requires these two.
            where.append(" and u.verified = false and u.verificationMessageSentAt is null");
        }
        if (problemsOnly) {
            // Narrowing for "Probleme": every problem needs an unverified person with at least one counting EinAb.
            where.append(" and u.verified = false and exists (select s.id from Slot s join s.einAb e where")
                    .append(bookingScope).append(" and s.status in :activeStatuses)");
            params.put("activeStatuses", ACTIVE_BOOKING_STATUSES);
        }
        if (threePickupsOnly) {
            // Narrowing for "Bereit zum Verifizieren": at least as many past counting EinAbs as the groups and
            // mandatory categories need. For all Bezirke that depends on each person's Bezirk, so SQL only requires one.
            where.append(" and (select count(s) from Slot s join s.einAb e where").append(bookingScope)
                    .append(" and s.status in :activeStatuses and e.startDateTime < :now");
            where.append(") >= :requiredPickups");
            params.put("requiredPickups", allBezirke ? 1L : (long) Math.max(1, categoryService.rules(bezirk).requiredWithoutVisit()));
            params.put("activeStatuses", ACTIVE_BOOKING_STATUSES);
            params.put("now", now);
        }
        // Latest booked or done EinAb first, people without one last; then the newest accounts.
        String latestPickup = withBookings
                ? "(select max(e.startDateTime) from Slot s join s.einAb e where" + bookingScope
                        + " and s.status in :sortStatuses) desc nulls last, "
                : "";
        Map<String, Object> idParams = new java.util.HashMap<>(params);
        if (withBookings) {
            idParams.put("sortStatuses", ACTIVE_BOOKING_STATUSES);
        }
        String from = " from User u left join u.bezirk b" + where;
        return new UserListQuery(
                "select u.id" + from + " order by " + latestPickup + "u.createdAt desc, u.id asc",
                "select count(u)" + from,
                params,
                idParams);
    }

    private record UserListQuery(String idJpql, String countJpql, Map<String, Object> countParams, Map<String, Object> idParams) {

        List<UUID> ids(EntityManager entityManager, int firstResult, int maxResults) {
            TypedQuery<UUID> query = entityManager.createQuery(idJpql, UUID.class);
            idParams.forEach(query::setParameter);
            query.setFirstResult(firstResult);
            if (maxResults >= 0) {
                query.setMaxResults(maxResults);
            }
            return query.getResultList();
        }

        long count(EntityManager entityManager) {
            TypedQuery<Long> query = entityManager.createQuery(countJpql, Long.class);
            countParams.forEach(query::setParameter);
            return query.getSingleResult();
        }
    }

    /** Person search of the admin past EinAb form: at most 10 people of the Bezirk or without a Bezirk. */
    public List<User> searchBookingUsers(String bezirkSlug, String query) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        String text = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (text.length() < 2) {
            return List.of();
        }
        String escaped = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return userRepository.searchByBezirkOrWithoutBezirk(
                bezirk, "%" + escaped + "%", escaped + "%", org.springframework.data.domain.PageRequest.of(0, 10));
    }

    @Transactional
    public User disableBookingUser(UUID bookingUserId) {
        return bookingUserService.disable(bookingUserId);
    }

    @Transactional
    public User enableBookingUser(UUID bookingUserId) {
        return bookingUserService.enable(bookingUserId);
    }

    @Transactional
    public User verifyBookingUser(UUID bookingUserId) {
        return bookingUserService.verify(bookingUserId);
    }

    @Transactional
    public User unverifyBookingUser(UUID bookingUserId) {
        return bookingUserService.unverify(bookingUserId);
    }

    @Transactional
    public BookingUserService.VerificationMessageSentResult setVerificationMessageSent(UUID bookingUserId, boolean sent) {
        return bookingUserService.setVerificationMessageSent(bookingUserId, sent);
    }

    @Transactional
    public User refreshBookingUser(UUID bookingUserId) {
        return bookingUserService.refreshUserData(bookingUserId);
    }

    @Transactional
    public User grantBookingUserAdmin(UUID bookingUserId) {
        User bookingUser = userRepository.findWithBezirkById(bookingUserId)
                .filter(User::isActive)
                .filter(user -> !user.isCanGiveEinAbs())
                .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        bookingUser.setCanManageUsers(true);
        bookingUser.setActive(true);
        return bookingUser;
    }

    @Transactional
    public User setAdminActive(UUID adminUserId, boolean active) {
        User adminUser = userRepository.findWithBezirkById(adminUserId)
                .filter(User::isCanManageUsers)
                .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
        if (adminUser.isCanGiveEinAbs()) {
            return teacherService.setTeacherActive(adminUserId, active);
        }
        adminUser.setActive(active);
        return adminUser;
    }

    @Transactional
    public User setUserPermissions(UUID userId, UserPermissions permissions) {
        User user = userRepository.findWithBezirkById(userId)
                .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
        user.setCanGiveEinAbs(permissions.canGiveEinAbs());
        user.setCanManageUsers(permissions.canManageUsers());
        user.setCanUseAutomations(permissions.canUseAutomations());
        user.setCanSeeUserPickupCountGrouping(permissions.canSeeUserPickupCountGrouping());
        user.setCanSeeAllAutomationDecisions(permissions.canSeeAllAutomationDecisions());
        user.setCanManageSurveys(permissions.canManageSurveys());
        user.setCanManageStorePortals(permissions.canManageStorePortals());
        if (permissions.canManageUsers()) {
            user.setActive(true);
        }
        return user;
    }

    @Transactional
    public User setUserBezirk(UUID userId, String bezirkSlug) {
        User user = userRepository.findWithBezirkById(userId)
                .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
        user.setBezirk(bezirkSlug == null || bezirkSlug.isBlank() ? null : bezirkService.requireActive(bezirkSlug));
        return user;
    }

    @Transactional
    public User setAdminAdmin(UUID adminUserId, boolean admin) {
        User adminUser = userRepository.findWithBezirkById(adminUserId)
                .filter(User::isCanManageUsers)
                .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
        adminUser.setCanManageUsers(admin);
        if (admin) {
            adminUser.setActive(true);
        }
        return adminUser;
    }

    private Map<UUID, List<Slot>> groupBookings(Collection<User> users, Bezirk bezirk, boolean allBezirke) {
        if (users.isEmpty() || (!allBezirke && bezirk == null)) {
            return Map.of();
        }
        List<Slot> bookings = allBezirke
                ? slotRepository.findAllByActiveBookingUsersAndStatuses(users, USER_BOOKING_DISPLAY_STATUSES)
                : slotRepository.findAllByActiveBookingUsersAndStatusesAndBezirk(users, USER_BOOKING_DISPLAY_STATUSES, bezirk);
        return bookings.stream().collect(Collectors.groupingBy(slot -> slot.getBookingUser().getId()));
    }

    private Map<UUID, List<BookingCancellation>> groupCancellations(Collection<User> users, Bezirk bezirk, boolean allBezirke) {
        if (users.isEmpty() || (!allBezirke && bezirk == null)) {
            return Map.of();
        }
        List<BookingCancellation> cancellations = allBezirke
                ? bookingCancellationRepository.findAllByBookingUserInOrderByCancelledAtDesc(users)
                : bookingCancellationRepository.findAllByBookingUserInAndBezirkOrderByCancelledAtDesc(users, bezirk);
        return cancellations.stream().collect(Collectors.groupingBy(cancellation -> cancellation.getBookingUser().getId()));
    }

    private Map<UUID, List<BookingComment>> groupComments(Collection<User> users) {
        if (users.isEmpty()) {
            return Map.of();
        }
        List<BookingComment> comments = bookingCommentRepository.findAllByBookingUserInOrderByCreatedAtAsc(users);
        return comments.stream().collect(Collectors.groupingBy(comment -> comment.getBookingUser().getId()));
    }

    /** The latest check-again date of the person's admin comments, when it is today or later. */
    private static java.util.Optional<LocalDate> waitingUntil(List<BookingComment> comments, LocalDate today) {
        return comments.stream()
                .filter(BookingComment::isAdminComment)
                .map(BookingComment::getCheckAgainOn)
                .filter(java.util.Objects::nonNull)
                .filter(date -> !date.isBefore(today))
                .max(Comparator.naturalOrder());
    }

    /** The rules that apply to a person in the list: of the selected Bezirk, or of their own one for all Bezirke. */
    private final class RulesOfUser {

        private final Bezirk selectedBezirk;
        private final Map<UUID, CategoryRules> byBezirk = new java.util.HashMap<>();

        private RulesOfUser(Bezirk selectedBezirk) {
            this.selectedBezirk = selectedBezirk;
        }

        /** Null for someone without a Bezirk. */
        private CategoryRules of(User user) {
            Bezirk bezirk = selectedBezirk != null ? selectedBezirk : user.getBezirk();
            return bezirk == null ? null : byBezirk.computeIfAbsent(bezirk.getId(), id -> categoryService.rules(bezirk));
        }
    }

    /**
     * The Bezirk requires a Fairteiler visit, the person is not verified yet and did all other EinAbs, but none of
     * their past EinAbs was a Fairteiler visit.
     */
    private boolean isFairteilerVisitNotDone(User user, RulesOfUser rulesOfUser, List<Slot> bookings) {
        CategoryRules rules = rulesOfUser.of(user);
        if (rules == null || !rules.visitRequired() || user.isVerified()) {
            return false;
        }
        CategoryRules.State past = rules.pastState(bookings, Instant.now());
        return !past.bookings().isEmpty() && past.completeWithoutVisit() && !past.visitDone();
    }

    /** Like {@link #isFairteilerVisitNotDone}, and no EinAb with the visit is booked either. */
    private boolean isFairteilerMissing(User user, RulesOfUser rules, List<Slot> bookings) {
        return isFairteilerVisitNotDone(user, rules, bookings) && !rules.of(user).state(bookings).visitDone();
    }

    /** An admin still has to act: not verified yet, not waiting for the user, no verification message sent yet, no missing Fairteiler visit. */
    private boolean isOpenTodo(User user,
                               RulesOfUser rules,
                               Map<UUID, List<Slot>> bookingsByUser,
                               Map<UUID, List<BookingComment>> commentsByUser,
                               LocalDate today) {
        return !user.isVerified()
                && user.getVerificationMessageSentAt() == null
                && waitingUntil(commentsByUser.getOrDefault(user.getId(), List.of()), today).isEmpty()
                && !isFairteilerVisitNotDone(user, rules, bookingsByUser.getOrDefault(user.getId(), List.of()));
    }

    /**
     * "Probleme": the person needs someone to act (Fairteiler visit or a comment missing, or the same category twice
     * although the Bezirk allows each category only once).
     */
    private boolean hasProblem(User user,
                               RulesOfUser rules,
                               Map<UUID, List<Slot>> bookingsByUser,
                               Map<UUID, List<BookingComment>> commentsByUser) {
        List<Slot> bookings = bookingsByUser.getOrDefault(user.getId(), List.of());
        return isFairteilerMissing(user, rules, bookings)
                || isCommentMissing(user, rules, bookings, commentsByUser.getOrDefault(user.getId(), List.of()))
                || !duplicateCategories(user, rules, bookings).isEmpty()
                || !duplicateTeachers(user, rules, bookings).isEmpty();
    }

    /**
     * Names of the EinAb givers the person has more EinAbs with than the categories allow. Booking enforces the rule, but
     * EinAbs entered afterwards, the import, "Wieder zählen" or changed settings can still lead to this.
     */
    private List<String> duplicateTeachers(User user, RulesOfUser rulesOfUser, List<Slot> bookings) {
        CategoryRules rules = rulesOfUser.of(user);
        return rules == null || user.isVerified() ? List.of() : rules.duplicateTeachers(bookings);
    }

    /** Categories the person has more EinAbs in than count; see {@link #duplicateTeachers} for how this can happen. */
    private List<EinAbCategory> duplicateCategories(User user, RulesOfUser rulesOfUser, List<Slot> bookings) {
        CategoryRules rules = rulesOfUser.of(user);
        return rules == null || user.isVerified() ? List.of() : rules.duplicateCategories(bookings);
    }

    /**
     * Not verified yet and all EinAbs except perhaps the Fairteiler visit are done, but at least one of those EinAbs has
     * no comment yet, so the person cannot become ready to verify.
     */
    private boolean isCommentMissing(User user, RulesOfUser rulesOfUser, List<Slot> bookings, List<BookingComment> comments) {
        CategoryRules rules = rulesOfUser.of(user);
        if (rules == null || user.isVerified()) {
            return false;
        }
        CategoryRules.State past = rules.pastState(bookings, Instant.now());
        return past.completeWithoutVisit() && !allEinAbsCommented(past.bookings(), comments);
    }

    /**
     * Every one of these EinAbs has its own comment (written on that EinAb, by its EinAb-Geber:in or an admin). Admin
     * comments on the person do not count. Older comments that are not linked to an EinAb (from before comments were
     * saved per EinAb) still count for the EinAbs of the EinAb-Geber:in who wrote them.
     */
    private static boolean allEinAbsCommented(List<Slot> einAbs, List<BookingComment> comments) {
        Set<UUID> commentedSlotIds = new HashSet<>();
        Set<UUID> teachersWithUnlinkedComment = new HashSet<>();
        for (BookingComment comment : comments) {
            // A "zählt nicht" reason is no comment on how the EinAb went, also after "Wieder zählen".
            if (comment.isAdminComment() || comment.isNotCountedReason()) {
                continue;
            }
            if (comment.getSlot() != null) {
                commentedSlotIds.add(comment.getSlot().getId());
            } else {
                teachersWithUnlinkedComment.add(comment.getTeacher().getId());
            }
        }
        return einAbs.stream().allMatch(slot -> commentedSlotIds.contains(slot.getId())
                || teachersWithUnlinkedComment.contains(slot.getEinAb().getTeacher().getId()));
    }

    /** The "Bereit zum Verifizieren" condition for one user in their own Bezirk (release for a verification date). */
    @Transactional(readOnly = true)
    public boolean isReadyToVerify(User user) {
        Bezirk bezirk = user.getBezirk();
        if (bezirk == null) {
            return false;
        }
        List<User> users = List.of(user);
        return isReadyToVerify(user, new RulesOfUser(bezirk), groupBookings(users, bezirk, false), groupComments(users));
    }

    /**
     * The "Bereit zum Verifizieren" condition: all EinAbs the Bezirk asks for are done, including the Fairteiler visit
     * where it is required, and each past EinAb has its own comment.
     */
    private boolean isReadyToVerify(User user,
                                    RulesOfUser rulesOfUser,
                                    Map<UUID, List<Slot>> bookingsByUser,
                                    Map<UUID, List<BookingComment>> commentsByUser) {
        CategoryRules rules = rulesOfUser.of(user);
        if (rules == null) {
            return false;
        }
        CategoryRules.State past = rules.pastState(bookingsByUser.getOrDefault(user.getId(), List.of()), Instant.now());
        return past.complete()
                && allEinAbsCommented(past.bookings(), commentsByUser.getOrDefault(user.getId(), List.of()));
    }

    public record TeacherGrantResult(User user, boolean created, boolean alreadyTeacher) {
    }

    public record UserPermissions(boolean canGiveEinAbs, boolean canManageUsers, boolean canUseAutomations,
                                  boolean canSeeUserPickupCountGrouping,
                                  boolean canSeeAllAutomationDecisions, boolean canManageSurveys,
                                  boolean canManageStorePortals) {
    }

    public record AdminUsersView(Page<User> users,
                                 Map<UUID, List<Slot>> bookingsByUser,
                                 Map<UUID, List<BookingCancellation>> cancellationsByUser,
                                 Map<UUID, List<BookingComment>> commentsByUser,
                                 Set<UUID> readyToVerifyUserIds,
                                 Map<UUID, LocalDate> waitingUntilByUser,
                                 Set<UUID> fairteilerMissingUserIds,
                                 Set<UUID> commentMissingUserIds,
                                 Map<UUID, List<EinAbCategory>> duplicateCategoriesByUser,
                                 Map<UUID, List<String>> duplicateTeachersByUser) {
    }
}
