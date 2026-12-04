package com.adib.fintrack.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RecurringRuleDto {
    private Long id;
    private String name;
    private String icon;
    private Long categoryId;
    private String categoryName;
    // "income" or "expense", taken from the category
    private String type;
    private BigDecimal amount;
    private String frequency;
    private LocalDate startDate;
    private LocalDate endDate;
    // Only set while the rule is ACTIVE
    private LocalDate nextRunDate;
    // ACTIVE, PAUSED or ENDED
    private String status;
}