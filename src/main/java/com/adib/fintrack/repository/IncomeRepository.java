package com.adib.fintrack.repository;

import com.adib.fintrack.dto.TransactionExportRow;
import com.adib.fintrack.entity.IncomeEntity;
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

public interface IncomeRepository extends JpaRepository<IncomeEntity, Long> {

    List<IncomeEntity> findByProfileIdOrderByDateDesc(Long profileId);

    // The id breaks ties between rows with the same date, so the order is always the same
    @EntityGraph(attributePaths = "category")
    List<IncomeEntity> findTop5ByProfileIdOrderByDateDescIdDesc(Long profileId);

    // Sum of all incomes of a profile (null when there are none)
    @Query("SELECT SUM(i.amount) FROM IncomeEntity i WHERE i.profile.id = :profileId")
    BigDecimal findTotalIncomeByProfileId(@Param("profileId") Long profileId);

    // One page of a date range + name search. The pattern comes from SearchText (lower-case, ESCAPE '!').
    // The count query and the sum query below share this WHERE, so page total and amount always agree.
    @EntityGraph(attributePaths = "category")
    @Query(value = "SELECT i FROM IncomeEntity i WHERE i.profile.id = :profileId "
            + "AND i.date BETWEEN :startDate AND :endDate "
            + "AND LOWER(i.name) LIKE :pattern ESCAPE '!'",
            countQuery = "SELECT COUNT(i) FROM IncomeEntity i WHERE i.profile.id = :profileId "
                    + "AND i.date BETWEEN :startDate AND :endDate "
                    + "AND LOWER(i.name) LIKE :pattern ESCAPE '!'")
    Page<IncomeEntity> search(
            @Param("profileId") Long profileId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("pattern") String pattern,
            Pageable pageable
    );

    // Sum over every row the search above matches (null when none)
    @Query("SELECT SUM(i.amount) FROM IncomeEntity i WHERE i.profile.id = :profileId "
            + "AND i.date BETWEEN :startDate AND :endDate "
            + "AND LOWER(i.name) LIKE :pattern ESCAPE '!'")
    BigDecimal sumSearch(
            @Param("profileId") Long profileId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("pattern") String pattern
    );

    // Unpaged date range + name search with caller-supplied sorting (bounded ranges only)
    @EntityGraph(attributePaths = "category")
    List<IncomeEntity> findByProfileIdAndDateBetweenAndNameContainingIgnoreCase(
            Long profileId,
            LocalDate startDate,
            LocalDate endDate,
            String keyword,
            Sort sort
    );

    // Whole range in a fixed order; used by the Excel export and the email report
    @EntityGraph(attributePaths = "category")
    List<IncomeEntity> findByProfileIdAndDateBetweenOrderByDateAscIdAsc(
            Long profileId,
            LocalDate startDate,
            LocalDate endDate
    );

    // One page of a date range; the sort comes from the Pageable
    @EntityGraph(attributePaths = "category")
    Page<IncomeEntity> findByProfileIdAndDateBetween(
            Long profileId,
            LocalDate startDate,
            LocalDate endDate,
            Pageable pageable
    );

    // Ownership-aware lookup
    Optional<IncomeEntity> findByIdAndProfileId(Long id, Long profileId);

    // Number of incomes using a category (blocks category deletion)
    long countByCategoryId(Long categoryId);

    // Account deletion: removes every income of a profile in one statement, without loading rows
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM IncomeEntity i WHERE i.profile.id = :profileId")
    int deleteAllByProfileId(@Param("profileId") Long profileId);

    // Data export: one batch of plain rows after the given id (keyset paging), so no entities pile up in memory
    @Query("SELECT new com.adib.fintrack.dto.TransactionExportRow(i.id, i.name, i.icon, i.date, i.amount, "
            + "i.category.name, i.createdAt) "
            + "FROM IncomeEntity i WHERE i.profile.id = :profileId AND i.id > :afterId ORDER BY i.id ASC")
    List<TransactionExportRow> findExportRows(
            @Param("profileId") Long profileId,
            @Param("afterId") Long afterId,
            Pageable pageable
    );
}