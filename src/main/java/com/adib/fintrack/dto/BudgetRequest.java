package com.adib.fintrack.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

// Body of POST /budgets (both fields) and PUT /budgets/{id} (only amountLimit is used)
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BudgetRequest {
    private Long categoryId;
    private BigDecimal amountLimit;
}