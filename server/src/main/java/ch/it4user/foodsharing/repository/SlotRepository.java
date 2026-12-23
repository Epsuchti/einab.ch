package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.EinAb;
import ch.it4user.foodsharing.domain.entity.EinAbCategory;
import ch.it4user.foodsharing.domain.entity.Slot;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.SlotStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SlotRepository extends JpaRepository<Slot, UUID> {

    /** Counted bookings whose EinAb started in the window, that have no comment yet and were not reminded about. */
    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "teacher", "bookingUser"})
    @Query("""
        select s from Slot s
        where s.status in :statuses
          and s.bookingUser is not null
          and s.bookingUser.active = true
          and s.commentReminderSentAt is null
          and s.einAb.startDateTime > :startedAfter
          and s.einAb.startDateTime <= :startedBefore
          and not exists (select c.id from BookingComment c where c.slot = s)
        order by s.einAb.startDateTime asc
        """)
    List<Slot> findAllAwaitingCommentReminder(@Param("statuses") Collection<SlotStatus> statuses,
                                              @Param("startedAfter") java.time.Instant startedAfter,
                                              @Param("startedBefore") java.time.Instant startedBefore);

    /**
     * Free places for the list of free EinAbs. With a {@code bookingUser} only those the person can book;
     * {@link ch.it4user.foodsharing.service.CategoryRules} decides about the categories: {@code categoryIds} are the
     * bookable ones, {@code categoryIdsWithoutVisit} those that also work without a Fairteiler visit.
     */
    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk"})
    @Query("""
        select s from Slot s
        where s.status = ch.it4user.foodsharing.domain.enumtype.SlotStatus.AVAILABLE
          and s.einAb.bezirk = :bezirk
          and s.einAb.startDateTime > current_timestamp
          and s.einAb.category.id in :categoryIds
          and (s.einAb.visitFairteiler = true or s.einAb.category.id in :categoryIdsWithoutVisit)
          and (
            :visitFairteiler is null
            or (:visitFairteiler = true
              and (s.einAb.visitFairteiler = true or s.einAb.category.id in :visitCategoryIds))
            or (:visitFairteiler = false
              and s.einAb.visitFairteiler = false and s.einAb.category.id not in :visitCategoryIds)
          )
          and (
            :bookingUser is null
            or not exists (
              select bookedEinAbSlot.id from Slot bookedEinAbSlot
              where bookedEinAbSlot.bookingUser = :bookingUser
                and bookedEinAbSlot.status in (
                  ch.it4user.foodsharing.domain.enumtype.SlotStatus.BOOKED,
                  ch.it4user.foodsharing.domain.enumtype.SlotStatus.DONE
                )
                and bookedEinAbSlot.einAb = s.einAb
            )
          )
          and (
            :bookingUser is null
            or s.einAb.category.sameTeacherAllowed = true
            or s.einAb.category.voluntary = true
            or not exists (
              select bookedSlot.id from Slot bookedSlot
              where bookedSlot.bookingUser = :bookingUser
                and bookedSlot.status in (
                  ch.it4user.foodsharing.domain.enumtype.SlotStatus.BOOKED,
                  ch.it4user.foodsharing.domain.enumtype.SlotStatus.DONE
                )
                and bookedSlot.einAb.bezirk = :bezirk
                and bookedSlot.teacher = s.teacher
                and bookedSlot.einAb.category.voluntary = false
            )
          )
          and (
            :bookingUser is null
            or s.einAb.minimumPickupCount is null
            or s.einAb.minimumPickupCount <= 0
            or s.einAb.category.voluntary = true
            or (
              select count(experienceSlot) from Slot experienceSlot
              where experienceSlot.bookingUser = :bookingUser
                and experienceSlot.status in (
                  ch.it4user.foodsharing.domain.enumtype.SlotStatus.BOOKED,
                  ch.it4user.foodsharing.domain.enumtype.SlotStatus.DONE
                )
                and experienceSlot.einAb.bezirk = :bezirk
                and experienceSlot.einAb.startDateTime < s.einAb.startDateTime
                and experienceSlot.einAb.category.voluntary = false
            ) >= s.einAb.minimumPickupCount
          )
          and (
            :searchPattern is null
            or lower(s.einAb.teacher.name) like :searchPattern
            or lower(coalesce(s.einAb.publicLocation, '')) like :searchPattern
            or lower(coalesce(s.einAb.location, '')) like :searchPattern
          )
        order by s.einAb.startDateTime asc
        """)
    Page<Slot> findAvailableSlots(@Param("bezirk") Bezirk bezirk,
                                  @Param("searchPattern") String searchPattern,
                                  @Param("categoryIds") Collection<UUID> categoryIds,
                                  @Param("categoryIdsWithoutVisit") Collection<UUID> categoryIdsWithoutVisit,
                                  @Param("visitCategoryIds") Collection<UUID> visitCategoryIds,
                                  @Param("visitFairteiler") Boolean visitFairteiler,
                                  @Param("bookingUser") User bookingUser,
                                  Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    @Query("""
        select s from Slot s
        where s.id = :id
          and exists (
            select e.id from EinAb e
            where e = s.einAb and e.bezirk = :bezirk
          )
        """)
    Optional<Slot> findForUpdateByIdAndBezirk(@Param("id") UUID id, @Param("bezirk") Bezirk bezirk);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    Optional<Slot> findByIdAndEinAbBezirk(UUID id, Bezirk bezirk);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.teacher", "teacher", "bookingUser"})
    List<Slot> findAllByIdInAndEinAbBezirk(Collection<UUID> ids, Bezirk bezirk);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    List<Slot> findAllByEinAbInOrderByEinAbStartDateTimeAsc(Collection<EinAb> einAbs);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    @Query("""
        select s from Slot s
        where s.status in :statuses
          and s.einAb.bezirk = :bezirk
        order by s.einAb.startDateTime asc
        """)
    Page<Slot> findAllByStatusInAndBezirkOrderByEinAbStartDateTimeAsc(@Param("statuses") Collection<SlotStatus> statuses,
                                                                     @Param("bezirk") Bezirk bezirk,
                                                                     Pageable pageable);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    @Query("""
        select s from Slot s
        where s.bookingUser in :users
          and s.status in :statuses
          and s.bookingUser.active = true
          and s.einAb.bezirk = :bezirk
        order by s.einAb.startDateTime desc
        """)
    List<Slot> findAllByActiveBookingUsersAndStatusesAndBezirk(@Param("users") Collection<User> users,
                                                               @Param("statuses") Collection<SlotStatus> statuses,
                                                               @Param("bezirk") Bezirk bezirk);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    @Query("""
        select s from Slot s
        where s.bookingUser in :users
          and s.status in :statuses
          and s.bookingUser.active = true
        order by s.einAb.startDateTime desc
        """)
    List<Slot> findAllByActiveBookingUsersAndStatuses(@Param("users") Collection<User> users,
                                                      @Param("statuses") Collection<SlotStatus> statuses);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    @Query("""
        select s from Slot s
        where s.bookingUser = :bookingUser
          and s.status in :statuses
          and s.einAb.bezirk = :bezirk
        order by s.einAb.startDateTime asc
        """)
    Page<Slot> findAllByBookingUserAndStatusesAndBezirk(@Param("bookingUser") User bookingUser,
                                                        @Param("statuses") Collection<SlotStatus> statuses,
                                                        @Param("bezirk") Bezirk bezirk,
                                                        Pageable pageable);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    @Query("""
        select s from Slot s
        where (s.einAb.teacher = :teacher or s.teacher = :teacher)
          and s.einAb.bezirk = :bezirk
          and s.status in :statuses
        order by s.einAb.startDateTime desc
        """)
    Page<Slot> findAllByTeacherAndStatusesAndBezirk(@Param("teacher") User teacher,
                                                    @Param("statuses") Collection<SlotStatus> statuses,
                                                    @Param("bezirk") Bezirk bezirk,
                                                    Pageable pageable);

    /**
     * Everything the person has booked or done in the Bezirk, past and upcoming, for the booking rules. Bookings
     * attended the normal way stay BOOKED; only EinAbs entered afterwards are DONE.
     */
    @EntityGraph(attributePaths = {"einAb", "einAb.category", "teacher"})
    @Query("""
        select s from Slot s
        where s.bookingUser = :bookingUser
          and s.einAb.bezirk = :bezirk
          and s.status in (
            ch.it4user.foodsharing.domain.enumtype.SlotStatus.BOOKED,
            ch.it4user.foodsharing.domain.enumtype.SlotStatus.DONE
          )
        order by s.einAb.startDateTime asc
        """)
    List<Slot> findAllCountingBookings(@Param("bookingUser") User bookingUser, @Param("bezirk") Bezirk bezirk);

    boolean existsByBookingUserAndStatusInAndEinAb(User bookingUser,
                                                   Collection<SlotStatus> statuses,
                                                   EinAb einAb);

    boolean existsByEinAbAndStatusIn(EinAb einAb, Collection<SlotStatus> statuses);

    boolean existsByBookingUserAndStatusInAndTeacherAndEinAbStartDateTime(User bookingUser,
                                                                           Collection<SlotStatus> statuses,
                                                                           User teacher,
                                                                           java.time.Instant startDateTime);

    @Query("""
        select distinct s.einAb.id from Slot s
        where s.einAb in :einAbs
          and s.status in :statuses
        """)
    List<UUID> findEinAbIdsWithSlotsInStatuses(@Param("einAbs") Collection<EinAb> einAbs,
                                               @Param("statuses") Collection<SlotStatus> statuses);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    List<Slot> findAllByEinAbOrderByCreatedAtAsc(EinAb einAb);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "bookingUser"})
    List<Slot> findAllByEinAbInAndStatusInOrderByBookedAtAsc(Collection<EinAb> einAbs, Collection<SlotStatus> statuses);

    @Query("select s from Slot s where s.einAb.category = :category and s.status in :statuses")
    List<Slot> findAllByEinAbCategoryAndStatusIn(@Param("category") EinAbCategory category,
                                                 @Param("statuses") Collection<SlotStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Slot s where s.einAb = :einAb")
    List<Slot> findAllForUpdateByEinAb(@Param("einAb") EinAb einAb);

    @EntityGraph(attributePaths = {"einAb", "einAb.category", "einAb.bezirk", "einAb.teacher", "einAb.teacher.bezirk", "teacher", "teacher.bezirk", "bookingUser", "bookingUser.bezirk"})
    @Query("""
        select s from Slot s
        where s.einAb.id = :einAbId
          and s.status in :statuses
          and s.bookingUser.active = true
        order by s.createdAt asc
        """)
    List<Slot> findAllByEinAbIdAndStatusIn(@Param("einAbId") UUID einAbId,
                                           @Param("statuses") Collection<SlotStatus> statuses);

    @EntityGraph(attributePaths = {"einAb", "einAb.category"})
    List<Slot> findAllByEinAbBezirkAndEinAbStartDateTimeBetween(Bezirk bezirk, java.time.Instant from, java.time.Instant to);

    long countByTeacherAndStatusAndEinAbStartDateTimeAfter(User teacher, SlotStatus status, java.time.Instant after);
}
