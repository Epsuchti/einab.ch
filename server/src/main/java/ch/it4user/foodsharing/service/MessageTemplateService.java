package ch.it4user.foodsharing.service;

import ch.it4user.foodsharing.domain.entity.EinAb;
import ch.it4user.foodsharing.domain.entity.Slot;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.EinAbCategory;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

@Service
public class MessageTemplateService {

    private static final ZoneId SWISS_ZONE = ZoneId.of("Europe/Zurich");
    private static final DateTimeFormatter SWISS_DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final MessageSource messageSource;
    private final AppProperties appProperties;

    public MessageTemplateService(MessageSource messageSource, AppProperties appProperties) {
        this.messageSource = messageSource;
        this.appProperties = appProperties;
    }

    public String loginSubject(LanguageCode language) {
        return message(language, "message.login.subject");
    }

    public String loginBody(LanguageCode language, String loginLink) {
        return String.join("\n\n",
                message(language, "message.greeting"),
                message(language, "message.login.intro"),
                message(language, "message.login.link", loginLink),
                message(language, "message.login.ignore"));
    }

    public String accountDeletionSubject(LanguageCode language) {
        return message(language, "message.account-deletion.subject");
    }

    public String accountDeletionBody(LanguageCode language, String confirmLink) {
        return String.join("\n\n",
                message(language, "message.greeting"),
                message(language, "message.account-deletion.intro"),
                message(language, "message.account-deletion.link", confirmLink),
                message(language, "message.account-deletion.ignore"),
                generalFooter(language));
    }

    public String bookingConfirmationSubject(LanguageCode language) {
        return message(language, "message.booking-confirmation.subject");
    }

    public String bookingConfirmationBody(LanguageCode language, Slot slot, String manageUrl) {
        Map<String, String> details = bookingDetails(language, slot.getEinAb(), slotTeacher(slot).getName(), slotTeacher(slot).getPhoneNumber());
        return String.join("\n\n",
                message(language, "message.greeting.named", slot.getBookingUser().getName()),
                message(language, "message.booking-confirmation.intro"),
                formatDetails(details),
                message(language, "message.booking-confirmation.link", manageUrl),
                bookingFooter(language));
    }

    public String verificationAllowedSubject(LanguageCode language) {
        return message(language, "message.verification-allowed.subject");
    }

    /**
     * The release message. {@code ownText} is the Bezirk's own text (Markdown, may use {name} and {link}); when it is
     * empty the standard text is used. The link to the verification dates is added unless the own text places it.
     */
    public String verificationAllowedBody(LanguageCode language, User user, String verificationsUrl, String ownText) {
        String link = message(language, "message.verification-allowed.link", verificationsUrl);
        if (ownText != null && !ownText.isBlank()) {
            String text = fillPlaceholders(ownText.strip(), user, verificationsUrl);
            return ownText.contains("{link}")
                    ? String.join("\n\n", text, generalFooter(language))
                    : String.join("\n\n", text, link, generalFooter(language));
        }
        return String.join("\n\n",
                message(language, "message.greeting.named", user.getName()),
                message(language, "message.verification-allowed.intro"),
                link,
                generalFooter(language));
    }

    public String verifiedSubject(LanguageCode language) {
        return message(language, "message.verified.subject");
    }

    /** The verified message: the Bezirk's own text (Markdown, may use {name}) or the standard text. */
    public String verifiedBody(LanguageCode language, User user, String ownText) {
        if (ownText != null && !ownText.isBlank()) {
            return String.join("\n\n", fillPlaceholders(ownText.strip(), user, null), generalFooter(language));
        }
        return String.join("\n\n",
                message(language, "message.greeting.named", user.getName()),
                message(language, "message.verified.intro"),
                generalFooter(language));
    }

    private static String fillPlaceholders(String text, User user, String link) {
        String name = user.getName() == null ? "" : user.getName();
        String filled = text.replace("{name}", name);
        return link == null ? filled : filled.replace("{link}", link);
    }

    public String einAbUpdatedSubject(LanguageCode language) {
        return message(language, "message.einab-updated.subject");
    }

    public String einAbUpdatedBody(LanguageCode language, Slot slot) {
        Map<String, String> details = bookingDetails(language, slot.getEinAb(), slotTeacher(slot).getName(), slotTeacher(slot).getPhoneNumber());
        return String.join("\n\n",
                message(language, "message.greeting.named", slot.getBookingUser().getName()),
                message(language, "message.einab-updated.intro"),
                formatDetails(details),
                bookingFooter(language));
    }

    public String teacherCancellationSubject(LanguageCode language) {
        return message(language, "message.teacher-cancellation.subject");
    }

    /** Only the date and the reason: the place, contact details and private info of a cancelled EinAb are no longer needed. */
    public String teacherCancellationBody(LanguageCode language, Slot slot, String reason, String manageUrl) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put(message(language, "message.details.start"), swissDateTime(slot.getEinAb().getStartDateTime()));
        if (reason != null && !reason.isBlank()) {
            details.put(message(language, "message.details.cancel-reason"), reason.trim());
        }
        return String.join("\n\n",
                message(language, "message.greeting.named", slot.getBookingUser().getName()),
                message(language, "message.teacher-cancellation.intro"),
                formatDetails(details),
                message(language, "message.teacher-cancellation.link", manageUrl),
                bookingFooter(language));
    }

    /** Sent to a booked person when an admin removes them or deletes the whole EinAb. */
    public String adminBookingRemovalBody(LanguageCode language, Slot slot, String adminName, boolean einAbDeleted, String manageUrl) {
        Map<String, String> details = bookingDetails(language, slot.getEinAb(), slotTeacher(slot).getName(), slotTeacher(slot).getPhoneNumber());
        return String.join("\n\n",
                message(language, "message.greeting.named", slot.getBookingUser().getName()),
                message(language, einAbDeleted ? "message.admin-booking-removal.einab-deleted" : "message.admin-booking-removal.intro", adminName),
                formatDetails(details),
                message(language, "message.teacher-cancellation.link", manageUrl),
                bookingFooter(language));
    }

    public String adminEinAbDeletedSubject(LanguageCode language) {
        return message(language, "message.admin-einab-deleted.subject");
    }

    public String adminEinAbDeletedBody(LanguageCode language, EinAb einAb, String adminName, String reason) {
        User teacher = einAb.getTeacher();
        Map<String, String> details = bookingDetails(language, einAb, teacher.getName(), teacher.getPhoneNumber());
        return String.join("\n\n",
                message(language, "message.greeting.named", teacher.getName()),
                message(language, "message.admin-einab-deleted.intro", adminName),
                formatDetails(details),
                message(language, "message.admin-einab-deleted.reason", reason),
                generalFooter(language));
    }

    public String teacherBookingConfirmationSubject(LanguageCode language) {
        return message(language, "message.teacher-booking-confirmation.subject");
    }

    public String teacherBookingConfirmationBody(LanguageCode language, Slot slot, String teacherDashboardUrl) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put(message(language, "message.details.booking-user-name"), valueOrDash(slot.getBookingUser().getName()));
        details.put(message(language, "message.details.foodsharing-id"), slot.getBookingUser().getFoodsharingId());
        details.put(message(language, "message.details.booking-user-phone"), valueOrDash(slot.getBookingUser().getPhoneNumber()));
        putBusinessName(language, details, slot.getEinAb());
        details.put(message(language, "message.details.category"), categoryLabel(language, slot.getEinAb().getCategory()));
        details.put(message(language, "message.details.start"), swissDateTime(slot.getEinAb().getStartDateTime()));
        return String.join("\n\n",
                message(language, "message.greeting.named", slotTeacher(slot).getName()),
                message(language, "message.teacher-booking-confirmation.intro", slot.getBookingUser().getName()),
                formatDetails(details),
                message(language, "message.teacher-booking-confirmation.link", teacherDashboardUrl),
                generalFooter(language));
    }

    public String teacherBookingCancellationSubject(LanguageCode language) {
        return message(language, "message.teacher-booking-cancellation.subject");
    }

    public String teacherBookingCancellationBody(LanguageCode language, Slot slot) {
        return teacherBookingCancellationBody(language, slot, null);
    }

    /** With the reason the person gave when they cancelled themself; {@code null} when there is none (e.g. account deleted). */
    public String teacherBookingCancellationBody(LanguageCode language, Slot slot, String reason) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put(message(language, "message.details.booking-user-name"), valueOrDash(slot.getBookingUser().getName()));
        details.put(message(language, "message.details.foodsharing-id"), slot.getBookingUser().getFoodsharingId());
        putBusinessName(language, details, slot.getEinAb());
        details.put(message(language, "message.details.category"), categoryLabel(language, slot.getEinAb().getCategory()));
        details.put(message(language, "message.details.start"), swissDateTime(slot.getEinAb().getStartDateTime()));
        if (reason != null && !reason.isBlank()) {
            details.put(message(language, "message.details.cancel-reason"), reason.trim());
        }
        return String.join("\n\n",
                message(language, "message.greeting.named", slotTeacher(slot).getName()),
                message(language, "message.teacher-booking-cancellation.intro", slot.getBookingUser().getName()),
                formatDetails(details),
                generalFooter(language));
    }

    public String teacherCommentReminderSubject(LanguageCode language) {
        return message(language, "message.teacher-comment-reminder.subject");
    }

    /** One reminder per teacher, listing every booking of theirs that still has no comment. */
    public String teacherCommentReminderBody(LanguageCode language, User teacher, java.util.List<Slot> slots, String teacherUrl) {
        String items = slots.stream()
                .map(slot -> message(language, "message.teacher-comment-reminder.item",
                        slot.getBookingUser().getName(),
                        slot.getBookingUser().getFoodsharingId(),
                        swissDateTime(slot.getEinAb().getStartDateTime()),
                        categoryLabel(language, slot.getEinAb().getCategory())))
                .collect(Collectors.joining("\n"));
        return String.join("\n\n",
                message(language, "message.greeting.named", teacher.getName()),
                message(language, slots.size() == 1
                        ? "message.teacher-comment-reminder.intro"
                        : "message.teacher-comment-reminder.intro.many") + "\n" + items,
                message(language, "message.teacher-comment-reminder.link", teacherUrl),
                message(language, "message.teacher-comment-reminder.outro"),
                generalFooter(language));
    }

    public String swissDateTime(Instant value) {
        return value == null ? "" : SWISS_DATE_TIME.format(value.atZone(SWISS_ZONE));
    }

    private Map<String, String> bookingDetails(LanguageCode language, EinAb einAb, String teacherName, String teacherPhone) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put(message(language, "message.details.teacher"), teacherName);
        details.put(message(language, "message.details.teacher-phone"), valueOrDash(teacherPhone));
        details.put(message(language, "message.details.category"), categoryLabel(language, einAb.getCategory()));
        details.put(message(language, "message.details.start"), swissDateTime(einAb.getStartDateTime()));
        if (einAb.getCategory() == EinAbCategory.ONLINE) {
            details.put(message(language, "message.details.online-call-link"), valueOrDash(einAb.getOnlineCallLink()));
        } else {
            details.put(message(language, "message.details.location"), valueOrDash(einAb.getLocation()));
            details.put(message(language, "message.details.public-location"), valueOrDash(einAb.getPublicLocation()));
        }
        details.put(message(language, "message.details.public-info"), valueOrDash(einAb.getPublicInfo()));
        details.put(message(language, "message.details.private-info"), valueOrDash(einAb.getPrivateInfo()));
        details.put(message(language, "message.details.fairteiler"), message(language, einAb.isVisitFairteiler() ? "message.yes" : "message.no"));
        return details;
    }

    private void putBusinessName(LanguageCode language, Map<String, String> details, EinAb einAb) {
        String businessName = einAb.getBusinessName();
        if (businessName != null && !businessName.isBlank()) {
            details.put(message(language, "message.details.business-name"), businessName);
        }
    }

    public String supportRequestSubject(LanguageCode language, ch.it4user.foodsharing.domain.enumtype.SupportRequestCategory category) {
        return message(language, "message.support-request.subject." + category.name().toLowerCase(Locale.ROOT));
    }

    public String supportRequestBody(LanguageCode language, ch.it4user.foodsharing.domain.entity.SupportRequest request,
            String bezirkName, String supportUrl) {
        String sender = request.getContactName() == null
                ? request.getContactFoodsharingId()
                : request.getContactName() + " (ID " + request.getContactFoodsharingId() + ")";
        String senderLine = request.getUser() == null
                ? message(language, "message.support-request.sender.unverified", sender)
                : message(language, "message.support-request.sender", sender);
        String context = message(language, "message.support-request.context",
                valueOrDash(bezirkName), valueOrDash(request.getClientVersion()),
                request.getPlatform() == null ? "-" : message(language, "message.support-request.platform." + request.getPlatform().name().toLowerCase(Locale.ROOT)));
        return String.join("\n\n",
                message(language, "message.greeting"),
                senderLine,
                request.getMessage(),
                context,
                message(language, "message.support-request.link", supportUrl),
                message(language, "message.support-request.reply", "https://foodsharing.network/user/" + request.getContactFoodsharingId() + "/profile"));
    }

    public String supportCommentSubject(LanguageCode language) {
        return message(language, "message.support-comment.subject");
    }

    /** Answer of an admin to the person who wrote a support request, with a short quote of the request. */
    public String supportCommentBody(LanguageCode language, ch.it4user.foodsharing.domain.entity.SupportRequest request,
            String adminName, String comment, String replyUrl) {
        return joinParagraphs(
                supportGreeting(language, request),
                message(language, "message.support-comment.intro", valueOrDash(adminName)),
                comment,
                supportOriginal(language, request),
                message(language, "message.support-reply.footer", replyUrl));
    }

    public String supportStatusSubject(LanguageCode language, ch.it4user.foodsharing.domain.enumtype.SupportRequestStatus status) {
        return message(language, "message.support-status.subject." + status.name().toLowerCase(Locale.ROOT));
    }

    /** Tells the reporter that the request is now being worked on, or is done. */
    public String supportStatusBody(LanguageCode language, ch.it4user.foodsharing.domain.entity.SupportRequest request,
            String adminName, ch.it4user.foodsharing.domain.enumtype.SupportRequestStatus status, String replyUrl) {
        return joinParagraphs(
                supportGreeting(language, request),
                message(language, "message.support-status.body." + status.name().toLowerCase(Locale.ROOT), valueOrDash(adminName)),
                supportOriginal(language, request),
                message(language, "message.support-reply.footer", replyUrl));
    }

    public String supportReplySubject(LanguageCode language) {
        return message(language, "message.support-reply.subject");
    }

    /** Tells an admin that the reporter replied on the reply page. */
    public String supportReplyBody(LanguageCode language, ch.it4user.foodsharing.domain.entity.SupportRequest request,
            String reply, String supportUrl) {
        String sender = request.getContactName() == null
                ? request.getContactFoodsharingId()
                : request.getContactName() + " (ID " + request.getContactFoodsharingId() + ")";
        return String.join("\n\n",
                message(language, "message.greeting"),
                message(language, "message.support-reply.intro", sender),
                reply,
                message(language, "message.support-request.link", supportUrl));
    }

    private String supportGreeting(LanguageCode language, ch.it4user.foodsharing.domain.entity.SupportRequest request) {
        return request.getContactName() == null
                ? message(language, "message.greeting")
                : message(language, "message.greeting.named", request.getContactName());
    }

    /**
     * Short quote of the request, only when it was sent signed in. Without sign-in anyone could type someone else's
     * Foodsharing ID, and the quote would then put their text into a message from us.
     */
    private String supportOriginal(LanguageCode language, ch.it4user.foodsharing.domain.entity.SupportRequest request) {
        if (request.getUser() == null) {
            return null;
        }
        String original = request.getMessage().length() > 300 ? request.getMessage().substring(0, 300) + "…" : request.getMessage();
        return message(language, "message.support-comment.original", original);
    }

    // ---------------------------------------------------------------- company portal chat

    public String storePortalNewMessageSubject(LanguageCode language, String storeName) {
        return message(language, "message.store-portal.new-message.subject", storeName);
    }

    /** Foodsharing message to a responsible person about a message of the store staff ({@code authorName} may be null). */
    public String storePortalOwnerNotificationBody(LanguageCode language, String storeName, String authorName, String text, String chatUrl) {
        return joinParagraphs(
                message(language, "message.store-portal.new-message.intro", storePortalAuthor(language, authorName), storeName),
                text,
                message(language, "message.store-portal.new-message.link", chatUrl),
                message(language, "message.store-portal.owner.settings"));
    }

    /** Email to the store staff about a message of a responsible person. */
    public String storePortalStaffNotificationBody(LanguageCode language, String storeName, String authorName, String text, String chatUrl,
                                                   String unsubscribeUrl) {
        return joinParagraphs(
                message(language, "message.greeting"),
                message(language, "message.store-portal.new-message.intro", storePortalAuthor(language, authorName), storeName),
                text,
                message(language, "message.store-portal.new-message.link", chatUrl),
                message(language, "message.store-portal.email.forward"),
                message(language, "message.store-portal.email.unsubscribe", unsubscribeUrl),
                generalFooter(language));
    }

    public String storePortalConfirmSubject(LanguageCode language, String storeName) {
        return message(language, "message.store-portal.confirm.subject", storeName);
    }

    public String storePortalConfirmBody(LanguageCode language, String storeName, String confirmUrl) {
        return joinParagraphs(
                message(language, "message.greeting"),
                message(language, "message.store-portal.confirm.intro", storeName),
                message(language, "message.store-portal.confirm.link", confirmUrl),
                message(language, "message.store-portal.confirm.ignore"),
                generalFooter(language));
    }

    public String storePortalDifferenceSubject(LanguageCode language, String storeName) {
        return message(language, "message.store-portal.difference.subject", storeName);
    }

    /** Foodsharing message to a responsible person: changes made directly on Foodsharing that differ from the portal. */
    public String storePortalDifferenceBody(LanguageCode language, String storeName,
                                            java.util.List<StorePortalFoodsharingDifferenceEvent.Difference> differences, String portalUrl) {
        java.time.format.DateTimeFormatter format = java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy HH:mm");
        String lines = differences.stream().map(difference -> {
            String by = difference.by() == null || difference.by().isBlank() ? "" : message(language, "message.store-portal.difference.by", difference.by());
            String date = difference.date() == null ? "" : format.format(difference.date().atZone(StorePortalSyncService.ZONE));
            String key = switch (difference.kind()) {
                case PICKUP_REOPENED -> "message.store-portal.difference.reopened";
                case PICKUP_ADDED -> "message.store-portal.difference.added";
                case PICKUP_REMOVED -> "message.store-portal.difference.removed";
                case WEEKLY_PLAN_CHANGED -> "message.store-portal.difference.weekly-plan";
                case REGULAR_PICKUPS_OFF -> "message.store-portal.difference.regular-off";
            };
            return "- " + message(language, key, date, by);
        }).collect(java.util.stream.Collectors.joining("\n"));
        return joinParagraphs(
                message(language, "message.store-portal.difference.intro", storeName),
                lines,
                message(language, "message.store-portal.difference.link", portalUrl),
                message(language, "message.store-portal.owner.settings"));
    }

    private String storePortalAuthor(LanguageCode language, String authorName) {
        return authorName == null || authorName.isBlank() ? message(language, "message.store-portal.store-author") : authorName;
    }

    private static String joinParagraphs(String... paragraphs) {
        return java.util.Arrays.stream(paragraphs).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.joining("\n\n"));
    }

    /** For the booked person: automatic message, ask the EinAb giver or use the help page. */
    private String bookingFooter(LanguageCode language) {
        return message(language, "message.footer.booking", helpUrl());
    }

    /** For the EinAb giver and other messages without an EinAb giver to ask: automatic message, use the help page. */
    private String generalFooter(LanguageCode language) {
        return message(language, "message.footer.general", helpUrl());
    }

    private String helpUrl() {
        return appProperties.getFrontend().getBaseUrl().replaceFirst("/+$", "") + "/help";
    }

    private String formatDetails(Map<String, String> fields) {
        return fields.entrySet().stream().map(entry -> entry.getKey() + ": " + entry.getValue()).collect(Collectors.joining("\n"));
    }

    private String categoryLabel(LanguageCode language, EinAbCategory category) {
        return message(language, "message.category." + category.name().toLowerCase(Locale.ROOT));
    }

    private String message(LanguageCode language, String key, Object... arguments) {
        return messageSource.getMessage(key, arguments, Locale.forLanguageTag(language.getCode()));
    }

    private String valueOrDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private User slotTeacher(Slot slot) {
        return slot.getTeacher() == null ? slot.getEinAb().getTeacher() : slot.getTeacher();
    }
}
