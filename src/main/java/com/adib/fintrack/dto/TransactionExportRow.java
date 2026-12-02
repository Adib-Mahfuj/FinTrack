package com.adib.fintrack.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

// One income or expense as read for the data export
public record TransactionExportRow(
        Long id,
        String name,
        String icon,
        LocalDate date,
        BigDecimal amount,
        String categoryName,
        LocalDateTime createdAt
) {
}