package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.CleaningStoreInvite;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.repository.BezirkRepository;
import ch.it4user.foodsharing.repository.NotificationSubscriptionRepository;
import ch.it4user.foodsharing.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class BookingUserService {

    private static final Logger log = LoggerFactory.getLogger(BookingUserService.class);

    private final UserRepository bookingUserRepository;
    private final BezirkRepository bezirkRepository;
    private final FoodsharingClient foodsharingClient;
    private final NotificationSubscriptionRepository notificationSubscriptionRepository;
    private final FoodsharingMessageService messageService;
    private final MessageTemplateService messageTemplateService;

    public BookingUserService(UserRepository bookingUserRepository,
                              BezirkRepository bezirkRepository,
                              FoodsharingClient foodsharingClient,
                              NotificationSubscriptionRepository notificationSubscriptionRepository,
                              FoodsharingMessageService messageService,
                              MessageTemplateService messageTemplateService) {
        this.bookingUserRepository = bookingUserRepository;
        this.bezirkRepository = bezirkRepository;
        this.foodsharingClient = foodsharingClient;
        this.notificationSubscriptionRepository = notificationSubscriptionRepository;
        this.messageService = messageService;
        this.messageTemplateService = messageTemplateService;
    }

    /** A Foodsharing verification this recent still gets the Bezirk's verified message and invite. */
    private static final Duration RECENT_VERIFICATION = Duration.ofDays(90);

    @Transactional
    public User getOrCreate(String foodsharingId, LanguageCode language, Bezirk selectedBezirk) {
        String normalizedFoodsharingId = normalizeFoodsharingId(foodsharingId);
        Bezirk userBezirk = bookingUserRepository.findByFoodsharingIdIgnoreCase(normalizedFoodsharingId)
                .map(User::getBezirk)
                .orElse(selectedBezirk);
        FoodsharingUserInfo foodsharingUser = foodsharingClient.getUser(
                normalizedFoodsharingId,
                userBezirk);
        User bookingUser = bookingUserRepository.findByFoodsharingIdIgnoreCaseForUpdate(normalizedFoodsharingId)
                .orElseGet(() -> createUserWithIdentityLock(normalizedFoodsharingId));
        // Generated demo accounts keep the name they got at creation (Foodsharing is never asked for them).
        if (foodsharingUser.name() != null) {
            bookingUser.setName(foodsharingUser.name());
        }
        if (foodsharingUser.phoneNumber() != null) {
            bookingUser.setPhoneNumber(foodsharingUser.phoneNumber());
        }
        applyVerification(bookingUser, foodsharingUser);
        bookingUser.setPreferredLanguage(language);
        return bookingUser;
    }

    /**
     * Finds or creates the user without asking Foodsharing (used by bulk imports, which refresh the user data slowly
     * in the background afterwards). A new user is named after its Foodsharing ID until that refresh ran.
     */
    @Transactional
    public User getOrCreateWithoutLookup(String foodsharingId, Bezirk bezirk) {
        String normalizedFoodsharingId = normalizeFoodsharingId(foodsharingId);
        User bookingUser = bookingUserRepository.findByFoodsharingIdIgnoreCaseForUpdate(normalizedFoodsharingId)
                .orElseGet(() -> createUserWithIdentityLock(normalizedFoodsharingId));
        assignToBezirk(bookingUser, bezirk);
        return bookingUser;
    }

    public void assignToBezirk(User bookingUser, Bezirk bezirk) {
        // People of a disabled Bezirk move to the Bezirk they use next (login, booking, assignment by an admin).
        if (bookingUser.getBezirk() == null || !bookingUser.getBezirk().isActive()) {
            bookingUser.setBezirk(bezirk);
            notifyIfRecentlyVerified(bookingUser);
            return;
        }
        if (!bookingUser.getBezirk().getId().equals(bezirk.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.USER_BEZIRK_MISMATCH);
        }
    }

    public User getByFoodsharingId(String foodsharingId) {
        return bookingUserRepository.findByFoodsharingIdIgnoreCaseAndActiveTrue(normalizeFoodsharingId(foodsharingId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
    }

    @Transactional
    public User refreshUserData(UUID bookingUserId) {
        User bookingUser = bookingUserRepository.findWithBezirkById(bookingUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        FoodsharingUserInfo foodsharingUser = foodsharingClient.getUser(
                bookingUser.getFoodsharingId(), bookingUser.getBezirk());
        // Generated demo accounts keep the name they got at creation (Foodsharing is never asked for them).
        if (foodsharingUser.name() != null) {
            bookingUser.setName(foodsharingUser.name());
        }
        if (foodsharingUser.phoneNumber() != null) {
            bookingUser.setPhoneNumber(foodsharingUser.phoneNumber());
        }
        applyVerification(bookingUser, foodsharingUser);
        return bookingUser;
    }

    /**
     * Verifies the user in einab.ch (admin action or attended verification date). The first time, the Bezirk's
     * settings decide whether the person gets the verified message and joins the cleaning store team. A Foodsharing
     * sync does the same for verifications of the last 90 days ({@link #applyVerification}).
     */
    @Transactional
    public User verify(UUID bookingUserId) {
        User bookingUser = bookingUserRepository.findWithBezirkById(bookingUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        bookingUser.setVerified(true);
        notificationSubscriptionRepository.deactivateByUser(bookingUser);
        if (bookingUser.getVerifiedNotifiedAt() == null) {
            bookingUser.setVerifiedNotifiedAt(Instant.now());
            onVerified(bookingUser);
        }
        return bookingUser;
    }

    /**
     * The Bezirk's actions for a newly verified person. They reach Foodsharing, which a rollback cannot undo, so they
     * run once the verification is saved.
     */
    private void onVerified(User user) {
        Bezirk bezirk = user.getBezirk();
        if (bezirk == null) {
            return;
        }
        boolean invite = bezirk.getVerificationCleaningStoreInvite() == CleaningStoreInvite.ON_VERIFIED;
        boolean message = bezirk.isVerifiedMessageEnabled();
        if (!invite && !message) {
            return;
        }
        LanguageCode language = user.getPreferredLanguage() == null ? LanguageCode.DE : user.getPreferredLanguage();
        String subject = messageTemplateService.verifiedSubject(language);
        String body = messageTemplateService.verifiedBody(language, user, bezirk.verifiedMessage(language));
        String foodsharingId = user.getFoodsharingId();
        afterCommit(() -> {
            if (invite) {
                log.info("Cleaning store team for verified user {}: {}", foodsharingId, addToCleaningStoreTeam(user));
            }
            if (message) {
                try {
                    messageService.send(foodsharingId, subject, body);
                } catch (RuntimeException ex) {
                    log.warn("Could not send the verified message to Foodsharing user {}: {}", foodsharingId, ex.getMessage());
                }
            }
        });
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    /**
     * Removes the verification manually. A later sync with Foodsharing that reports the user as verified sets it again.
     */
    @Transactional
    public User unverify(UUID bookingUserId) {
        User bookingUser = bookingUserRepository.findWithBezirkById(bookingUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        bookingUser.setVerified(false);
        return bookingUser;
    }

    /**
     * Outcome of inviting a person to the team of the Bezirk's cleaning store. {@code ADDED}: they have an open
     * invitation, new or from before, and join once they accept it on Foodsharing.
     */
    public enum CleaningStoreTeam { ADDED, ALREADY_MEMBER, FAILED, NOT_CONFIGURED, SKIPPED }

    /** {@code messageSent}: whether the person got a message from this action (only the release reports it). */
    public record VerificationMessageSentResult(User user, CleaningStoreTeam cleaningStoreTeam, boolean messageSent) {

        public VerificationMessageSentResult(User user, CleaningStoreTeam cleaningStoreTeam) {
            this(user, cleaningStoreTeam, false);
        }

        public VerificationMessageSentResult withMessageSent() {
            return new VerificationMessageSentResult(user, cleaningStoreTeam, true);
        }
    }

    /**
     * Release without a message (the Bezirk switched it off): no "message sent" mark, but with ON_RELEASE the person
     * is still invited to the cleaning store team.
     */
    @Transactional
    public CleaningStoreTeam inviteOnRelease(User user) {
        Bezirk bezirk = user.getBezirk();
        if (bezirk == null || bezirk.getVerificationCleaningStoreInvite() != CleaningStoreInvite.ON_RELEASE) {
            return CleaningStoreTeam.SKIPPED;
        }
        return addToCleaningStoreTeam(user);
    }

    /**
     * Marks (or unmarks) that an admin sent the user a message about the verification. When newly marked, the person
     * is also invited to the team of the Bezirk's cleaning store, so they can book cleanings once they accept. A
     * failure there does not undo the mark; the admin sees the outcome and can invite the person by hand.
     */
    @Transactional
    public VerificationMessageSentResult setVerificationMessageSent(UUID bookingUserId, boolean sent) {
        User bookingUser = bookingUserRepository.findWithBezirkById(bookingUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        if (!sent) {
            bookingUser.setVerificationMessageSentAt(null);
            return new VerificationMessageSentResult(bookingUser, CleaningStoreTeam.SKIPPED);
        }
        if (bookingUser.getVerificationMessageSentAt() != null) {
            return new VerificationMessageSentResult(bookingUser, CleaningStoreTeam.SKIPPED);
        }
        bookingUser.setVerificationMessageSentAt(Instant.now());
        Bezirk bezirk = bookingUser.getBezirk();
        if (bezirk != null && bezirk.getVerificationCleaningStoreInvite() != CleaningStoreInvite.ON_RELEASE) {
            return new VerificationMessageSentResult(bookingUser, CleaningStoreTeam.SKIPPED);
        }
        return new VerificationMessageSentResult(bookingUser, addToCleaningStoreTeam(bookingUser));
    }

    private CleaningStoreTeam addToCleaningStoreTeam(User user) {
        Bezirk bezirk = user.getBezirk();
        Long storeId = bezirk == null ? null : bezirk.getCleaningStoreId();
        if (storeId == null) {
            return CleaningStoreTeam.NOT_CONFIGURED;
        }
        try {
            if (foodsharingClient.isStoreMember(bezirk, storeId, user.getFoodsharingId())) {
                return CleaningStoreTeam.ALREADY_MEMBER;
            }
            if (foodsharingClient.hasStoreInvitation(bezirk, storeId, user.getFoodsharingId())) {
                return CleaningStoreTeam.ADDED;
            }
            return foodsharingClient.inviteStoreMember(bezirk, storeId, user.getFoodsharingId())
                    ? CleaningStoreTeam.ADDED
                    : CleaningStoreTeam.FAILED;
        } catch (RuntimeException ex) {
            log.warn("Could not invite Foodsharing user {} to cleaning store {}: {}", user.getFoodsharingId(), storeId, ex.getMessage());
            return CleaningStoreTeam.FAILED;
        }
    }

    /**
     * Takes over the verification state reported by Foodsharing. An unknown state leaves the flag untouched, so a
     * manual verification is only reset when Foodsharing reports that the verification was revoked. A user who is
     * verified afterwards no longer needs the notifications for new EinAbs, so those are switched off.
     */
    public void applyVerification(User user, FoodsharingUserInfo userInfo) {
        if (userInfo == null) {
            return;
        }
        if (userInfo.verified() != null) {
            user.setVerified(userInfo.verified());
        }
        if (user.isVerified() && user.getId() != null) {
            notificationSubscriptionRepository.deactivateByUser(user);
        }
        if (userInfo.lastVerificationDate() != null
                && (user.getLastVerifiedAt() == null || userInfo.lastVerificationDate().isAfter(user.getLastVerifiedAt()))) {
            user.setLastVerifiedAt(userInfo.lastVerificationDate());
        }
        notifyIfRecentlyVerified(user);
    }

    /**
     * Runs the Bezirk's actions for a verification Foodsharing reports, but only when it is recent: people verified
     * long ago get no message on their next login or when a bulk import picks them up. Without a Bezirk yet (first
     * login) it waits until the person has one.
     */
    private void notifyIfRecentlyVerified(User user) {
        if (!user.isVerified() || user.getVerifiedNotifiedAt() != null || user.getBezirk() == null
                || user.getLastVerifiedAt() == null
                || user.getLastVerifiedAt().isBefore(Instant.now().minus(RECENT_VERIFICATION))) {
            return;
        }
        user.setVerifiedNotifiedAt(Instant.now());
        onVerified(user);
    }

    @Transactional
    public User disable(UUID bookingUserId) {
        User bookingUser = bookingUserRepository.findWithBezirkById(bookingUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        bookingUser.setActive(false);
        return bookingUser;
    }

    @Transactional
    public User enable(UUID bookingUserId) {
        User bookingUser = bookingUserRepository.findWithBezirkById(bookingUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        bookingUser.setActive(true);
        return bookingUser;
    }

    private String normalizeFoodsharingId(String foodsharingId) {
        String normalized = foodsharingId == null ? "" : foodsharingId.trim();
        if (!normalized.matches("\\d+")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED);
        }
        return normalized;
    }

    private User createUserWithIdentityLock(String normalizedFoodsharingId) {
        bezirkRepository.findFirstByOrderBySortOrderAscIdAsc()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BEZIRK_NOT_FOUND));
        return bookingUserRepository.findByFoodsharingIdIgnoreCaseForUpdate(normalizedFoodsharingId)
                .orElseGet(() -> {
                    User bookingUser = new User();
                    bookingUser.setFoodsharingId(normalizedFoodsharingId);
                    bookingUser.setName(normalizedFoodsharingId);
                    bookingUser.setActive(true);
                    return bookingUserRepository.saveAndFlush(bookingUser);
                });
    }
}
