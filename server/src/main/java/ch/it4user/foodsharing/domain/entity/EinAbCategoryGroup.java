package ch.it4user.foodsharing.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Categories of which every newcomer does exactly {@code requiredCount} EinAbs; more cannot be booked. */
@Entity
@Table(name = "einab_category_groups")
@Getter
@Setter
@NoArgsConstructor
public class EinAbCategoryGroup extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bezirk_id", nullable = false)
    private Bezirk bezirk;

    /** German name; also the fallback for a language without its own name. */
    @Column(nullable = false, length = EinAbCategory.MAX_NAME_LENGTH)
    private String name;

    @Column(name = "name_en", length = EinAbCategory.MAX_NAME_LENGTH)
    private String nameEn;

    @Column(name = "name_gws", length = EinAbCategory.MAX_NAME_LENGTH)
    private String nameGws;

    @Column(name = "required_count", nullable = false)
    private int requiredCount = 1;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
