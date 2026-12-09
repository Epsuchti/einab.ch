package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalWeeklySlot;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StorePortalWeeklySlotRepository extends JpaRepository<StorePortalWeeklySlot, UUID> {
    /** The current weekly plan. */
    List<StorePortalWeeklySlot> findAllByPortalAndValidFromIsNullOrderByWeekdayAscStartTimeAsc(StorePortal portal);
    /** The planned weekly plan (all with the same {@code validFrom}), if any. */
    List<StorePortalWeeklySlot> findAllByPortalAndValidFromIsNotNullOrderByWeekdayAscStartTimeAsc(StorePortal portal);
    void deleteAllByPortalAndValidFromIsNull(StorePortal portal);
    void deleteAllByPortalAndValidFromIsNotNull(StorePortal portal);
}
