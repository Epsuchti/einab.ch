package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.SupportRequestComment;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SupportRequestCommentRepository extends JpaRepository<SupportRequestComment, UUID> {

    /** Comments of several requests at once (one page of the support list), oldest first. */
    @Query("select c from SupportRequestComment c where c.supportRequest.id in :requestIds order by c.createdAt asc")
    List<SupportRequestComment> findAllForRequests(@Param("requestIds") Collection<UUID> requestIds);
}
