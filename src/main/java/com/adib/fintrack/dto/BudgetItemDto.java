package com.adib.fintrack.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

// One budget with this month's spending
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BudgetItemDto {
    private Long id;
    private Long categoryId;
    private String categoryName;
    private String categoryIcon;
    private BigDecimal amountLimit;
    private BigDecimal spent;
    // amountLimit - spent; negative when the budget is exceeded
    private BigDecimal remaining;
    // Share of the limit already used, rounded down to one decimal (82.5 means 82.5%)
    private BigDecimal percentUsed;
    // OK, WARNING (80% or more used) or EXCEEDED (100% or more used)
    private String level;
}