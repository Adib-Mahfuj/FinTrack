package com.adib.fintrack.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

// Body of POST /recurring-rules (all fields) and PUT /recurring-rules/{id}
// (frequency and startDate are ignored there: the schedule cannot be changed after creation)
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecurringRuleRequest {
    private Long categoryId;
    private String name;
    private String icon;
    private BigDecimal amount;
    private String frequency;
    private LocalDate startDate;
    private LocalDate endDate;
}