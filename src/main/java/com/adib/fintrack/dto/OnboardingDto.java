package com.adib.fintrack.dto;

/**
 * State of the welcome setup and of the getting-started checklist. The four step flags come from the user's
 * real data, so a step is done exactly when its data exists; only "welcomeCompleted" and "dismissed" are stored.
 */
public record OnboardingDto(
        // The user finished or skipped the welcome setup (shown once, right after the first sign-in)
        boolean welcomeCompleted,
        // The user hid the dashboard checklist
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