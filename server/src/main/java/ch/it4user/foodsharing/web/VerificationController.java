package ch.it4user.foodsharing.web;

import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.entity.Verification;
import ch.it4user.foodsharing.domain.entity.VerificationBooking;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import ch.it4user.foodsharing.domain.enumtype.UserPermission;
import ch.it4user.foodsharing.openapi.api.VerificationApi;
import ch.it4user.foodsharing.openapi.model.AdminVerificationAllowedRequest;
import ch.it4user.foodsharing.openapi.model.AdminVerificationListResponse;
import ch.it4user.foodsharing.openapi.model.AdminVerificationMessageSentResponse;
import ch.it4user.foodsharing.openapi.model.AdminVerificationParticipant;
import ch.it4user.foodsharing.openapi.model.AdminVerificationResponse;
import ch.it4user.foodsharing.openapi.model.MyVerificationBookingResponse;
import ch.it4user.foodsharing.openapi.model.MyVerificationOverviewResponse;
import ch.it4user.foodsharing.domain.entity.VerificationImage;
import ch.it4user.foodsharing.openapi.model.VerificationAttendanceRequest;
import ch.it4user.foodsharing.openapi.model.VerificationImageResponse;
import ch.it4user.foodsharing.openapi.model.VerificationImageUploadRequest;
import ch.it4user.foodsharing.openapi.model.VerificationRequest;
import ch.it4user.foodsharing.openapi.model.VerificationResponse;
import ch.it4user.foodsharing.service.CurrentActorService;
import ch.it4user.foodsharing.service.VerificationService;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.time.Duration;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class VerificationController implements VerificationApi {

    private final VerificationService verificationService;
    private final CurrentActorService currentActorService;
    private final ApiModelMapper mapper;

    public VerificationController(VerificationService verificationService, CurrentActorService currentActorService,
                                  ApiModelMapper mapper) {
        this.verificationService = verificationService;
        this.currentActorService = currentActorService;
        this.mapper = mapper;
    }

    // ---------------------------------------------------------------- user

    @Override
    public ResponseEntity<MyVerificationOverviewResponse> getMyVerifications(String bezirkSlug, String language) {
        return ResponseEntity.ok(toOverview(verificationService.overview(
                bezirkSlug, currentActorService.requireFoodsharingId(), LanguageCode.fromCode(language))));
    }

    @Override
    public ResponseEntity<MyVerificationOverviewResponse> bookMyVerification(String bezirkSlug, UUID verificationId, String language) {
        return ResponseEntity.ok(toOverview(verificationService.book(
                bezirkSlug, verificationId, currentActorService.requireFoodsharingId(), LanguageCode.fromCode(language))));
    }

    @Override
    public ResponseEntity<MyVerificationOverviewResponse> cancelMyVerification(String bezirkSlug, UUID verificationId, String language) {
        return ResponseEntity.ok(toOverview(verificationService.cancel(
                bezirkSlug, verificationId, currentActorService.requireFoodsharingId(), LanguageCode.fromCode(language))));
    }

    @Override
    public ResponseEntity<Resource> getVerificationImage(UUID verificationImageId) {
        VerificationImage image = verificationService.image(verificationImageId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.getContentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePrivate().immutable())
                .body(new ByteArrayResource(image.getData()));
    }

    // ---------------------------------------------------------------- admin

    @Override
    public ResponseEntity<VerificationImageResponse> uploadAdminVerificationImage(String bezirkSlug,
                                                                               VerificationImageUploadRequest request) {
        currentActorService.requireAdmin();
        VerificationImage image = verificationService.uploadImage(bezirkSlug,
                request.getContentType() == null ? null : request.getContentType().getValue(), request.getData());
        return ResponseEntity.status(HttpStatus.CREATED).body(new VerificationImageResponse().id(image.getId()));
    }

    @Override
    public ResponseEntity<AdminVerificationListResponse> getAdminVerifications(String bezirkSlug) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(new AdminVerificationListResponse().verifications(
                verificationService.adminDates(bezirkSlug).stream().map(VerificationController::toAdmin).toList()));
    }

    @Override
    public ResponseEntity<AdminVerificationResponse> createAdminVerification(String bezirkSlug, VerificationRequest request) {
        User admin = currentActorService.requireAdmin();
        return ResponseEntity.status(HttpStatus.CREATED).body(toAdmin(verificationService.create(bezirkSlug, toInput(request), admin)));
    }

    @Override
    public ResponseEntity<AdminVerificationResponse> updateAdminVerification(String bezirkSlug, UUID verificationId,
                                                                             VerificationRequest request) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(toAdmin(verificationService.update(bezirkSlug, verificationId, toInput(request))));
    }

    @Override
    public ResponseEntity<Void> deleteAdminVerification(String bezirkSlug, UUID verificationId) {
        currentActorService.requireAdmin();
        verificationService.delete(bezirkSlug, verificationId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<AdminVerificationResponse> removeAdminVerificationBooking(UUID verificationBookingId) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(toAdmin(verificationService.removeBooking(verificationBookingId)));
    }

    @Override
    public ResponseEntity<AdminVerificationResponse> setAdminVerificationAttendance(UUID verificationBookingId,
                                                                                    VerificationAttendanceRequest request) {
        currentActorService.requireAdmin();
        return ResponseEntity.ok(toAdmin(verificationService.setAttendance(verificationBookingId, request.getAttended())));
    }

    @Override
    public ResponseEntity<AdminVerificationMessageSentResponse> setAdminBookingUserVerificationAllowed(
            UUID bookingUserId, AdminVerificationAllowedRequest request) {
        currentActorService.requireAdmin();
        var result = verificationService.setAllowed(bookingUserId, Boolean.TRUE.equals(request.getAllowed()));
        return ResponseEntity.ok(new AdminVerificationMessageSentResponse()
                .user(mapper.toBookingUserResponse(result.user()))
                .cleaningStoreTeam(AdminVerificationMessageSentResponse.CleaningStoreTeamEnum.fromValue(result.cleaningStoreTeam().name()))
                .messageSent(result.messageSent()));
    }

    // ---------------------------------------------------------------- mapping

    private static VerificationService.VerificationInput toInput(VerificationRequest request) {
        return new VerificationService.VerificationInput(
                request.getStartDateTime() == null ? null : request.getStartDateTime().toInstant(),
                request.getLocation(),
                request.getLocationUrl(),
                request.getLocationDescription(),
                request.getLocationImageId(),
                request.getMaxParticipants());
    }

    private static MyVerificationOverviewResponse toOverview(VerificationService.Overview overview) {
        MyVerificationOverviewResponse response = new MyVerificationOverviewResponse()
                .enabled(overview.enabled())
                .allowed(overview.allowed())
                .verified(overview.verified())
                .description(overview.description())
                .verifications(overview.dates().stream().map(VerificationController::toDate).toList());
        VerificationBooking booking = overview.booking();
        if (booking != null) {
            response.setBooking(new MyVerificationBookingResponse()
                    .id(booking.getId())
                    .verification(toDate(overview.bookingDate()))
                    .bookedAt(toOffsetDateTime(booking.getBookedAt()))
                    .attended(booking.getAttended())
                    .cancellable(overview.bookingCancellable()));
        }
        return response;
    }

    private static VerificationResponse toDate(VerificationService.DateView date) {
        Verification verification = date.verification();
        return new VerificationResponse()
                .id(verification.getId())
                .startDateTime(toOffsetDateTime(verification.getStartDateTime()))
                .location(verification.getLocation())
                .locationUrl(verification.getLocationUrl())
                .locationDescription(verification.getLocationDescription())
                .locationImageId(verification.getLocationImage() == null ? null : verification.getLocationImage().getId())
                .maxParticipants(verification.getMaxParticipants())
                .bookedCount(date.bookedCount())
                .freePlaces(date.freePlaces())
                .bookedByMe(date.bookedByMe());
    }

    private static AdminVerificationResponse toAdmin(VerificationService.AdminDate date) {
        Verification verification = date.verification();
        return new AdminVerificationResponse()
                .id(verification.getId())
                .startDateTime(toOffsetDateTime(verification.getStartDateTime()))
                .location(verification.getLocation())
                .locationUrl(verification.getLocationUrl())
                .locationDescription(verification.getLocationDescription())
                .locationImageId(verification.getLocationImage() == null ? null : verification.getLocationImage().getId())
                .maxParticipants(verification.getMaxParticipants())
                .past(date.past())
                .participants(date.bookings().stream().map(booking -> new AdminVerificationParticipant()
                        .bookingId(booking.getId())
                        .userId(booking.getUser().getId())
                        .name(booking.getUser().getName())
                        .foodsharingId(booking.getUser().getFoodsharingId())
                        .phoneNumber(booking.getUser().getPhoneNumber())
                        .bookedAt(toOffsetDateTime(booking.getBookedAt()))
                        .attended(booking.getAttended())
                        .verified(booking.getUser().isVerified())).toList());
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
