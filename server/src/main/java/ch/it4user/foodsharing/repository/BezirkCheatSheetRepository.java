package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.BezirkCheatSheet;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BezirkCheatSheetRepository extends JpaRepository<BezirkCheatSheet, UUID> {

    Optional<BezirkCheatSheet> findByBezirk(Bezirk bezirk);
}
