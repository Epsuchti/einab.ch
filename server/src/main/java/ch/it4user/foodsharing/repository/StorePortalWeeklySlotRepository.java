package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalWeeklySlot;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StorePortalWeeklySlotRepository extends JpaRepository<StorePortalWeeklySlot, UUID> {
    List<StorePortalWeeklySlot> findAllByPortalOrderByWeekdayAscStartTimeAsc(StorePortal portal);
    void deleteAllByPortal(StorePortal portal);
}
