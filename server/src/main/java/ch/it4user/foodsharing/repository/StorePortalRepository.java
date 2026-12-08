package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.User;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StorePortalRepository extends JpaRepository<StorePortal, UUID> {
    Optional<StorePortal> findByToken(String token);
    Optional<StorePortal> findByStoreId(long storeId);
    List<StorePortal> findAllByOwnerOrderByStoreNameAsc(User owner);
}
