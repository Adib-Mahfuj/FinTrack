package com.adib.fintrack.service;

import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.exception.ApiException;
import com.adib.fintrack.repository.CategoryRepository;
import com.adib.fintrack.repository.ExpenseRepository;
import com.adib.fintrack.repository.IncomeRepository;
import com.adib.fintrack.repository.ProfileRepository;
import com.adib.fintrack.repository.RecurringRuleRepository;
import com.adib.fintrack.repository.UserSettingsRepository;
import com.adib.fintrack.security.AuthRateLimits;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.HtmlUtils;

import java.util.Locale;

/**
 * Deletes an account and everything it owns. The password is asked again, wrong attempts are rate limited,
 * and the database work happens in one transaction: either everything is gone or nothing is.
 * Tokens of the deleted account stop working at once, because the JWT filter finds no account for them.
 */
@Slf4j
@Service
public class AccountDeletionService {

    private static final String EMAIL_SUBJECT = "Your FinTrack account has been deleted";

    private final ProfileRepository profileRepository;
    private final IncomeRepository incomeRepository;
    private final ExpenseRepository expenseRepository;
    private final CategoryRepository categoryRepository;
    private final UserSettingsRepository userSettingsRepository;
    private final RecurringRuleRepository recurringRuleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthRateLimits rateLimits;
    private final EmailService emailService;
    private final CloudinaryImageCleaner imageCleaner;
    private final TransactionTemplate transaction;

    @Value("${app.contact.email:adibmahfuj.dev@gmail.com}")
    private String contactEmail;

    public AccountDeletionService(ProfileRepository profileRepository,
                                  IncomeRepository incomeRepository,
                                  ExpenseRepository expenseRepository,
                                  CategoryRepository categoryRepository,
                                  UserSettingsRepository userSettingsRepository,
                                  RecurringRuleRepository recurringRuleRepository,
                                  PasswordEncoder passwordEncoder,
                                  AuthRateLimits rateLimits,
                                  EmailService emailService,
                                  CloudinaryImageCleaner imageCleaner,
                                  PlatformTransactionManager transactionManager) {
        this.profileRepository = profileRepository;
        this.incomeRepository = incomeRepository;
        this.expenseRepository = expenseRepository;
        this.categoryRepository = categoryRepository;
        this.userSettingsRepository = userSettingsRepository;
        this.recurringRuleRepository = recurringRuleRepository;
        this.passwordEncoder = passwordEncoder;
        this.rateLimits = rateLimits;
        this.emailService = emailService;
        this.imageCleaner = imageCleaner;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public void deleteAccount(ProfileEntity profile, String password) {
        String userKey = profile.getEmail().trim().toLowerCase(Locale.ROOT);
        // Stops a stolen token from being used to guess the password
        rateLimits.checkDeleteAccount(userKey);

        if (password == null || password.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Enter your password to delete your account");
        }
        // 400, not 401: a wrong password must not look like an expired session to the frontend
        if (!passwordEncoder.matches(password, profile.getPassword())) {
            rateLimits.recordDeleteAccountFailure(userKey);
            throw new ApiException(HttpStatus.BAD_REQUEST, "Password is incorrect");
        }
        rateLimits.clearDeleteAccount(userKey);

        Long profileId = profile.getId();
        String email = profile.getEmail();
        String imageUrl = profile.getProfileImageUrl();

        try {
            transaction.executeWithoutResult(status -> removeAllData(profileId));
        } catch (DataIntegrityViolationException e) {
            // A request of this user added data while the account was being deleted; nothing was removed
            throw new ApiException(HttpStatus.CONFLICT,
                    "Your data changed while the account was being deleted. Please try again");
        }
        log.info("Account {} deleted", profileId);

        // Only after the commit: a failed deletion must not announce itself, and neither step can fail the request
        emailService.sendEmailAsync(email, EMAIL_SUBJECT, confirmationBody());
        imageCleaner.deleteProfileImage(imageUrl);
    }

    // Foreign keys have no ON DELETE CASCADE, so the rows that point at the profile go first
    // (budgets are the exception: they are removed with their category)
    private void removeAllData(Long profileId) {
        userSettingsRepository.deleteAllByProfileId(profileId);
        // Recurring rules point at categories without a cascade, so they go before the categories
        recurringRuleRepository.deleteAllByProfileId(profileId);
        incomeRepository.deleteAllByProfileId(profileId);
        expenseRepository.deleteAllByProfileId(profileId);
        categoryRepository.deleteAllByProfileId(profileId);

        if (profileRepository.deleteProfileById(profileId) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Account not found");
        }
    }

    private String confirmationBody() {
        String contact = HtmlUtils.htmlEscape(contactEmail);
        return """
                <p>Hello,</p>
                <p>Your FinTrack account and all of its data (profile, categories, income and expense records) \
                have been deleted. This cannot be undone.</p>
                <p>If you did not do this, please contact us at <a href="mailto:%s">%s</a> right away.</p>
                <p>Thank you for trying FinTrack.</p>
                """.formatted(contact, contact);
    }
}