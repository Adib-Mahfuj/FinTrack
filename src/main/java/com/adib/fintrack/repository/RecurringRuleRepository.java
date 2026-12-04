package com.adib.fintrack.repository;

import com.adib.fintrack.entity.RecurringRuleEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RecurringRuleRepository extends JpaRepository<RecurringRuleEntity, Long> {

    @EntityGraph(attributePaths = "category")
    List<RecurringRuleEntity> findByProfileId(Long profileId);

    Optional<RecurringRuleEntity> findByIdAndProfileId(Long id, Long profileId);

    long countByProfileId(Long profileId);

    // Blocks deleting a category, or changing its type, while rules still use it
    long countByCategoryId(Long categoryId);

    // Ids of active rules with an occurrence that is due (not past the end date), oldest first
    @Query("SELECT r.id FROM RecurringRuleEntity r WHERE r.active = true AND r.nextRunDate <= :today "
            + "AND (r.endDate IS NULL OR r.nextRunDate <= r.endDate) ORDER BY r.nextRunDate, r.id")
    List<Long> findDueIds(@Param("today") LocalDate today, Pageable pageable);

    @Query("SELECT r.id FROM RecurringRuleEntity r WHERE r.profile.id = :profileId AND r.active = true "
            + "AND r.nextRunDate <= :today AND (r.endDate IS NULL OR r.nextRunDate <= r.endDate) "
            + "ORDER BY r.nextRunDate, r.id")
    List<Long> findDueIdsByProfile(@Param("profileId") Long profileId,
                                   @Param("today") LocalDate today,
                                   Pageable pageable);

    // Account deletion: the rules must go before the categories and the profile
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM RecurringRuleEntity r WHERE r.profile.id = :profileId")
    int deleteAllByProfileId(@Param("profileId") Long profileId);
}