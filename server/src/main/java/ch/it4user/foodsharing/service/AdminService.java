package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.BookingCancellation;
import ch.it4user.foodsharing.domain.entity.BookingComment;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.entity.EinAb;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.domain.entity.Slot;
import ch.it4user.foodsharing.domain.enumtype.SlotStatus;
import ch.it4user.foodsharing.repository.BookingCancellationRepository;
import ch.it4user.foodsharing.repository.BookingCommentRepository;
import ch.it4user.foodsharing.repository.EinAbRepository;
import ch.it4user.foodsharing.repository.UserRepository;
import ch.it4user.foodsharing.repository.SlotRepository;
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

    private final TeacherService teacherService;
    private final BezirkService bezirkService;
    private final BookingUserService bookingUserService;
    private final SlotRepository slotRepository;
    private final UserRepository userRepository;
    private final BookingCommentRepository bookingCommentRepository;
    private final BookingCancellationRepository bookingCancellationRepository;
    private final EinAbRepository einAbRepository;
    private final FoodsharingMessageService foodsharingMessageService;
    private final MessageTemplateService messageTemplateService;
    private final UserRefreshQueueService userRefreshQueueService;

    public AdminService(TeacherService teacherService,
                        BezirkService bezirkService,
                        BookingUserService bookingUserService,
                        SlotRepository slotRepository,
                        UserRepository userRepository,
                        BookingCommentRepository bookingCommentRepository,
                        BookingCancellationRepository bookingCancellationRepository,
                        EinAbRepository einAbRepository,
                        FoodsharingMessageService foodsharingMessageService,
                        MessageTemplateService messageTemplateService,
                        UserRefreshQueueService userRefreshQueueService) {
        this.teacherService = teacherService;
        this.bezirkService = bezirkService;
        this.bookingUserService = bookingUserService;
        this.slotRepository = slotRepository;
        this.userRepository = userRepository;
        this.bookingCommentRepository = bookingCommentRepository;
        this.bookingCancellationRepository = bookingCancellationRepository;
        this.einAbRepository = einAbRepository;
        this.foodsharingMessageService = foodsharingMessageService;
        this.messageTemplateService = messageTemplateService;
        this.userRefreshQueueService = userRefreshQueueService;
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
                ch.it4user.foodsharing.domain.enumtype.EinAbCategory.valueOf(request.getCategory().getValue()),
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
        List<User> users = allBezirke
                ? userRepository.findAllWithBezirk()
                : unassigned
                ? userRepository.findAllWithoutActiveBezirk()
                : userRepository.findAllByBezirk(bezirk);
        Map<UUID, List<Slot>> bookingsByUser = groupBookings(users, bezirk, allBezirke);
        Map<UUID, List<BookingComment>> commentsByUser = groupComments(users);
        LocalDate today = LocalDate.now(ZURICH);
        Instant recentSince = Instant.now().minus(RECENT_ACTIVITY_DAYS, java.time.temporal.ChronoUnit.DAYS);
        List<User> sortedUsers = users.stream()
                .filter(user -> matchesSearch(user, normalizedSearch))
                .filter(user -> !activeOnly || user.isActive())
                .filter(user -> !recentlyActiveOnly
                        || isRecentlyActive(user, bookingsByUser.getOrDefault(user.getId(), List.of()), recentSince))
                .filter(user -> !unverifiedOnly || !user.isVerified())
                .filter(user -> !verifiedOnly || user.isVerified())
                .filter(user -> !threePickupsOnly || isReadyToVerify(user, bezirk, bookingsByUser, commentsByUser))
                .filter(user -> !openTodosOnly || isOpenTodo(user, bezirk, bookingsByUser, commentsByUser, today))
                .filter(user -> !problemsOnly || hasProblem(user, bezirk, bookingsByUser, commentsByUser))
                .filter(user -> verifiedWithin(user, verifiedFrom, verifiedTo))
                .sorted(Comparator
                        .comparing((User user) -> latestPickupAt(bookingsByUser.getOrDefault(user.getId(), List.of())),
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(User::getCreatedAt, Comparator.reverseOrder()))
                .toList();
        int fromIndex = Math.min(safePage * safeSize, sortedUsers.size());
        int toIndex = Math.min(fromIndex + safeSize, sortedUsers.size());
        Page<User> bookingUsers = new org.springframework.data.domain.PageImpl<>(
                sortedUsers.subList(fromIndex, toIndex),
                org.springframework.data.domain.PageRequest.of(safePage, safeSize),
                sortedUsers.size());
        // Same check as the "Bereit zum Verifizieren" filter, so the list only offers Verifizieren where the filter would show the user.
        Set<UUID> readyToVerifyUserIds = bookingUsers.getContent().stream()
                .filter(user -> isReadyToVerify(user, bezirk, bookingsByUser, commentsByUser))
                .map(User::getId)
                .collect(Collectors.toSet());
        Map<UUID, LocalDate> waitingUntilByUser = new java.util.HashMap<>();
        Set<UUID> fairteilerMissingUserIds = new HashSet<>();
        Set<UUID> commentMissingUserIds = new HashSet<>();
        Map<UUID, Set<ch.it4user.foodsharing.domain.enumtype.EinAbCategory>> duplicateCategoriesByUser = new java.util.HashMap<>();
        Map<UUID, List<String>> duplicateTeachersByUser = new java.util.HashMap<>();
        for (User user : bookingUsers.getContent()) {
            waitingUntil(commentsByUser.getOrDefault(user.getId(), List.of()), today)
                    .ifPresent(until -> waitingUntilByUser.put(user.getId(), until));
            if (isFairteilerMissing(user, bezirk, bookingsByUser.getOrDefault(user.getId(), List.of()))) {
                fairteilerMissingUserIds.add(user.getId());
            }
            if (isCommentMissing(user, bezirk, bookingsByUser.getOrDefault(user.getId(), List.of()),
                    commentsByUser.getOrDefault(user.getId(), List.of()))) {
                commentMissingUserIds.add(user.getId());
            }
            Set<ch.it4user.foodsharing.domain.enumtype.EinAbCategory> duplicates =
                    duplicateCategories(user, bezirk, bookingsByUser.getOrDefault(user.getId(), List.of()));
            if (!duplicates.isEmpty()) {
                duplicateCategoriesByUser.put(user.getId(), duplicates);
            }
            List<String> duplicateTeachers = duplicateTeachers(user, bezirk, bookingsByUser.getOrDefault(user.getId(), List.of()));
            if (!duplicateTeachers.isEmpty()) {
                duplicateTeachersByUser.put(user.getId(), duplicateTeachers);
            }
        }
        Map<UUID, List<BookingCancellation>> cancellationsByUser = groupCancellations(bookingUsers.getContent(), bezirk, allBezirke);
        return new AdminUsersView(bookingUsers, bookingsByUser, cancellationsByUser, commentsByUser, readyToVerifyUserIds,
                waitingUntilByUser, fairteilerMissingUserIds, commentMissingUserIds, duplicateCategoriesByUser,
                duplicateTeachersByUser);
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

    private boolean matchesSearch(User user, String search) {
        return search.isBlank()
                || user.getName().toLowerCase(Locale.ROOT).contains(search)
                || user.getFoodsharingId().toLowerCase(Locale.ROOT).contains(search);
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

    /**
     * The Bezirk requires a Fairteiler visit, the person is not verified yet and has reached the Bezirk's EinAb limit
     * with past EinAbs, but none of their past EinAbs included a Fairteiler visit.
     */
    private boolean isFairteilerMissing(User user, Bezirk selectedBezirk, List<Slot> bookings) {
        Bezirk bezirk = selectedBezirk != null ? selectedBezirk : user.getBezirk();
        if (!fairteilerRequired(bezirk) || user.isVerified()) {
            return false;
        }
        Instant now = Instant.now();
        return countedPastEinAbs(bookings, bezirk, now).size() >= requiredDonePickups(user, selectedBezirk)
                && !hasPastFairteilerVisit(bookings, now);
    }

    /** Last Foodsharing verification on a day between from and to (both inclusive, Zurich time); no bounds match all. */
    private static boolean verifiedWithin(User user, LocalDate from, LocalDate to) {
        if (from == null && to == null) {
            return true;
        }
        Instant verifiedAt = user.getLastVerifiedAt();
        if (verifiedAt == null) {
            return false;
        }
        LocalDate day = verifiedAt.atZone(ZURICH).toLocalDate();
        return (from == null || !day.isBefore(from)) && (to == null || !day.isAfter(to));
    }

    /** An admin still has to act: not verified yet, not waiting for the user, no verification message sent yet, no missing Fairteiler visit. */
    private boolean isOpenTodo(User user,
                               Bezirk selectedBezirk,
                               Map<UUID, List<Slot>> bookingsByUser,
                               Map<UUID, List<BookingComment>> commentsByUser,
                               LocalDate today) {
        return !user.isVerified()
                && user.getVerificationMessageSentAt() == null
                && waitingUntil(commentsByUser.getOrDefault(user.getId(), List.of()), today).isEmpty()
                && !isFairteilerMissing(user, selectedBezirk, bookingsByUser.getOrDefault(user.getId(), List.of()));
    }

    /**
     * "Probleme": the person needs someone to act (Fairteiler visit or a comment missing, or the same category twice
     * although the Bezirk allows each category only once).
     */
    private boolean hasProblem(User user,
                               Bezirk selectedBezirk,
                               Map<UUID, List<Slot>> bookingsByUser,
                               Map<UUID, List<BookingComment>> commentsByUser) {
        List<Slot> bookings = bookingsByUser.getOrDefault(user.getId(), List.of());
        return isFairteilerMissing(user, selectedBezirk, bookings)
                || isCommentMissing(user, selectedBezirk, bookings, commentsByUser.getOrDefault(user.getId(), List.of()))
                || !duplicateCategories(user, selectedBezirk, bookings).isEmpty()
                || !duplicateTeachers(user, selectedBezirk, bookings).isEmpty();
    }

    /**
     * Names of the EinAb givers the person has more than one counting EinAb with (booked or done, past or upcoming, in
     * the Bezirk, without ignored categories) although the Bezirk allows only one EinAb per giver. Booking enforces the
     * rule, but EinAbs entered afterwards, the import, "Wieder zählen" or switching the rule on later can still lead to this.
     */
    private List<String> duplicateTeachers(User user, Bezirk selectedBezirk, List<Slot> bookings) {
        Bezirk bezirk = selectedBezirk != null ? selectedBezirk : user.getBezirk();
        if (bezirk == null || !bezirk.isPreventDuplicateTeacherBookings() || user.isVerified()) {
            return List.of();
        }
        Set<ch.it4user.foodsharing.domain.enumtype.EinAbCategory> ignored = bezirk.getIgnoredCategories();
        Map<User, Long> perTeacher = bookings.stream()
                .filter(slot -> ACTIVE_BOOKING_STATUSES.contains(slot.getStatus()))
                .filter(slot -> slot.getEinAb().getBezirk().getId().equals(bezirk.getId()))
                .filter(slot -> !ignored.contains(slot.getEinAb().getCategory()))
                .map(slot -> slot.getTeacher() != null ? slot.getTeacher() : slot.getEinAb().getTeacher())
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.groupingBy(teacher -> teacher, java.util.LinkedHashMap::new, Collectors.counting()));
        return perTeacher.entrySet().stream()
                .filter(entry -> entry.getValue() > 1)
                .map(entry -> entry.getKey().getName())
                .sorted()
                .toList();
    }

    /**
     * Categories the person has more than one counting EinAb in (booked or done, past or upcoming, in the Bezirk,
     * without ignored categories) although the Bezirk allows each category only once. Booking enforces the rule, but
     * EinAbs entered afterwards, the import, "Wieder zählen" or switching the rule on later can still lead to this.
     */
    private Set<ch.it4user.foodsharing.domain.enumtype.EinAbCategory> duplicateCategories(User user, Bezirk selectedBezirk, List<Slot> bookings) {
        Bezirk bezirk = selectedBezirk != null ? selectedBezirk : user.getBezirk();
        if (bezirk == null || !bezirk.isPreventDuplicateCategoryBookings() || user.isVerified()) {
            return Set.of();
        }
        Set<ch.it4user.foodsharing.domain.enumtype.EinAbCategory> ignored = bezirk.getIgnoredCategories();
        Map<ch.it4user.foodsharing.domain.enumtype.EinAbCategory, Long> perCategory = bookings.stream()
                .filter(slot -> ACTIVE_BOOKING_STATUSES.contains(slot.getStatus()))
                .filter(slot -> slot.getEinAb().getBezirk().getId().equals(bezirk.getId()))
                .filter(slot -> !ignored.contains(slot.getEinAb().getCategory()))
                .collect(Collectors.groupingBy(slot -> slot.getEinAb().getCategory(), Collectors.counting()));
        return perCategory.entrySet().stream()
                .filter(entry -> entry.getValue() > 1)
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(() -> java.util.EnumSet.noneOf(ch.it4user.foodsharing.domain.enumtype.EinAbCategory.class)));
    }

    /**
     * Not verified yet and the Bezirk's EinAb limit is reached with past EinAbs, but at least one of those EinAbs has
     * no comment yet, so the person cannot become ready to verify.
     */
    private boolean isCommentMissing(User user, Bezirk selectedBezirk, List<Slot> bookings, List<BookingComment> comments) {
        if (user.isVerified()) {
            return false;
        }
        Bezirk bezirk = selectedBezirk != null ? selectedBezirk : user.getBezirk();
        List<Slot> counted = countedPastEinAbs(bookings, bezirk, Instant.now());
        return counted.size() >= requiredDonePickups(user, selectedBezirk) && !allEinAbsCommented(counted, comments);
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

    private static boolean fairteilerRequired(Bezirk bezirk) {
        return bezirk != null && bezirk.isRequireFairteilerVisitByThirdEinAb();
    }

    /** Past EinAbs that count (booked or done, start in the past), without the Bezirk's ignored categories. */
    private static List<Slot> countedPastEinAbs(List<Slot> bookings, Bezirk bezirk, Instant now) {
        Set<ch.it4user.foodsharing.domain.enumtype.EinAbCategory> ignored = bezirk == null ? Set.of() : bezirk.getIgnoredCategories();
        return bookings.stream()
                .filter(slot -> ACTIVE_BOOKING_STATUSES.contains(slot.getStatus()))
                .filter(slot -> slot.getEinAb().getStartDateTime().isBefore(now))
                .filter(slot -> !ignored.contains(slot.getEinAb().getCategory()))
                .toList();
    }

    /** A past EinAb with a Fairteiler visit; like the booking rule, it also counts in an ignored category. */
    private static boolean hasPastFairteilerVisit(List<Slot> bookings, Instant now) {
        return bookings.stream()
                .filter(slot -> ACTIVE_BOOKING_STATUSES.contains(slot.getStatus()))
                .filter(slot -> slot.getEinAb().getStartDateTime().isBefore(now))
                .anyMatch(Slot::visitsFairteiler);
    }

    /** Logged in, booked an EinAb or had a booked or done EinAb since the given moment. */
    private boolean isRecentlyActive(User user, List<Slot> bookings, Instant since) {
        if (user.getLastLoginAt() != null && !user.getLastLoginAt().isBefore(since)) {
            return true;
        }
        Instant now = Instant.now();
        return bookings.stream().anyMatch(slot ->
                (slot.getBookedAt() != null && !slot.getBookedAt().isBefore(since))
                        || (slot.getDoneAt() != null && !slot.getDoneAt().isBefore(since))
                        || (ACTIVE_BOOKING_STATUSES.contains(slot.getStatus())
                        && !slot.getEinAb().getStartDateTime().isBefore(since)
                        && slot.getEinAb().getStartDateTime().isBefore(now)));
    }

    private java.time.Instant latestPickupAt(List<Slot> bookings) {
        return bookings.stream()
                .filter(slot -> ACTIVE_BOOKING_STATUSES.contains(slot.getStatus()))
                .map(slot -> slot.getEinAb().getStartDateTime())
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    /** The "Bereit zum Verifizieren" condition for one user in their own Bezirk (release for a verification date). */
    @Transactional(readOnly = true)
    public boolean isReadyToVerify(User user) {
        Bezirk bezirk = user.getBezirk();
        if (bezirk == null) {
            return false;
        }
        List<User> users = List.of(user);
        return isReadyToVerify(user, bezirk, groupBookings(users, bezirk, false), groupComments(users));
    }

    /**
     * The "Bereit zum Verifizieren" condition: enough past EinAbs (as many as the Bezirk's limit, without ignored
     * categories), each with its own comment, and a past Fairteiler visit when the Bezirk requires one.
     */
    private boolean isReadyToVerify(User user,
                                    Bezirk selectedBezirk,
                                    Map<UUID, List<Slot>> bookingsByUser,
                                    Map<UUID, List<BookingComment>> commentsByUser) {
        Bezirk bezirk = selectedBezirk != null ? selectedBezirk : user.getBezirk();
        List<Slot> bookings = bookingsByUser.getOrDefault(user.getId(), List.of());
        Instant now = Instant.now();
        List<Slot> counted = countedPastEinAbs(bookings, bezirk, now);
        if (counted.size() < requiredDonePickups(user, selectedBezirk)) {
            return false;
        }
        if (fairteilerRequired(bezirk) && !hasPastFairteilerVisit(bookings, now)) {
            return false;
        }
        return allEinAbsCommented(counted, commentsByUser.getOrDefault(user.getId(), List.of()));
    }

    /**
     * The Bezirk's booking limit (maxActiveBookingsPerUser): the selected Bezirk, or the
     * user's own Bezirk when listing all Bezirke. Falls back to the default of 3.
     */
    private int requiredDonePickups(User user, Bezirk selectedBezirk) {
        Bezirk bezirk = selectedBezirk != null ? selectedBezirk : user.getBezirk();
        return bezirk == null ? 3 : Math.max(1, bezirk.getMaxActiveBookingsPerUser());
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
                                 Map<UUID, Set<ch.it4user.foodsharing.domain.enumtype.EinAbCategory>> duplicateCategoriesByUser,
                                 Map<UUID, List<String>> duplicateTeachersByUser) {
    }
}
