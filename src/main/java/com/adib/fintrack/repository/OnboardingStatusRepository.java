package com.adib.fintrack.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

/**
 * One cheap query for the getting-started checklist: does the user already own a transaction, a budget,
 * a recurring rule and a settings row? Each part is an EXISTS on an indexed profile_id column.
 */
@Repository
public class OnboardingStatusRepository {

    public record Progress(boolean hasTransaction, boolean hasBudget, boolean hasRecurring, boolean currencyChosen) {
    }

    private static final String PROGRESS_SQL = """
            SELECT (EXISTS (SELECT 1 FROM tbl_incomes WHERE profile_id = :profileId)
                        OR EXISTS (SELECT 1 FROM tbl_expenses WHERE profile_id = :profileId)),
                   EXISTS (SELECT 1 FROM tbl_budgets WHERE profile_id = :profileId),
                   EXISTS (SELECT 1 FROM tbl_recurring_rules WHERE profile_id = :profileId),
                   EXISTS (SELECT 1 FROM tbl_user_settings WHERE profile_id = :profileId)
            """;

    @PersistenceContext
    private EntityManager entityManager;

    public Progress findProgress(Long profileId) {
        Object[] row = (Object[]) entityManager.createNativeQuery(PROGRESS_SQL)
                .setParameter("profileId", profileId)
                .getSingleResult();
        return new Progress(flag(row[0]), flag(row[1]), flag(row[2]), flag(row[3]));
    }

    private static boolean flag(Object value) {
        if (value instanceof Boolean bool) return bool;
        return value instanceof Number number && number.intValue() != 0;
    }
}