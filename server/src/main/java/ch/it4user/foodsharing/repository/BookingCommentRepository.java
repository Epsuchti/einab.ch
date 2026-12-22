package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.BookingComment;
import ch.it4user.foodsharing.domain.entity.Slot;
import ch.it4user.foodsharing.domain.entity.User;
import java.util.List;
import java.util.Collection;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingCommentRepository extends JpaRepository<BookingComment, UUID> {

    @EntityGraph(attributePaths = {"teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk", "slot"})
    List<BookingComment> findAllByBookingUserOrderByCreatedAtAsc(User bookingUser);

    @EntityGraph(attributePaths = {"teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk", "slot"})
    List<BookingComment> findAllByBookingUserInOrderByCreatedAtAsc(Collection<User> bookingUsers);

    @EntityGraph(attributePaths = {"teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk", "slot"})
    List<BookingComment> findAllBySlotAndBookingUserOrderByCreatedAtAsc(Slot slot, User bookingUser);

    /** EinAb comments on a person from other EinAbs, newest first; admin notes are left out. */
    @EntityGraph(attributePaths = {"teacher", "bookingUser", "slot", "slot.einAb", "slot.einAb.category"})
    @Query("select c from BookingComment c where c.bookingUser = :bookingUser and c.slot is not null and c.slot <> :slot"
            + " and c.adminComment = false and c.notCountedReason = false order by c.createdAt desc")
    List<BookingComment> findEarlierEinAbComments(@Param("bookingUser") User bookingUser, @Param("slot") Slot slot);

    /** Comments on the booked people of several slots at once, oldest first. */
    @EntityGraph(attributePaths = {"teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk", "slot"})
    @Query("select c from BookingComment c where c.slot in :slots and c.bookingUser = c.slot.bookingUser order by c.createdAt asc")
    List<BookingComment> findAllOnBookedPersonBySlotIn(@Param("slots") Collection<Slot> slots);

    /** Ids of the slots that already have a comment on their booked person. */
    @Query("select distinct c.slot.id from BookingComment c where c.slot in :slots and c.bookingUser = c.slot.bookingUser")
    List<UUID> findCommentedSlotIds(@Param("slots") Collection<Slot> slots);

    @EntityGraph(attributePaths = {"teacher", "bookingUser", "slot"})
    java.util.Optional<BookingComment> findWithDetailsById(UUID id);

    /** Keeps comments on the person when their slot is deleted together with its EinAb. */
    @Modifying
    @Query("update BookingComment c set c.slot = null where c.slot in :slots")
    int detachFromSlots(@Param("slots") Collection<Slot> slots);
}
