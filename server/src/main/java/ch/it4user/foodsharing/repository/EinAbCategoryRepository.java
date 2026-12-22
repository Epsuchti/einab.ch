package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.EinAbCategory;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EinAbCategoryRepository extends JpaRepository<EinAbCategory, UUID> {

    /** All categories of the Bezirk, deleted ones included. */
    List<EinAbCategory> findAllByBezirkOrderBySortOrderAscNameAsc(Bezirk bezirk);

    @EntityGraph(attributePaths = "bezirk")
    List<EinAbCategory> findAllByBezirkInAndDeletedAtIsNullOrderBySortOrderAscNameAsc(Collection<Bezirk> bezirke);

    /** Categories of the Bezirk that an EinAb, a cancelled booking or a saved template refers to. */
    @Query("""
        select c.id from EinAbCategory c
        where c.bezirk = :bezirk
          and (exists (select e.id from EinAb e where e.category = c)
            or exists (select b.id from BookingCancellation b where b.category = c)
            or exists (select t.id from PrivateInfoTemplate t where t.category = c))
        """)
    List<UUID> findUsedIds(@Param("bezirk") Bezirk bezirk);
}
