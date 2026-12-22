package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.EinAbCategoryGroup;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EinAbCategoryGroupRepository extends JpaRepository<EinAbCategoryGroup, UUID> {

    List<EinAbCategoryGroup> findAllByBezirkOrderBySortOrderAscNameAsc(Bezirk bezirk);
}
