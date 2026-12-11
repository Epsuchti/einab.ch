package ch.it4user.foodsharing.domain.entity;

import ch.it4user.foodsharing.domain.enumtype.StorePortalActor;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A chat message between the store staff ({@code STORE}) and the responsible person ({@code OWNER}) of a portal. */
@Entity
@Table(name = "store_portal_messages")
@Getter
@Setter
@NoArgsConstructor
public class StorePortalMessage extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "portal_id", nullable = false)
    private StorePortal portal;

    @Enumerated(EnumType.STRING)
    @Column(name = "author", nullable = false, length = 20)
    private StorePortalActor author;

    @Column(name = "author_name", length = 255)
    private String authorName;

    @Column(name = "body", nullable = false, length = 4000)
    private String body;
}
