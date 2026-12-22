package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.BookingCancellation;
import ch.it4user.foodsharing.domain.entity.User;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingCancellationRepository extends JpaRepository<BookingCancellation, UUID> {

    @EntityGraph(attributePaths = {"bookingUser", "category"})
    List<BookingCancellation> findAllByBookingUserInOrderByCancelledAtDesc(Collection<User> bookingUsers);

    @EntityGraph(attributePaths = {"bookingUser", "category"})
    List<BookingCancellation> findAllByBookingUserInAndBezirkOrderByCancelledAtDesc(Collection<User> bookingUsers, Bezirk bezirk);
}
