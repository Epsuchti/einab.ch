package ch.it4user.foodsharing.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.util.HashSet;
import java.util.Set;
import ch.it4user.foodsharing.domain.enumtype.CleaningStoreInvite;
import ch.it4user.foodsharing.domain.enumtype.EinAbCategory;
import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "bezirke")
@Getter
@Setter
@NoArgsConstructor
public class Bezirk extends BaseEntity {

    @Column(nullable = false, unique = true, length = 100, updatable = false)
    private String slug;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "cleaning_store_id", unique = true)
    private Long cleaningStoreId;

    /** Cleaning rule: members must have cleaned (or booked a cleaning) within this many months. */
    @Column(name = "cleaning_period_months", nullable = false)
    private int cleaningPeriodMonths = 12;

    /** Cleaning rule: below this many free future cleaning slots a pickup is kept (with a reminder) instead of declined. */
    @Column(name = "cleaning_min_free_slots", nullable = false)
    private int cleaningMinFreeSlots = 4;

    /** Cleaning rule: newly verified members get a reminder once they have been verified this many months. */
    @Column(name = "cleaning_new_member_reminder_months", nullable = false)
    private int cleaningNewMemberReminderMonths = 6;

    /** Slot automation: from this many calendar days before a pickup the rules are skipped. 0 = only on the pickup day. */
    @Column(name = "short_notice_days", nullable = false)
    private int shortNoticeDays = 2;

    @Column(nullable = false)
    private boolean preventDuplicateTeacherBookings = true;

    @Column(nullable = false)
    private boolean preventDuplicateCategoryBookings = true;

    @Column(nullable = false)
    private int maxActiveBookingsPerUser = 3;
    /** EinAbs created from a teacher's pickup start this many minutes before the pickup. */
    @Column(name = "pickup_einab_lead_minutes", nullable = false)
    private int pickupEinAbLeadMinutes = 10;

    @Column(name = "REQUIRE_FAIRTEILER_VISIT_BY_THIRD_EINAB", nullable = false)
    private boolean requireFairteilerVisitByThirdEinAb = false;

    @Column(name = "use_foodsharing_user_info_api", nullable = false)
    private boolean useFoodsharingUserInfoApi = false;

    @Column(nullable = false)
    private int sortOrder;

    @Column(nullable = false)
    private boolean active = true;

    /** Show the info page below as second onboarding step, after the privacy consent. */
    @Column(name = "info_step_enabled", nullable = false)
    private boolean infoStepEnabled = false;

    /** Show the info step only to users who are not verified on Foodsharing yet. */
    @Column(name = "info_step_only_unverified", nullable = false)
    private boolean infoStepOnlyUnverified = false;

    /**
     * The Bezirk's info page in Markdown, German; also the fallback for a language without its own text. Also
     * reachable later from the help page and the menu.
     */
    @Column(name = "info_markdown", length = 1000000)
    private String infoMarkdown;

    @Column(name = "info_markdown_en", length = 1000000)
    private String infoMarkdownEn;

    @Column(name = "info_markdown_gws", length = 1000000)
    private String infoMarkdownGws;

    /** Verification dates that released newcomers book in the app ("Freie Verifikationen"). */
    @Column(name = "verifications_enabled", nullable = false)
    private boolean verificationsEnabled = false;

    /** Public description shown above the verification dates (Markdown), German; also the fallback. */
    @Column(name = "verification_description", length = 32600)
    private String verificationDescription;

    @Column(name = "verification_description_en", length = 32600)
    private String verificationDescriptionEn;

    @Column(name = "verification_description_gws", length = 32600)
    private String verificationDescriptionGws;

    /** Send a message when an admin releases someone for the verification. */
    @Column(name = "verification_allowed_message_enabled", nullable = false)
    private boolean verificationAllowedMessageEnabled = true;

    /** Own text for that message (Markdown); empty uses the app's standard text. German, also the fallback. */
    @Column(name = "verification_allowed_message", length = 32600)
    private String verificationAllowedMessage;

    @Column(name = "verification_allowed_message_en", length = 32600)
    private String verificationAllowedMessageEn;

    @Column(name = "verification_allowed_message_gws", length = 32600)
    private String verificationAllowedMessageGws;

    /** Send a message when someone is verified in einab.ch. */
    @Column(name = "verified_message_enabled", nullable = false)
    private boolean verifiedMessageEnabled = false;

    /** Own text for that message (Markdown); empty uses the app's standard text. German, also the fallback. */
    @Column(name = "verified_message", length = 32600)
    private String verifiedMessage;

    @Column(name = "verified_message_en", length = 32600)
    private String verifiedMessageEn;

    @Column(name = "verified_message_gws", length = 32600)
    private String verifiedMessageGws;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_cleaning_store_invite", nullable = false, length = 20)
    private CleaningStoreInvite verificationCleaningStoreInvite = CleaningStoreInvite.ON_RELEASE;

    /** The verification description in the given language, falling back like {@link #infoMarkdown(LanguageCode)}. */
    public String verificationDescription(LanguageCode language) {
        return localized(language, verificationDescription, verificationDescriptionEn, verificationDescriptionGws);
    }

    /** The admins' own release message in the given language; "" means the standard text. */
    public String verificationAllowedMessage(LanguageCode language) {
        return localized(language, verificationAllowedMessage, verificationAllowedMessageEn, verificationAllowedMessageGws);
    }

    /** The admins' own verified message in the given language; "" means the standard text. */
    public String verifiedMessage(LanguageCode language) {
        return localized(language, verifiedMessage, verifiedMessageEn, verifiedMessageGws);
    }

    private static String localized(LanguageCode language, String de, String en, String gws) {
        String own = switch (language == null ? LanguageCode.DE : language) {
            case EN -> en;
            case GWS -> gws;
            case DE -> de;
        };
        for (String candidate : new String[] {own, de, gws, en}) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return "";
    }

    public boolean hasInfo() {
        return !infoMarkdown(LanguageCode.DE).isEmpty();
    }

    /** The text in the given language; German, then any filled language, when that one is empty. "" when there is none. */
    public String infoMarkdown(LanguageCode language) {
        String own = switch (language == null ? LanguageCode.DE : language) {
            case EN -> infoMarkdownEn;
            case GWS -> infoMarkdownGws;
            case DE -> infoMarkdown;
        };
        for (String candidate : new String[] {own, infoMarkdown, infoMarkdownGws, infoMarkdownEn}) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return "";
    }

    @ElementCollection
    @CollectionTable(name = "bezirk_ignored_categories", joinColumns = @JoinColumn(name = "bezirk_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 64)
    private Set<EinAbCategory> ignoredCategories = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "bezirk_disabled_categories", joinColumns = @JoinColumn(name = "bezirk_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 64)
    private Set<EinAbCategory> disabledCategories = new HashSet<>();
}
