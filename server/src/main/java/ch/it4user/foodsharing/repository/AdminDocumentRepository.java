package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.AdminDocument;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AdminDocumentRepository extends JpaRepository<AdminDocument, UUID> {

    @Query("select d from AdminDocument d left join fetch d.createdBy left join fetch d.updatedBy order by lower(d.title), d.createdAt")
    List<AdminDocument> findAllSorted();

    Optional<AdminDocument> findByShareToken(String shareToken);
}
