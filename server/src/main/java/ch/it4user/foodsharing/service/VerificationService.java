package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.entity.Verification;
import ch.it4user.foodsharing.domain.entity.VerificationBooking;
import ch.it4user.foodsharing.domain.entity.VerificationImage;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.repository.UserRepository;
import ch.it4user.foodsharing.repository.VerificationBookingRepository;
import ch.it4user.foodsharing.repository.VerificationImageRepository;
import ch.it4user.foodsharing.repository.VerificationRepository;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verification dates of a Bezirk (feature flag {@link Bezirk#isVerificationsEnabled()}).
 * <p>
 * Admins post dates with a maximum number of participants. Once a newcomer is "Bereit zum Verifizieren"
 * (EinAbs, Fairteiler visit, comments), an admin releases them ({@link User#getVerificationAllowedAt()}): they get a
 * Foodsharing message and see "Freie Verifikationen" instead of "Freie EinAbs". A released user books at most one
 * date; after the date an admin records the attendance, and attending verifies the user. A date marked as missed
 * frees the user to book another one.
 */
@Service
public class VerificationService {

    static final int MAX_PARTICIPANTS = 200;
    private static final int MAX_LOCATION_LENGTH = 500;
    private static final int MAX_LOCATION_URL_LENGTH = 1000;
    private static final int MAX_LOCATION_DESCRIPTION_LENGTH = 2000;
    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    /** Pictures uploaded but never saved with a date are removed after this time. */
    private static final Duration UNUSED_IMAGE_GRACE = Duration.ofDays(1);

    private final VerificationRepository verificationRepository;
    private final VerificationBookingRepository bookingRepository;
    private final VerificationImageRepository imageRepository;
    private final BezirkService bezirkService;
    private final UserRepository userRepository;
    private final BookingUserService bookingUserService;
    private final AdminService adminService;
    private final OnboardingService onboardingService;
    private final FoodsharingMessageService messageService;
    private final MessageTemplateService messageTemplateService;
    private final AppProperties appProperties;

    public VerificationService(VerificationRepository verificationRepository,
                               VerificationBookingRepository bookingRepository,
                               VerificationImageRepository imageRepository,
                               BezirkService bezirkService,
                               UserRepository userRepository,
                               BookingUserService bookingUserService,
                               AdminService adminService,
                               OnboardingService onboardingService,
                               FoodsharingMessageService messageService,
                               MessageTemplateService messageTemplateService,
                               AppProperties appProperties) {
        this.verificationRepository = verificationRepository;
        this.bookingRepository = bookingRepository;
        this.imageRepository = imageRepository;
        this.bezirkService = bezirkService;
        this.userRepository = userRepository;
        this.bookingUserService = bookingUserService;
        this.adminService = adminService;
        this.onboardingService = onboardingService;
        this.messageService = messageService;
        this.messageTemplateService = messageTemplateService;
        this.appProperties = appProperties;
    }

    /** A date with how many places are taken; {@code bookedByMe} for the user who asks. */
    public record DateView(Verification verification, int bookedCount, boolean bookedByMe) {
        public int freePlaces() {
            return Math.max(0, verification.getMaxParticipants() - bookedCount);
        }
    }

    /** What the user sees: the description, their own booking and (when released) the dates to book. */
    public record Overview(boolean enabled,
                           boolean allowed,
                           boolean verified,
                           String description,
                           VerificationBooking booking,
                           DateView bookingDate,
                           boolean bookingCancellable,
                           List<DateView> dates) {
    }

    /** A date with its participants, for the admin. */
    public record AdminDate(Verification verification, List<VerificationBooking> bookings, boolean past) {
    }

    public record VerificationInput(Instant startDateTime, String location, String locationUrl, String locationDescription,
                                    UUID locationImageId, Integer maxParticipants) {
    }

    /**
     * The app shows "Freie Verifikationen" instead of "Freie EinAbs": the home Bezirk has verifications on and an admin
     * released this user, who is not verified yet.
     */
    public static boolean bookingOpen(User user) {
        Bezirk bezirk = user.getBezirk();
        return bezirk != null && bezirk.isActive() && bezirk.isVerificationsEnabled()
                && user.getVerificationAllowedAt() != null && !user.isVerified();
    }

    // ---------------------------------------------------------------- user

    @Transactional(readOnly = true)
    public Overview overview(String bezirkSlug, String foodsharingId, LanguageCode language) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        User user = bookingUserService.getByFoodsharingId(foodsharingId);
        return overview(bezirk, user, language);
    }

    @Transactional
    public Overview book(String bezirkSlug, UUID verificationId, String foodsharingId, LanguageCode language) {
        Bezirk bezirk = requireEnabled(bezirkService.requireActive(bezirkSlug));
        User user = bookingUserService.getByFoodsharingId(foodsharingId);
        onboardingService.requireCompleted(user);
        if (!isReleasedIn(user, bezirk)) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATION_NOT_ALLOWED);
        }
        Verification verification = verificationRepository.findForUpdateByIdAndBezirk(verificationId, bezirk)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.VERIFICATION_NOT_FOUND));
        if (!verification.getStartDateTime().isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATION_IN_PAST);
        }
        if (bookingRepository.findAllByUserNewestFirst(user).stream().anyMatch(VerificationBooking::blocksAnotherBooking)) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATION_ALREADY_BOOKED);
        }
        if (bookingRepository.countByVerification(verification) >= verification.getMaxParticipants()) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATION_FULL);
        }
        VerificationBooking booking = new VerificationBooking();
        booking.setVerification(verification);
        booking.setUser(user);
        booking.setBookedAt(Instant.now());
        bookingRepository.saveAndFlush(booking);
        return overview(bezirk, user, language);
    }

    @Transactional
    public Overview cancel(String bezirkSlug, UUID verificationId, String foodsharingId, LanguageCode language) {
        Bezirk bezirk = requireEnabled(bezirkService.requireActive(bezirkSlug));
        User user = bookingUserService.getByFoodsharingId(foodsharingId);
        VerificationBooking booking = bookingRepository.findAllByUserNewestFirst(user).stream()
                .filter(candidate -> candidate.getVerification().getId().equals(verificationId))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.VERIFICATION_BOOKING_NOT_FOUND));
        if (!booking.getVerification().getStartDateTime().isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATION_IN_PAST);
        }
        bookingRepository.delete(booking);
        bookingRepository.flush();
        return overview(bezirk, user, language);
    }

    private Overview overview(Bezirk bezirk, User user, LanguageCode language) {
        if (!bezirk.isVerificationsEnabled()) {
            return new Overview(false, false, user.isVerified(), "", null, null, false, List.of());
        }
        boolean allowed = isReleasedIn(user, bezirk);
        // The user's current verification: the newest one that was not marked as missed, in this Bezirk.
        VerificationBooking booking = bookingRepository.findAllByUserNewestFirst(user).stream()
                .filter(candidate -> candidate.getVerification().getBezirk().getId().equals(bezirk.getId()))
                .filter(VerificationBooking::blocksAnotherBooking)
                .findFirst()
                .orElse(null);
        Instant now = Instant.now();
        List<Verification> upcoming = allowed && !user.isVerified()
                ? verificationRepository.findAllByBezirkAndStartDateTimeAfterOrderByStartDateTimeAsc(bezirk, now)
                : List.of();
        List<Verification> withCounts = new ArrayList<>(upcoming);
        if (booking != null && withCounts.stream().noneMatch(v -> v.getId().equals(booking.getVerification().getId()))) {
            withCounts.add(booking.getVerification());
        }
        Map<UUID, List<VerificationBooking>> bookingsByDate = bookingsByDate(withCounts);
        List<DateView> dates = upcoming.stream()
                .map(verification -> dateView(verification, bookingsByDate, user))
                .toList();
        DateView bookingDate = booking == null ? null : dateView(booking.getVerification(), bookingsByDate, user);
        boolean cancellable = booking != null && booking.getAttended() == null
                && booking.getVerification().getStartDateTime().isAfter(now);
        return new Overview(true, allowed, user.isVerified(), bezirk.verificationDescription(language), booking,
                bookingDate, cancellable, dates);
    }

    private static DateView dateView(Verification verification, Map<UUID, List<VerificationBooking>> bookingsByDate, User user) {
        List<VerificationBooking> bookings = bookingsByDate.getOrDefault(verification.getId(), List.of());
        boolean mine = bookings.stream().anyMatch(booking -> booking.getUser().getId().equals(user.getId()));
        return new DateView(verification, bookings.size(), mine);
    }

    private static boolean isReleasedIn(User user, Bezirk bezirk) {
        return user.getVerificationAllowedAt() != null
                && user.getBezirk() != null
                && user.getBezirk().getId().equals(bezirk.getId());
    }

    // ---------------------------------------------------------------- admin

    @Transactional(readOnly = true)
    public List<AdminDate> adminDates(String bezirkSlug) {
        Bezirk bezirk = requireEnabled(bezirkService.requireActive(bezirkSlug));
        Instant now = Instant.now();
        List<Verification> verifications = verificationRepository.findAllByBezirkOrderByStartDateTimeAsc(bezirk);
        Map<UUID, List<VerificationBooking>> bookingsByDate = bookingsByDate(verifications);
        List<AdminDate> upcoming = new ArrayList<>();
        List<AdminDate> past = new ArrayList<>();
        for (Verification verification : verifications) {
            boolean isPast = !verification.getStartDateTime().isAfter(now);
            AdminDate date = new AdminDate(verification, bookingsByDate.getOrDefault(verification.getId(), List.of()), isPast);
            (isPast ? past : upcoming).add(date);
        }
        past.sort(Comparator.comparing((AdminDate date) -> date.verification().getStartDateTime()).reversed());
        upcoming.addAll(past);
        return upcoming;
    }

    @Transactional
    public AdminDate create(String bezirkSlug, VerificationInput input, User admin) {
        Bezirk bezirk = requireEnabled(bezirkService.requireActive(bezirkSlug));
        Verification verification = new Verification();
        verification.setBezirk(bezirk);
        verification.setCreatedBy(admin);
        apply(verification, input, 0);
        verificationRepository.saveAndFlush(verification);
        return new AdminDate(verification, List.of(), false);
    }

    @Transactional
    public AdminDate update(String bezirkSlug, UUID verificationId, VerificationInput input) {
        Bezirk bezirk = requireEnabled(bezirkService.requireActive(bezirkSlug));
        Verification verification = verificationRepository.findForUpdateByIdAndBezirk(verificationId, bezirk)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.VERIFICATION_NOT_FOUND));
        VerificationImage previousImage = verification.getLocationImage();
        apply(verification, input, (int) bookingRepository.countByVerification(verification));
        verificationRepository.flush();
        deleteIfUnused(previousImage);
        return adminDate(verification);
    }

    @Transactional
    public void delete(String bezirkSlug, UUID verificationId) {
        Bezirk bezirk = bezirkService.requireActive(bezirkSlug);
        Verification verification = verificationRepository.findByIdAndBezirk(verificationId, bezirk)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.VERIFICATION_NOT_FOUND));
        if (bookingRepository.countByVerification(verification) > 0) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATION_HAS_PARTICIPANTS);
        }
        VerificationImage image = verification.getLocationImage();
        verificationRepository.delete(verification);
        verificationRepository.flush();
        deleteIfUnused(image);
    }

    @Transactional
    public AdminDate removeBooking(UUID bookingId) {
        VerificationBooking booking = requireBooking(bookingId);
        Verification verification = booking.getVerification();
        if (Boolean.TRUE.equals(booking.getAttended())) {
            bookingUserService.unverify(booking.getUser().getId());
        }
        bookingRepository.delete(booking);
        bookingRepository.flush();
        return adminDate(verification);
    }

    /**
     * Records the attendance after the date started. Attended verifies the user; taking an "attended" back removes the
     * verification again (a later Foodsharing sync can still set it).
     */
    @Transactional
    public AdminDate setAttendance(UUID bookingId, Boolean attended) {
        VerificationBooking booking = requireBooking(bookingId);
        if (booking.getVerification().getStartDateTime().isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATION_NOT_STARTED);
        }
        Boolean previous = booking.getAttended();
        booking.setAttended(attended);
        if (Boolean.TRUE.equals(attended) && !Boolean.TRUE.equals(previous)) {
            bookingUserService.verify(booking.getUser().getId());
        } else if (Boolean.TRUE.equals(previous) && !Boolean.TRUE.equals(attended)) {
            bookingUserService.unverify(booking.getUser().getId());
        }
        bookingRepository.flush();
        return adminDate(booking.getVerification());
    }

    /**
     * Releases a user for a verification date, or takes the release back. Releasing needs the "Bereit zum
     * Verifizieren" condition, sends the user a Foodsharing message with the link and marks the verification message as
     * sent (which adds them to the cleaning store team). Taking it back removes an upcoming booking that has no
     * attendance yet.
     */
    @Transactional
    public BookingUserService.VerificationMessageSentResult setAllowed(UUID userId, boolean allowed) {
        User user = userRepository.findWithBezirkById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.BOOKING_USER_NOT_FOUND));
        if (!allowed) {
            user.setVerificationAllowedAt(null);
            Instant now = Instant.now();
            bookingRepository.findAllByUserNewestFirst(user).stream()
                    .filter(booking -> booking.getAttended() == null)
                    .filter(booking -> booking.getVerification().getStartDateTime().isAfter(now))
                    .forEach(bookingRepository::delete);
            return new BookingUserService.VerificationMessageSentResult(user, BookingUserService.CleaningStoreTeam.SKIPPED);
        }
        Bezirk bezirk = user.getBezirk();
        if (bezirk == null || !bezirk.isVerificationsEnabled()) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATIONS_DISABLED);
        }
        if (user.getVerificationAllowedAt() != null) {
            return new BookingUserService.VerificationMessageSentResult(user, BookingUserService.CleaningStoreTeam.SKIPPED);
        }
        if (user.isVerified() || !adminService.isReadyToVerify(user)) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.NOT_READY_FOR_VERIFICATION);
        }
        user.setVerificationAllowedAt(Instant.now());
        if (!bezirk.isVerificationAllowedMessageEnabled()) {
            return new BookingUserService.VerificationMessageSentResult(user, bookingUserService.inviteOnRelease(user));
        }
        sendAllowedMessage(user, bezirk);
        return bookingUserService.setVerificationMessageSent(user.getId(), true).withMessageSent();
    }

    /** The newest verification booking of each user (for the admin user list). */
    @Transactional(readOnly = true)
    public Map<UUID, VerificationBooking> latestBookings(Collection<User> users) {
        if (users.isEmpty()) {
            return Map.of();
        }
        Map<UUID, VerificationBooking> latest = new LinkedHashMap<>();
        for (VerificationBooking booking : bookingRepository.findAllByUserIn(users)) {
            latest.putIfAbsent(booking.getUser().getId(), booking);
        }
        return latest;
    }

    private void sendAllowedMessage(User user, Bezirk bezirk) {
        LanguageCode language = user.getPreferredLanguage() == null ? LanguageCode.DE : user.getPreferredLanguage();
        String url = appProperties.getFrontend().getBaseUrl() + "/bezirke/" + bezirk.getSlug() + "/verifications";
        messageService.send(user.getFoodsharingId(),
                messageTemplateService.verificationAllowedSubject(language),
                messageTemplateService.verificationAllowedBody(language, user, url, bezirk.verificationAllowedMessage(language)));
    }

    /** Stores a location picture for the Bezirk's dates; the browser already shrank it. */
    @Transactional
    public VerificationImage uploadImage(String bezirkSlug, String contentType, byte[] data) {
        Bezirk bezirk = requireEnabled(bezirkService.requireActive(bezirkSlug));
        String type = contentType == null ? "" : contentType.trim().toLowerCase();
        if (!IMAGE_TYPES.contains(type) || data == null || data.length == 0 || data.length > VerificationImage.MAX_BYTES
                || !looksLike(type, data)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VERIFICATION_IMAGE_INVALID, List.of("data"));
        }
        imageRepository.deleteUnusedBefore(bezirk, Instant.now().minus(UNUSED_IMAGE_GRACE));
        VerificationImage image = new VerificationImage();
        image.setBezirk(bezirk);
        image.setContentType(type);
        image.setData(data);
        return imageRepository.saveAndFlush(image);
    }

    @Transactional(readOnly = true)
    public VerificationImage image(UUID imageId) {
        VerificationImage image = imageRepository.findById(imageId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.RESOURCE_NOT_FOUND));
        image.getData();
        return image;
    }

    private void deleteIfUnused(VerificationImage image) {
        if (image != null && !verificationRepository.existsByLocationImage(image)) {
            imageRepository.delete(image);
        }
    }

    private static boolean looksLike(String type, byte[] data) {
        return switch (type) {
            case "image/jpeg" -> data.length > 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8;
            case "image/png" -> data.length > 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G';
            case "image/webp" -> data.length > 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                    && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P';
            default -> false;
        };
    }

    private static boolean isWebLink(String value) {
        if (value.length() > MAX_LOCATION_URL_LENGTH) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) && uri.getHost() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private void apply(Verification verification, VerificationInput input, int bookedCount) {
        if (input.startDateTime() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("startDateTime"));
        }
        if (input.maxParticipants() == null || input.maxParticipants() < 1 || input.maxParticipants() > MAX_PARTICIPANTS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("maxParticipants"));
        }
        String location = input.location() == null ? null : input.location().trim();
        if (location != null && location.length() > MAX_LOCATION_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("location"));
        }
        String locationUrl = blankToNull(input.locationUrl());
        if (locationUrl != null && !isWebLink(locationUrl)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VERIFICATION_LOCATION_URL_INVALID, List.of("locationUrl"));
        }
        String locationDescription = blankToNull(input.locationDescription());
        if (locationDescription != null && locationDescription.length() > MAX_LOCATION_DESCRIPTION_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, List.of("locationDescription"));
        }
        VerificationImage locationImage = null;
        if (input.locationImageId() != null) {
            locationImage = imageRepository.findById(input.locationImageId())
                    .filter(image -> image.getBezirk().getId().equals(verification.getBezirk().getId()))
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.VERIFICATION_IMAGE_INVALID, List.of("locationImageId")));
        }
        boolean timeChanged = !input.startDateTime().equals(verification.getStartDateTime());
        if (timeChanged && !input.startDateTime().isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATION_IN_PAST);
        }
        if (input.maxParticipants() < bookedCount) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATION_MAX_BELOW_PARTICIPANTS);
        }
        verification.setStartDateTime(input.startDateTime());
        verification.setLocation(location == null || location.isEmpty() ? null : location);
        verification.setLocationUrl(locationUrl);
        verification.setLocationDescription(locationDescription);
        verification.setLocationImage(locationImage);
        verification.setMaxParticipants(input.maxParticipants());
    }

    private AdminDate adminDate(Verification verification) {
        List<VerificationBooking> bookings = bookingsByDate(List.of(verification)).getOrDefault(verification.getId(), List.of());
        return new AdminDate(verification, bookings, !verification.getStartDateTime().isAfter(Instant.now()));
    }

    private VerificationBooking requireBooking(UUID bookingId) {
        return bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.VERIFICATION_BOOKING_NOT_FOUND));
    }

    private Map<UUID, List<VerificationBooking>> bookingsByDate(Collection<Verification> verifications) {
        if (verifications.isEmpty()) {
            return Map.of();
        }
        return bookingRepository.findAllByVerificationIn(verifications).stream()
                .collect(Collectors.groupingBy(booking -> booking.getVerification().getId()));
    }

    private static Bezirk requireEnabled(Bezirk bezirk) {
        if (!bezirk.isVerificationsEnabled()) {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.VERIFICATIONS_DISABLED);
        }
        return bezirk;
    }
}
