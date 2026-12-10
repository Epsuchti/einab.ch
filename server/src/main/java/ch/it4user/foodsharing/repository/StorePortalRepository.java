package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.User;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StorePortalRepository extends JpaRepository<StorePortal, UUID> {
    Optional<StorePortal> findByToken(String token);
    Optional<StorePortal> findByStoreId(long storeId);
    List<StorePortal> findAllByStoreIdIn(java.util.Collection<Long> storeIds);
    List<StorePortal> findAllByOwnerOrderByStoreNameAsc(User owner);

    /** Portals with work due on Foodsharing. */
    @Query("select p.id from StorePortal p where p.nextSyncAt is null or p.nextSyncAt <= :now")
    List<UUID> findIdsDueForSync(@Param("now") Instant now);
}
