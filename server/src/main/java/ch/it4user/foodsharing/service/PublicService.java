package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.EinAbCategory;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.entity.Slot;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.domain.enumtype.SlotStatus;
import ch.it4user.foodsharing.repository.SlotRepository;
import ch.it4user.foodsharing.repository.UserRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class PublicService {

    private static final Set<SlotStatus> ACTIVE_BOOKING_STATUSES = Set.of(SlotStatus.BOOKED, SlotStatus.DONE);
    private static final Set<SlotStatus> EINAB_UPDATE_NOTIFICATION_STATUSES = Set.of(SlotStatus.BOOKED);

    private static final UUID NO_CATEGORY = new UUID(0, 0);

    private final SlotRepository slotRepository;
    private final UserRepository userRepository;
    private final BezirkCategoryService categoryService;
    private final BezirkService bezirkService;
    private final BookingUserService bookingUserService;
    private final FoodsharingMessageService messageService;
    private final MessageTemplateService messageTemplateService;
    private final AppProperties appProperties;
    private final OnboardingService onboardingService;

    public PublicService(SlotRepository slotRepository,
                         UserRepository userRepository,
                         BezirkCategoryService categoryService,
                         BezirkService bezirkService,
                         BookingUserService bookingUserService,
                         FoodsharingMessageService messageService,
                         MessageTemplateService messageTemplateService,
                         AppProperties appProperties,
                         OnboardingService onboardingService) {
        this.onboardingService = onboardingService;
        this.slotRepository = slotRepository;
        this.userRepository = userRepository;
        this.categoryService = categoryService;
        this.bezirkService = bezirkService;
        this.bookingUserService = bookingUserService;
        this.messageService = messageService;
        this.messageTemplateService = messageTemplateService;
        this.appProperties = appProperties;
    }

    public Page<Slot> findAvailableSlots(String bezirkSlug,
                                         String search,
                                         UUID categoryId,
                                         Boolean visitFairteiler,
                                         int page,
                                         int size,
                                         User bookingUser) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        CategoryRules rules = categoryService.rules(bezirk);
        CategoryRules.State state = bookingUser == null
                ? null
                : rules.state(slotRepository.findAllCountingBookings(bookingUser, bezirk));
        Collection<EinAbCategory> bookable = state == null ? rules.categoriesWithPlaces() : state.categoriesWithBookablePlaces();
        Collection<EinAbCategory> withoutVisit = state == null ? bookable : state.categoriesWithBookablePlacesWithoutVisit();
        return slotRepository.findAvailableSlots(
                bezirk,
                normalizeSearch(search),
                ids(bookable, categoryId),
                ids(withoutVisit, categoryId),
                ids(rules.visitCategory().stream().toList(), null),
                visitFairteiler,
                bookingUser,
                PageRequest.of(Math.max(page, 0), normalizeSize(size)));
    }

    /** Ids for an SQL "in", limited to the chosen category. Never empty: an id that does not exist matches nothing. */
    private static List<UUID> ids(Collection<EinAbCategory> categories, UUID onlyCategoryId) {
        List<UUID> ids = categories.stream()
                .map(EinAbCategory::getId)
                .filter(id -> onlyCategoryId == null || id.equals(onlyCategoryId))
                .toList();
        return ids.isEmpty() ? List.of(NO_CATEGORY) : ids;
    }

    @Transactional
    public Slot bookSlot(String bezirkSlug, UUID slotId, String foodsharingId, LanguageCode language) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        User bookingUser = bookingUserService.getOrCreate(foodsharingId, language, bezirk);
        if (!bookingUser.isActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, ApiErrorCode.BOOKING_USER_DISABLED);
        }
        bookingUserService.assignToBezirk(bookingUser, bezirk);
        // Booking is normal app use: only after the privacy consent and the Bezirk info step.
        onboardingService.requireCompleted(bookingUser);

        // Two bookings of the same person at the same time must not both take the last place of a group.
        userRepository.findByIdForUpdate(bookingUser.getId());
        Slot slot = slotRepository.findForUpdateByIdAndBezirk(slotId, bezirk)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.SLOT_NOT_FOUND));
        // The list hides EinAbs that have started, but a page opened earlier may still show them.
        if (slot.getStatus() != SlotStatus.AVAILABLE || !slot.getEinAb().getStartDateTime().isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.SLOT_NOT_AVAILABLE);
        }
        if (slotRepository.existsByBookingUserAndStatusInAndEinAb(
                bookingUser, ACTIVE_BOOKING_STATUSES, slot.getEinAb())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.USER_ALREADY_BOOKED_IN_EINAB);
        }
        CategoryRules.State state = categoryService.rules(bezirk)
                .state(slotRepository.findAllCountingBookings(bookingUser, bezirk));
        CategoryRules.Refusal refusal = state.refusal(slot.getEinAb(), slot.getTeacher());
        if (refusal != null) {
            throw new ApiException(HttpStatus.CONFLICT, switch (refusal) {
                case CATEGORY_DELETED -> ApiErrorCode.CATEGORY_DISABLED;
                case VISIT_ALREADY_PLANNED -> ApiErrorCode.FAIRTEILER_VISIT_ALREADY_PLANNED;
                case SAME_TEACHER -> ApiErrorCode.USER_ALREADY_BOOKED_WITH_TEACHER;
                case CATEGORY_USED -> ApiErrorCode.USER_ALREADY_BOOKED_IN_CATEGORY;
                case GROUP_COMPLETE -> ApiErrorCode.USER_BOOKING_LIMIT_REACHED;
                case VISIT_IMPOSSIBLE -> ApiErrorCode.FAIRTEILER_VISIT_REQUIRED_FOR_THIRD_EINAB;
            });
        }
        if (!state.hasExperienceFor(slot.getEinAb())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.MINIMUM_PICKUP_COUNT_NOT_REACHED);
        }

        slot.setBookingUser(bookingUser);
        slot.setStatus(SlotStatus.BOOKED);
        slot.setBookedAt(Instant.now());
        if (slot.getEinAb().isOnline()) {
            Slot nextOnlineSlot = new Slot();
            nextOnlineSlot.setEinAb(slot.getEinAb());
            nextOnlineSlot.setTeacher(slot.getEinAb().getTeacher());
            nextOnlineSlot.setStatus(SlotStatus.AVAILABLE);
            slotRepository.save(nextOnlineSlot);
        }
        sendBookingConfirmationMessage(slot);
        sendTeacherBookingConfirmationMessage(slot);
        return slot;
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String normalizeSearch(String value) {
        String normalized = normalize(value);
        return normalized == null ? null : "%" + normalized.toLowerCase() + "%";
    }

    private void sendBookingConfirmationMessage(Slot slot) {
        String manageUrl = appProperties.getFrontend().getBaseUrl()
                + "/bezirke/" + slot.getEinAb().getBezirk().getSlug()
                + "/my-bookings";
        LanguageCode language = slot.getBookingUser().getPreferredLanguage();
        messageService.send(
                slot.getBookingUser().getFoodsharingId(),
                messageTemplateService.bookingConfirmationSubject(language),
                messageTemplateService.bookingConfirmationBody(language, slot, manageUrl));
    }

    private void sendTeacherBookingConfirmationMessage(Slot slot) {
        User teacher = slot.getTeacher();
        LanguageCode language = teacher.getPreferredLanguage();
        String teacherDashboardUrl = appProperties.getFrontend().getBaseUrl()
                + "/bezirke/" + slot.getEinAb().getBezirk().getSlug()
                + "/teacher";
        messageService.send(
                teacher.getFoodsharingId(),
                messageTemplateService.teacherBookingConfirmationSubject(language),
                messageTemplateService.teacherBookingConfirmationBody(language, slot, teacherDashboardUrl));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleEinAbUpdated(EinAbUpdatedEvent event) {
        Set<UUID> notifiedBookingUsers = new HashSet<>();
        for (Slot slot : slotRepository.findAllByEinAbIdAndStatusIn(event.einAbId(), EINAB_UPDATE_NOTIFICATION_STATUSES)) {
            User bookingUser = slot.getBookingUser();
            if (bookingUser == null || !notifiedBookingUsers.add(bookingUser.getId())) {
                continue;
            }
            LanguageCode language = bookingUser.getPreferredLanguage() == null
                    ? LanguageCode.DE
                    : bookingUser.getPreferredLanguage();
            messageService.send(
                    bookingUser.getFoodsharingId(),
                    messageTemplateService.einAbUpdatedSubject(language),
                    messageTemplateService.einAbUpdatedBody(language, slot));
        }
    }

    private int normalizeSize(int size) {
        return Math.min(Math.max(size, 1), 100);
    }
}
