package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.BezirkCheatSheetPdf;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BezirkCheatSheetPdfRepository extends JpaRepository<BezirkCheatSheetPdf, UUID> {

    Optional<BezirkCheatSheetPdf> findByBezirk(Bezirk bezirk);
}
