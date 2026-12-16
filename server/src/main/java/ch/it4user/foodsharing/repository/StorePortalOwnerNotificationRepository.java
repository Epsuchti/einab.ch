package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalOwnerNotification;
import ch.it4user.foodsharing.domain.entity.User;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StorePortalOwnerNotificationRepository extends JpaRepository<StorePortalOwnerNotification, UUID> {
    Optional<StorePortalOwnerNotification> findByPortalAndUser(StorePortal portal, User user);
    List<StorePortalOwnerNotification> findAllByPortal(StorePortal portal);
}
