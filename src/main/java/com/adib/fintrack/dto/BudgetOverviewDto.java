package com.adib.fintrack.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

// All budgets of the current month plus the totals the budget page shows
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BudgetOverviewDto {
    // The month the figures belong to, e.g. "2026-12"
    private String month;
    // Days left in the month, today included
    private int daysLeft;
    private BigDecimal totalBudget;
    // Spent in categories that have a budget
    private BigDecimal totalSpent;
    private BigDecimal totalPercentUsed;
    private String totalLevel;
    // Spent in expense categories that have no budget
    private BigDecimal unbudgetedSpent;
    private List<BudgetItemDto> budgets;
}