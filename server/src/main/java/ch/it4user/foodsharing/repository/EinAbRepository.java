package ch.it4user.foodsharing.repository;

import ch.it4user.foodsharing.domain.entity.Bezirk;
import ch.it4user.foodsharing.domain.entity.EinAb;
import ch.it4user.foodsharing.domain.entity.EinAbCategory;
import ch.it4user.foodsharing.domain.entity.User;
import ch.it4user.foodsharing.domain.enumtype.SlotStatus;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EinAbRepository extends JpaRepository<EinAb, UUID> {

    @EntityGraph(attributePaths = {"bezirk", "category", "teacher", "teacher.bezirk"})
    java.util.Optional<EinAb> findWithTeacherById(UUID id);

    @EntityGraph(attributePaths = {"bezirk", "category", "teacher", "teacher.bezirk"})
    java.util.Optional<EinAb> findWithTeacherByIdAndBezirk(UUID id, Bezirk bezirk);

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"bezirk", "category", "teacher", "teacher.bezirk"})
    java.util.Optional<EinAb> findWithTeacherForUpdateByIdAndBezirk(UUID id, Bezirk bezirk);

    @EntityGraph(attributePaths = {"bezirk", "category", "teacher", "teacher.bezirk"})
    @Query("""
        select e from EinAb e
        where e.teacher = :teacher
          and e.bezirk = :bezirk
          and ((:pastOnly = true and e.startDateTime < current_timestamp)
            or (:pastOnly = false and e.startDateTime >= current_timestamp))
        order by case when :pastOnly = true then e.startDateTime else null end desc,
                 case when :pastOnly = false then e.startDateTime else null end asc
        """)
    Page<EinAb> findAllByTeacherAndBezirk(
            @Param("teacher") User teacher,
            @Param("bezirk") Bezirk bezirk,
            @Param("pastOnly") boolean pastOnly,
            Pageable pageable);

    @EntityGraph(attributePaths = {"bezirk", "category", "teacher"})
    @Query("""
        select e from EinAb e
        where e.teacher = :teacher
          and exists (
            select s.id from Slot s
            where s.einAb = e
              and s.status in :statuses
          )
        order by e.startDateTime asc
        """)
    List<EinAb> findAllByTeacherWithBookings(@Param("teacher") User teacher,
                                             @Param("statuses") Collection<SlotStatus> statuses);

    /** EinAbs of one giver in one category starting in [from, to): the candidates for the duplicate check. */
    @Query("""
        select e from EinAb e
        where e.teacher = :teacher
          and e.category = :category
          and e.startDateTime >= :from
          and e.startDateTime < :to
        """)
    List<EinAb> findSameDayCandidates(@Param("teacher") User teacher,
                                      @Param("category") EinAbCategory category,
                                      @Param("from") java.time.Instant from,
                                      @Param("to") java.time.Instant to);

    /** Categories the giver has EinAbs in that start at or after {@code from}, in this Bezirk. */
    @Query("select distinct e.category from EinAb e where e.teacher = :teacher and e.bezirk = :bezirk and e.startDateTime >= :from")
    List<EinAbCategory> findUpcomingCategoriesByTeacherAndBezirk(@Param("teacher") User teacher,
                                                                 @Param("bezirk") Bezirk bezirk,
                                                                 @Param("from") java.time.Instant from);

    @EntityGraph(attributePaths = {"bezirk", "category", "teacher", "teacher.bezirk"})
    Page<EinAb> findAllByBezirkOrderByStartDateTimeAsc(Bezirk bezirk, Pageable pageable);

    @EntityGraph(attributePaths = {"bezirk", "category", "teacher", "teacher.bezirk"})
    Page<EinAb> findAllByBezirkAndStartDateTimeGreaterThanEqualOrderByStartDateTimeAsc(Bezirk bezirk,
                                                                                      java.time.Instant startDateTime,
                                                                                      Pageable pageable);
}
