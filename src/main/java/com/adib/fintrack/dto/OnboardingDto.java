package com.adib.fintrack.dto;

/**
 * State of the getting-started checklist. The four step flags come from the user's real data,
 * so a step is done exactly when its data exists; only "dismissed" is stored.
 */
public record OnboardingDto(
        // The user hid the checklist
        boolean dismissed,
        // At least one income or expense exists
        boolean hasTransaction,
        // At least one budget exists
        boolean hasBudget,
        // At least one recurring rule exists
        boolean hasRecurring,
        // The user saved the currency settings at least once
        boolean currencyChosen
) {
}