package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.entity.Verification;
import ch.it4user.foodsharing.domain.entity.VerificationBooking;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface VerificationBookingRepository extends JpaRepository<VerificationBooking, UUID> {

    @Query("select b from VerificationBooking b join fetch b.user where b.verification in :verifications order by b.bookedAt asc")
    List<VerificationBooking> findAllByVerificationIn(Collection<Verification> verifications);

    long countByVerification(Verification verification);

    @Query("select b from VerificationBooking b join fetch b.verification v join fetch v.bezirk where b.user = :user order by v.startDateTime desc")
    List<VerificationBooking> findAllByUserNewestFirst(User user);

    @Query("select b from VerificationBooking b join fetch b.verification v where b.user in :users order by v.startDateTime desc")
    List<VerificationBooking> findAllByUserIn(Collection<User> users);

    @Modifying
    @Query("delete from VerificationBooking b where b.user = :user")
    void deleteAllByUser(User user);
}
