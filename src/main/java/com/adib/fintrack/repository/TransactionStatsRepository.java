package com.adib.fintrack.repository;

import com.adib.fintrack.dto.MonthTotalRow;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Aggregate queries over incomes and expenses for the dashboard. Both types share one implementation.
 * Every query filters by profile id and a date range, so it uses the (profile_id, date, id) indexes.
 */
@Repository
public class TransactionStatsRepository {

    public enum Kind {
        INCOME("IncomeEntity"),
        EXPENSE("ExpenseEntity");

        private final String entityName;

        Kind(String entityName) {
            this.entityName = entityName;
        }
    }

    @PersistenceContext
    private EntityManager entityManager;

    // Sum of a date range (both ends included); zero when there are no rows
    public BigDecimal sumBetween(Kind kind, Long profileId, LocalDate startDate, LocalDate endDate) {
        BigDecimal total = entityManager.createQuery(
                        "SELECT SUM(t.amount) FROM " + kind.entityName + " t WHERE t.profile.id = :profileId "
                                + "AND t.date BETWEEN :startDate AND :endDate", BigDecimal.class)
                .setParameter("profileId", profileId)
                .setParameter("startDate", startDate)
                .setParameter("endDate", endDate)
                .getSingleResult();
        return total == null ? BigDecimal.ZERO : total;
    }

    // One row per calendar month that has transactions in the range
    public List<MonthTotalRow> monthlyTotals(Kind kind, Long profileId, LocalDate startDate, LocalDate endDate) {
        return entityManager.createQuery(
                        "SELECT new com.adib.fintrack.dto.MonthTotalRow(YEAR(t.date), MONTH(t.date), SUM(t.amount)) "
                                + "FROM " + kind.entityName + " t WHERE t.profile.id = :profileId "
                                + "AND t.date BETWEEN :startDate AND :endDate "
                                + "GROUP BY YEAR(t.date), MONTH(t.date)", MonthTotalRow.class)
                .setParameter("profileId", profileId)
                .setParameter("startDate", startDate)
                .setParameter("endDate", endDate)
                .getResultList();
    }
}