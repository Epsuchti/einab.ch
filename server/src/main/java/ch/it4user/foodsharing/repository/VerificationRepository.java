package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.Verification;
import ch.it4user.foodsharing.domain.entity.VerificationImage;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface VerificationRepository extends JpaRepository<Verification, UUID> {

    List<Verification> findAllByBezirkOrderByStartDateTimeAsc(Bezirk bezirk);

    List<Verification> findAllByBezirkAndStartDateTimeAfterOrderByStartDateTimeAsc(Bezirk bezirk, Instant after);

    Optional<Verification> findByIdAndBezirk(UUID id, Bezirk bezirk);

    /** Locks the date while a place is booked, so two users cannot take the last place at the same time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from Verification v where v.id = :id and v.bezirk = :bezirk")
    Optional<Verification> findForUpdateByIdAndBezirk(UUID id, Bezirk bezirk);

    boolean existsByLocationImage(VerificationImage locationImage);
}
