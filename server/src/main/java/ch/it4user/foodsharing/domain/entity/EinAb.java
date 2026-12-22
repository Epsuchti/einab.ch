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
import java.time.Instant;

@Entity
@Table(name = "einabs")
@Getter
@Setter
@NoArgsConstructor
public class EinAb extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bezirk_id", nullable = false)
    private Bezirk bezirk;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private EinAbCategory category;

    /** Taken from the category when saved, so changing the category later leaves planned EinAbs as they are. */
    @Column(nullable = false)
    private boolean online;

    @Column(nullable = false)
    private Instant startDateTime;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "teacher_id", nullable = false)
    private User teacher;

    @Column(nullable = false)
    private boolean visitFairteiler;

    @Column(nullable = false)
    private int slotCount;

    @Column
    private Integer minimumPickupCount;

    @Column(length = 500)
    private String location;

    @Column(length = 500)
    private String businessName;

    @Column(length = 500)
    private String privateAddress;

    @Column(length = 500)
    private String publicLocation;

    @Column(length = 500)
    private String publicGeneralLocation;

    @Column(length = 2000)
    private String onlineCallLink;

    @Column(length = 4000)
    private String privateInfo;

    @Column(length = 4000)
    private String publicInfo;
}
