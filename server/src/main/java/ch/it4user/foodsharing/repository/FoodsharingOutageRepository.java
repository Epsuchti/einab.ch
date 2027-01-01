package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.FoodsharingOutage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FoodsharingOutageRepository extends JpaRepository<FoodsharingOutage, UUID> {
    /** Outages that were still running at or after {@code from}, newest first. */
    @Query("select o from FoodsharingOutage o where o.endedAt is null or o.endedAt > :from order by o.startedAt desc")
    List<FoodsharingOutage> findAllSince(@Param("from") Instant from);
}
