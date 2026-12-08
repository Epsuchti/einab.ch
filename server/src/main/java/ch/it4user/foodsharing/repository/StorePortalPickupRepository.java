package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalPickup;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StorePortalPickupRepository extends JpaRepository<StorePortalPickup, UUID> {
    List<StorePortalPickup> findAllByPortalOrderByPickupDateAsc(StorePortal portal);
    List<StorePortalPickup> findAllByPortalAndPickupDateAfterOrderByPickupDateAsc(StorePortal portal, Instant after);
    void deleteAllByPortal(StorePortal portal);
}
