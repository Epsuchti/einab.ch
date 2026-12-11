package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalActivity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StorePortalActivityRepository extends JpaRepository<StorePortalActivity, UUID> {
    List<StorePortalActivity> findTop200ByPortalOrderByCreatedAtDesc(StorePortal portal);
}
