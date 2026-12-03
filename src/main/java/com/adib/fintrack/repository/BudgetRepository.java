package com.adib.fintrack.repository;

import com.adib.fintrack.dto.CategorySpendRow;
import com.adib.fintrack.entity.BudgetEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface BudgetRepository extends JpaRepository<BudgetEntity, Long> {

    // Budgets of expense categories only. If a category's type is changed later, its budget stays in the
    // table but is hidden here, and comes back if the category becomes an expense category again.
    @EntityGraph(attributePaths = "category")
    @Query("SELECT b FROM BudgetEntity b WHERE b.profile.id = :profileId AND LOWER(b.category.type) = 'expense'")
    List<BudgetEntity> findActiveByProfileId(@Param("profileId") Long profileId);

    Optional<BudgetEntity> findByIdAndProfileId(Long id, Long profileId);

    boolean existsByProfileIdAndCategoryId(Long profileId, Long categoryId);

    // Expense totals per category for a date range (both ends included)
    @Query("SELECT new com.adib.fintrack.dto.CategorySpendRow(e.category.id, SUM(e.amount)) "
            + "FROM ExpenseEntity e WHERE e.profile.id = :profileId "
            + "AND e.date BETWEEN :startDate AND :endDate GROUP BY e.category.id")
    List<CategorySpendRow> sumExpensesByCategory(
            @Param("profileId") Long profileId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );
}