package com.adib.fintrack.controller;

import com.adib.fintrack.dto.ExpenseDto;
import com.adib.fintrack.dto.IncomeDto;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.exception.ApiException;
import com.adib.fintrack.service.*;
import com.adib.fintrack.util.CooldownGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/email")
public class EmailController {

    // Minimum gap between two report emails of the same kind for the same user
    private static final Duration REPORT_COOLDOWN = Duration.ofSeconds(60);

    private final IncomeService incomeService;
    private final ExcelService excelService;
    private final EmailService emailService;
    private final ProfileService profileService;
    private final ExpenseService expenseService;
    private final CooldownGuard cooldownGuard;

    @GetMapping("/income-excel")
    public ResponseEntity<Void> emailIncomeExcel() throws IOException {
        ProfileEntity profile = profileService.getCurrentProfile();
        String cooldownKey = acquireCooldown(profile, "income");

        try {
            List<IncomeDto> incomes = incomeService.getCurrentMonthIncomesForCurrentUser();
            byte[] file = excelService.generateIncomeExcel(incomes);

            emailService.sendEmailWithAttachment(
                    profile.getEmail(), "Your FinTrack Income Report",
                    reportBody(profile, "income"), file, "income_details.xlsx");
        } catch (IOException | RuntimeException e) {
            // The report was not sent, so the user may try again right away
            cooldownGuard.release(cooldownKey);
            throw e;
        }

        return ResponseEntity.ok().build();
    }

    @GetMapping("/expense-excel")
    public ResponseEntity<Void> emailExpenseExcel() throws IOException {
        ProfileEntity profile = profileService.getCurrentProfile();
        String cooldownKey = acquireCooldown(profile, "expense");

        try {
            List<ExpenseDto> expenses = expenseService.getCurrentMonthExpensesForCurrentUser();
            byte[] file = excelService.generateExpenseExcel(expenses);

            emailService.sendEmailWithAttachment(
                    profile.getEmail(), "Your FinTrack Expense Report",
                    reportBody(profile, "expense"), file, "expense_details.xlsx");
        } catch (IOException | RuntimeException e) {
            cooldownGuard.release(cooldownKey);
            throw e;
        }

        return ResponseEntity.ok().build();
    }

    // Rejects the request with 429 while the previous report email is still cooling down
    private String acquireCooldown(ProfileEntity profile, String reportType) {
        String key = "report-" + reportType + ":" + profile.getId();
        if (!cooldownGuard.tryAcquire(key, REPORT_COOLDOWN)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "A report was sent a moment ago. Please wait a minute before sending another");
        }
        return key;
    }

    private String reportBody(ProfileEntity profile, String reportType) {
        return "<p>Hi " + HtmlUtils.htmlEscape(profile.getFullName()) + ",</p>"
                + "<p>Please find your " + reportType + " report attached.</p>"
                + "<p>Regards,<br/>FinTrack</p>";
    }
}