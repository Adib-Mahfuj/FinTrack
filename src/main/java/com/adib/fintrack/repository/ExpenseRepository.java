package com.adib.fintrack.repository;

import com.adib.fintrack.dto.TransactionExportRow;
import com.adib.fintrack.entity.ExpenseEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExpenseRepository extends JpaRepository<ExpenseEntity, Long> {

    List<ExpenseEntity> findByProfileIdOrderByDateDesc(Long profileId);

    // The id breaks ties between rows with the same date, so the order is always the same
    @EntityGraph(attributePaths = "category")
    List<ExpenseEntity> findTop5ByProfileIdOrderByDateDescIdDesc(Long profileId);

    // Sum of all expenses of a profile (null when there are none)
    @Query("SELECT SUM(e.amount) FROM ExpenseEntity e WHERE e.profile.id = :profileId")
    BigDecimal findTotalExpenseByProfileId(@Param("profileId") Long profileId);

    // One page of a date range + name search. The pattern comes from SearchText (lower-case, ESCAPE '!').
    // The count query and the sum query below share this WHERE, so page total and amount always agree.
    @EntityGraph(attributePaths = "category")
    @Query(value = "SELECT e FROM ExpenseEntity e WHERE e.profile.id = :profileId "
            + "AND e.date BETWEEN :startDate AND :endDate "
            + "AND LOWER(e.name) LIKE :pattern ESCAPE '!'",
            countQuery = "SELECT COUNT(e) FROM ExpenseEntity e WHERE e.profile.id = :profileId "
                    + "AND e.date BETWEEN :startDate AND :endDate "
                    + "AND LOWER(e.name) LIKE :pattern ESCAPE '!'")
    Page<ExpenseEntity> search(
            @Param("profileId") Long profileId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("pattern") String pattern,
            Pageable pageable
    );

    // Sum over every row the search above matches (null when none)
    @Query("SELECT SUM(e.amount) FROM ExpenseEntity e WHERE e.profile.id = :profileId "
            + "AND e.date BETWEEN :startDate AND :endDate "
            + "AND LOWER(e.name) LIKE :pattern ESCAPE '!'")
    BigDecimal sumSearch(
            @Param("profileId") Long profileId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("pattern") String pattern
    );

    // Unpaged date range + name search with caller-supplied sorting (bounded ranges only)
    @EntityGraph(attributePaths = "category")
    List<ExpenseEntity> findByProfileIdAndDateBetweenAndNameContainingIgnoreCase(
            Long profileId,
            LocalDate startDate,
            LocalDate endDate,
            String keyword,
            Sort sort
    );

    // Whole range in a fixed order; used by the Excel export and the email report
    @EntityGraph(attributePaths = "category")
    List<ExpenseEntity> findByProfileIdAndDateBetweenOrderByDateAscIdAsc(
            Long profileId,
            LocalDate startDate,
            LocalDate endDate
    );

    // One page of a date range; the sort comes from the Pageable
    @EntityGraph(attributePaths = "category")
    Page<ExpenseEntity> findByProfileIdAndDateBetween(
            Long profileId,
            LocalDate startDate,
            LocalDate endDate,
            Pageable pageable
    );

    // Used by the notification job
    List<ExpenseEntity> findByProfileIdAndDate(Long profileId, LocalDate date);

    // Ownership-aware lookup
    Optional<ExpenseEntity> findByIdAndProfileId(Long id, Long profileId);

    // Number of expenses using a category (blocks category deletion)
    long countByCategoryId(Long categoryId);

    // Account deletion: removes every expense of a profile in one statement, without loading rows
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM ExpenseEntity e WHERE e.profile.id = :profileId")
    int deleteAllByProfileId(@Param("profileId") Long profileId);

    // Data export: one batch of plain rows after the given id (keyset paging), so no entities pile up in memory
    @Query("SELECT new com.adib.fintrack.dto.TransactionExportRow(e.id, e.name, e.icon, e.date, e.amount, "
            + "e.category.name, e.createdAt) "
            + "FROM ExpenseEntity e WHERE e.profile.id = :profileId AND e.id > :afterId ORDER BY e.id ASC")
    List<TransactionExportRow> findExportRows(
            @Param("profileId") Long profileId,
            @Param("afterId") Long afterId,
            Pageable pageable
    );
}