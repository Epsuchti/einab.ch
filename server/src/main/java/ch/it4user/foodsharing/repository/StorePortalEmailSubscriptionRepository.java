package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.StorePortal;
import ch.it4user.foodsharing.domain.entity.StorePortalEmailSubscription;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StorePortalEmailSubscriptionRepository extends JpaRepository<StorePortalEmailSubscription, UUID> {
    Optional<StorePortalEmailSubscription> findByPortalAndEmail(StorePortal portal, String email);
    Optional<StorePortalEmailSubscription> findByConfirmToken(String confirmToken);
    Optional<StorePortalEmailSubscription> findByUnsubscribeToken(String unsubscribeToken);
    long countByPortal(StorePortal portal);
    List<StorePortalEmailSubscription> findAllByPortalAndConfirmedAtIsNotNullOrderByEmailAsc(StorePortal portal);

    @Modifying
    @Query("delete from StorePortalEmailSubscription s where s.portal = :portal")
    int deleteAllByPortal(@Param("portal") StorePortal portal);

    @Modifying
    @Query("delete from StorePortalEmailSubscription s where s.confirmedAt is null and s.createdAt < :before")
    int deleteUnconfirmedBefore(@Param("before") Instant before);
}
