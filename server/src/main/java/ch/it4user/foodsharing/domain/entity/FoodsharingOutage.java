package ch.it4user.foodsharing.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One period during which Foodsharing was offline. {@code endedAt} is null while the outage is still running. */
@Entity
@Table(name = "foodsharing_outages")
@Getter
@Setter
@NoArgsConstructor
public class FoodsharingOutage extends BaseEntity {
    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;
}
