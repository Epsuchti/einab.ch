package ch.it4user.foodsharing.domain.entity;

import ch.it4user.foodsharing.domain.enumtype.LanguageCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * An EinAb category of one Bezirk. Without a group it is mandatory once for every newcomer; in a group it is one of
 * the choices. A deleted category keeps its EinAbs (they still count) and can be restored.
 */
@Entity
@Table(name = "einab_categories")
@Getter
@Setter
@NoArgsConstructor
public class EinAbCategory extends BaseEntity {

    public static final int MAX_NAME_LENGTH = 100;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bezirk_id", nullable = false)
    private Bezirk bezirk;

    /** German name; also the fallback for a language without its own name. */
    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    @Column(name = "name_en", length = MAX_NAME_LENGTH)
    private String nameEn;

    @Column(name = "name_gws", length = MAX_NAME_LENGTH)
    private String nameGws;

    /** The {@link EinAbCategoryGroup}; null means mandatory for everyone. */
    @Column(name = "group_id")
    private UUID groupId;

    /** A newcomer may book it with an EinAb-Geber:in they already had an EinAb with, in any category. */
    @Column(name = "same_teacher_allowed", nullable = false)
    private boolean sameTeacherAllowed;

    /** Counts more than once towards its group. Without a group it has no effect. */
    @Column(nullable = false)
    private boolean repeatable;

    /**
     * Offered, but counts for nothing: not towards what a newcomer needs, the required experience or the EinAb-Geber:in
     * rule, and it can always be booked. Has no group. A Fairteiler visit during such an EinAb still counts as one.
     */
    @Column(nullable = false)
    private boolean voluntary;

    /** Link instead of an address, unlimited places, no Fairteiler visit. */
    @Column(nullable = false)
    private boolean online;

    /** EinAbs in this category are the Fairteiler visit. A deleted category keeps this, so its EinAbs stay a visit. */
    @Column(name = "fairteiler_visit", nullable = false)
    private boolean fairteilerVisit;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Set for the app's standard categories, see {@link StandardEinAbCategory}; used by the import of old lists. */
    @Column(name = "standard_code", length = 64)
    private String standardCode;

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public String label(LanguageCode language) {
        return localized(language, name, nameEn, nameGws);
    }

    static String localized(LanguageCode language, String de, String en, String gws) {
        String own = language == LanguageCode.EN ? en : language == LanguageCode.GWS ? gws : de;
        return own == null || own.isBlank() ? de : own;
    }

    /** Bookings are often loaded in another session than the settings, so categories compare by id. */
    @Override
    public boolean equals(Object other) {
        return this == other
                || (other instanceof EinAbCategory category && getId() != null && getId().equals(category.getId()));
    }

    @Override
    public int hashCode() {
        return getId() == null ? 0 : getId().hashCode();
    }
}
