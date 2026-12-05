package com.adib.fintrack.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Everything the dashboard insight cards need, computed in SQL on the server.
 * Percent values are plain numbers (12.5 means 12.5%); a percent is null when there is no baseline to compare with.
 */
public record DashboardInsightsDto(
        // The month the figures belong to, e.g. "2026-12"
        String month,
        int dayOfMonth,
        int daysInMonth,
        Comparison income,
        Comparison expense,
        Comparison net,
        // Net / income of this month; null when there is no income
        BigDecimal savingsRate,
        // Same for the previous full month
        BigDecimal previousSavingsRate,
        // Null when no expense was recorded this month
        TopCategory topCategory,
        // Oldest first; the last point is the current month. Months before the first transaction are left out.
        List<MonthPoint> trend,
        // Average net of up to the last 3 full months in the trend; null when there is no full month yet
        BigDecimal averageNet,
        int averageMonths,
        Upcoming upcoming,
        int budgetCount,
        // Budgets that need attention, riskiest first (at most 3)
        List<BudgetAlert> budgetAlerts
) {

    // current = the whole current month; previousSamePeriod = the same number of days of the previous month,
    // so the change is a fair comparison; previousFullMonth is the finished previous month
    public record Comparison(BigDecimal current, BigDecimal previousSamePeriod, BigDecimal previousFullMonth,
                             BigDecimal changePercent) {
    }

    public record TopCategory(Long categoryId, String name, String icon, BigDecimal amount,
                              BigDecimal sharePercent, BigDecimal previousAmount, BigDecimal changePercent) {
    }

    public record MonthPoint(String month, BigDecimal income, BigDecimal expense, BigDecimal net) {
    }

    // Active recurring rules that still run after today in the current month
    public record Upcoming(BigDecimal incomeAmount, BigDecimal expenseAmount, int incomeCount, int expenseCount,
                           BigDecimal projectedNet) {
    }

    // level: OK, WARNING or EXCEEDED (from BudgetService); willExceed: upcoming recurring expenses reach the limit
    public record BudgetAlert(Long categoryId, String categoryName, String categoryIcon, BigDecimal amountLimit,
                              BigDecimal spent, BigDecimal percentUsed, String level,
                              BigDecimal upcomingRecurring, boolean willExceed) {
    }
}