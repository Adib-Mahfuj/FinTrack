package com.adib.fintrack.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

// Answer of every /recurring-rules endpoint: the refreshed list plus how many transactions this request created
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RecurringOverviewDto {
    private List<RecurringRuleDto> rules;
    private int created;
}