package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.VerificationImage;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VerificationImageRepository extends JpaRepository<VerificationImage, UUID> {

    /** Pictures no date shows, for example from a dialog the admin closed without saving. */
    @Modifying
    @Query("""
            delete from VerificationImage image
            where image.bezirk = :bezirk and image.createdAt < :before
              and not exists (select 1 from Verification verification where verification.locationImage = image)
            """)
    int deleteUnusedBefore(@Param("bezirk") Bezirk bezirk, @Param("before") Instant before);
}
