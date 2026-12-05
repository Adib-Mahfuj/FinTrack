package com.adib.fintrack.dto;

import java.math.BigDecimal;

// Total of one calendar month (result of a grouped query)
public record MonthTotalRow(Integer year, Integer month, BigDecimal total) {
}