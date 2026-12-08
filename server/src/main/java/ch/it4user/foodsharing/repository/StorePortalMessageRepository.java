package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalMessage;
import ch.it4user.foodsharing.domain.enumtype.StorePortalActor;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StorePortalMessageRepository extends JpaRepository<StorePortalMessage, UUID> {
    List<StorePortalMessage> findTop200ByPortalOrderByCreatedAtDesc(StorePortal portal);
    long countByPortalAndAuthorAndCreatedAtAfter(StorePortal portal, StorePortalActor author, Instant after);
    long countByPortalAndAuthor(StorePortal portal, StorePortalActor author);
}
