package com.adib.fintrack.dto;

import java.math.BigDecimal;

// Total spent in one category over a period (result of a grouped query)
public record CategorySpendRow(Long categoryId, BigDecimal total) {
}