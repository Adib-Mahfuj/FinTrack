package com.adib.fintrack.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Creates the due recurring transactions for everyone. The app-open catch-up covers days the server slept.
@Slf4j
@Component
@RequiredArgsConstructor
public class RecurringRuleScheduler {

    private final RecurringRuleService recurringRuleService;

    // 9 PM, before the 10 PM reminder and the 11 PM expense summary, so the summary includes today's auto expenses
    @Scheduled(cron = "0 0 21 * * *", zone = "Asia/Dhaka")
    public void createDueTransactions() {
        log.info("Job started: createDueTransactions()");
        try {
            int created = recurringRuleService.processAllDue();
            log.info("Job completed: createDueTransactions() - Transactions created: {}", created);
        } catch (Exception e) {
            log.error("Job failed: createDueTransactions() - Error: {}", e.getMessage(), e);
        }
    }
}