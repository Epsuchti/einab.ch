package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalPickup;
import java.time.Instant;
import ch.it4user.foodsharing.domain.enumtype.StorePortalSyncStatus;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StorePortalPickupRepository extends JpaRepository<StorePortalPickup, UUID> {
    List<StorePortalPickup> findAllByPortalOrderByPickupDateAsc(StorePortal portal);
    List<StorePortalPickup> findAllByPortalAndPickupDateAfterOrderByPickupDateAsc(StorePortal portal, Instant after);
    void deleteAllByPortal(StorePortal portal);

    /** Changes of the store (moved, added, removed, edited pickups) that are not on Foodsharing yet. */
    @Query("select count(p) from StorePortalPickup p where p.portal = :portal and p.pickupDate > :now"
            + " and (p.manuallyChanged = true or p.removed = true) and p.syncStatus in :statuses")
    long countPendingChanges(@Param("portal") StorePortal portal, @Param("now") Instant now,
                             @Param("statuses") Collection<StorePortalSyncStatus> statuses);
}
