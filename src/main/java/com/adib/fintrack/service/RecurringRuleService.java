package com.adib.fintrack.service;

import com.adib.fintrack.dto.RecurringOverviewDto;
import com.adib.fintrack.dto.RecurringRuleDto;
import com.adib.fintrack.dto.RecurringRuleRequest;
import com.adib.fintrack.entity.CategoryEntity;
import com.adib.fintrack.entity.ExpenseEntity;
import com.adib.fintrack.entity.IncomeEntity;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.entity.RecurrenceFrequency;
import com.adib.fintrack.entity.RecurringRuleEntity;
import com.adib.fintrack.exception.ApiException;
import com.adib.fintrack.repository.CategoryRepository;
import com.adib.fintrack.repository.ExpenseRepository;
import com.adib.fintrack.repository.IncomeRepository;
import com.adib.fintrack.repository.RecurringRuleRepository;
import com.adib.fintrack.util.RecurrenceSchedule;
import com.adib.fintrack.util.TransactionValidator;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Recurring income and expense rules. Due occurrences become normal income/expense rows in two places:
 * the daily job and a catch-up when the user opens the app (the free server may sleep through the job).
 * Each rule is processed in its own transaction under a row lock, and its next run date moves in the same
 * transaction as the inserts, so parallel runs can never create the same occurrence twice.
 */
@Slf4j
@Service
public class RecurringRuleService {

    private static final int MAX_RULES_PER_PROFILE = 50;
    // One run creates at most this many missed occurrences per rule; the rest follows on the next run
    private static final int MAX_OCCURRENCES_PER_RUN = 31;
    // Safety cap for one scheduled run over all users
    private static final int SCHEDULED_BATCH_SIZE = 500;
    private static final int MAX_YEARS_AHEAD = 10;
    private static final int MAX_ICON_LENGTH = 255;

    private static final String ACTIVE = "ACTIVE";
    private static final String PAUSED = "PAUSED";
    private static final String ENDED = "ENDED";

    private static final String DUPLICATE_MESSAGE = "An identical recurring rule already exists";
    private static final String NOT_FOUND_MESSAGE = "Recurring rule not found";

    // Active rules first (soonest run first), then paused, then ended
    private static final Comparator<RecurringRuleDto> DISPLAY_ORDER = Comparator
            .comparingInt((RecurringRuleDto rule) -> statusRank(rule.getStatus()))
            .thenComparing(RecurringRuleDto::getNextRunDate, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(RecurringRuleDto::getName, String.CASE_INSENSITIVE_ORDER);

    private final RecurringRuleRepository ruleRepository;
    private final CategoryRepository categoryRepository;
    private final IncomeRepository incomeRepository;
    private final ExpenseRepository expenseRepository;
    private final ProfileService profileService;
    private final TransactionTemplate transaction;

    @PersistenceContext
    private EntityManager entityManager;

    public RecurringRuleService(RecurringRuleRepository ruleRepository,
                                CategoryRepository categoryRepository,
                                IncomeRepository incomeRepository,
                                ExpenseRepository expenseRepository,
                                ProfileService profileService,
                                PlatformTransactionManager transactionManager) {
        this.ruleRepository = ruleRepository;
        this.categoryRepository = categoryRepository;
        this.incomeRepository = incomeRepository;
        this.expenseRepository = expenseRepository;
        this.profileService = profileService;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // ---------------------------------------------------------------------------------------------
    // Requests of the signed-in user
    // ---------------------------------------------------------------------------------------------

    public RecurringOverviewDto getOverview() {
        return buildOverview(profileService.getCurrentProfile().getId(), 0);
    }

    // Called once per day when the user opens the app
    public RecurringOverviewDto catchUpCurrentUser() {
        Long profileId = profileService.getCurrentProfile().getId();
        return buildOverview(profileId, catchUp(profileId));
    }

    public RecurringOverviewDto create(RecurringRuleRequest request) {
        ProfileEntity profile = profileService.getCurrentProfile();

        String name = TransactionValidator.requireName(request.getName());
        TransactionValidator.requirePositiveAmount(request.getAmount());
        String icon = normalizeIcon(request.getIcon());
        RecurrenceFrequency frequency = parseFrequency(request.getFrequency());
        LocalDate startDate = requireStartDate(request.getStartDate());
        LocalDate endDate = checkEndDate(request.getEndDate(), startDate);

        try {
            transaction.executeWithoutResult(status -> {
                CategoryEntity category = findOwnedCategory(request.getCategoryId(), profile.getId());
                if (ruleRepository.countByProfileId(profile.getId()) >= MAX_RULES_PER_PROFILE) {
                    throw new ApiException(HttpStatus.BAD_REQUEST,
                            "You can have at most " + MAX_RULES_PER_PROFILE + " recurring rules");
                }
                // Flushed here so the unique index rejects an identical rule inside this try block
                ruleRepository.saveAndFlush(RecurringRuleEntity.builder()
                        .name(name)
                        .icon(icon)
                        .amount(request.getAmount())
                        .frequency(frequency)
                        .startDate(startDate)
                        .endDate(endDate)
                        .nextRunDate(startDate)
                        .active(true)
                        .category(category)
                        .profile(profile)
                        .build());
            });
        } catch (DataIntegrityViolationException e) {
            throw conflictOf(e);
        }

        // A rule that starts today (or yesterday, see requireStartDate) creates its first transaction at once
        return buildOverview(profile.getId(), catchUp(profile.getId()));
    }

    // Name, icon, amount, category (same type) and end date can change; the schedule cannot
    public RecurringOverviewDto update(Long ruleId, RecurringRuleRequest request) {
        ProfileEntity profile = profileService.getCurrentProfile();

        String name = TransactionValidator.requireName(request.getName());
        TransactionValidator.requirePositiveAmount(request.getAmount());
        String icon = normalizeIcon(request.getIcon());

        try {
            transaction.executeWithoutResult(status -> {
                RecurringRuleEntity rule = lockOwned(ruleId, profile.getId());
                LocalDate endDate = checkEndDate(request.getEndDate(), rule.getStartDate());

                Long newCategoryId = request.getCategoryId();
                if (newCategoryId != null && !newCategoryId.equals(rule.getCategory().getId())) {
                    CategoryEntity category = findOwnedCategory(newCategoryId, profile.getId());
                    if (!category.getType().equalsIgnoreCase(rule.getCategory().getType())) {
                        throw new ApiException(HttpStatus.BAD_REQUEST,
                                "A rule cannot move between income and expense. Delete it and add a new one");
                    }
                    rule.setCategory(category);
                }

                rule.setName(name);
                rule.setIcon(icon);
                rule.setAmount(request.getAmount());
                rule.setEndDate(endDate);
                ruleRepository.saveAndFlush(rule);
            });
        } catch (DataIntegrityViolationException e) {
            throw conflictOf(e);
        }

        return buildOverview(profile.getId(), catchUp(profile.getId()));
    }

    public RecurringOverviewDto pause(Long ruleId) {
        ProfileEntity profile = profileService.getCurrentProfile();

        transaction.executeWithoutResult(status -> {
            RecurringRuleEntity rule = lockOwned(ruleId, profile.getId());
            rule.setActive(false);
            ruleRepository.saveAndFlush(rule);
        });
        return buildOverview(profile.getId(), 0);
    }

    // Occurrences missed while paused are skipped, and an occurrence that already ran never runs again
    public RecurringOverviewDto resume(Long ruleId) {
        ProfileEntity profile = profileService.getCurrentProfile();

        transaction.executeWithoutResult(status -> {
            RecurringRuleEntity rule = lockOwned(ruleId, profile.getId());
            if (rule.isActive()) {
                return;
            }

            LocalDate candidate = RecurrenceSchedule.firstOnOrAfter(
                    rule.getStartDate(), rule.getFrequency(), LocalDate.now());
            LocalDate next = candidate.isAfter(rule.getNextRunDate()) ? candidate : rule.getNextRunDate();

            if (rule.getEndDate() != null && next.isAfter(rule.getEndDate())) {
                throw new ApiException(HttpStatus.CONFLICT,
                        "This rule has already ended. Change its end date to resume it");
            }
            rule.setNextRunDate(next);
            rule.setActive(true);
            ruleRepository.saveAndFlush(rule);
        });

        return buildOverview(profile.getId(), catchUp(profile.getId()));
    }

    // Transactions the rule already created stay; they are normal income/expense rows
    public RecurringOverviewDto delete(Long ruleId) {
        ProfileEntity profile = profileService.getCurrentProfile();

        transaction.executeWithoutResult(status -> {
            ruleRepository.delete(lockOwned(ruleId, profile.getId()));
            ruleRepository.flush();
        });
        return buildOverview(profile.getId(), 0);
    }

    // ---------------------------------------------------------------------------------------------
    // Creating the due transactions
    // ---------------------------------------------------------------------------------------------

    // Processes the due rules of one user; returns how many transactions were created
    public int catchUp(Long profileId) {
        LocalDate today = LocalDate.now();
        int created = 0;
        for (Long ruleId : ruleRepository.findDueIdsByProfile(profileId, today, PageRequest.of(0, MAX_RULES_PER_PROFILE))) {
            created += processSafely(ruleId, today);
        }
        return created;
    }

    // Daily job: processes the due rules of every user
    public int processAllDue() {
        LocalDate today = LocalDate.now();
        int created = 0;
        for (Long ruleId : ruleRepository.findDueIds(today, PageRequest.of(0, SCHEDULED_BATCH_SIZE))) {
            created += processSafely(ruleId, today);
        }
        return created;
    }

    // One broken rule must never stop the others
    private int processSafely(Long ruleId, LocalDate today) {
        try {
            return processRule(ruleId, today);
        } catch (Exception e) {
            log.error("Recurring rule {} could not be processed: {}", ruleId, e.getMessage(), e);
            return 0;
        }
    }

    private int processRule(Long ruleId, LocalDate today) {
        Integer created = transaction.execute(status -> {
            // Locked and re-read: another request may have processed this rule while we were waiting
            RecurringRuleEntity rule = lockById(ruleId);
            if (rule == null || !isDue(rule, rule.getNextRunDate(), today)) {
                return 0;
            }

            CategoryEntity category = rule.getCategory();
            boolean income = "income".equalsIgnoreCase(category.getType());
            if (!income && !"expense".equalsIgnoreCase(category.getType())) {
                log.warn("Recurring rule {} skipped: unknown category type", ruleId);
                return 0;
            }

            int count = 0;
            LocalDate runDate = rule.getNextRunDate();
            while (count < MAX_OCCURRENCES_PER_RUN && isDue(rule, runDate, today)) {
                // The occurrence date is the transaction date, so missed days land in the right month
                if (income) {
                    incomeRepository.save(IncomeEntity.builder()
                            .name(rule.getName())
                            .icon(rule.getIcon())
                            .amount(rule.getAmount())
                            .date(runDate)
                            .category(category)
                            .profile(rule.getProfile())
                            .build());
                } else {
                    expenseRepository.save(ExpenseEntity.builder()
                            .name(rule.getName())
                            .icon(rule.getIcon())
                            .amount(rule.getAmount())
                            .date(runDate)
                            .category(category)
                            .profile(rule.getProfile())
                            .build());
                }
                runDate = RecurrenceSchedule.next(rule.getStartDate(), rule.getFrequency(), runDate);
                count++;
            }

            rule.setNextRunDate(runDate);
            ruleRepository.saveAndFlush(rule);
            return count;
        });
        return created == null ? 0 : created;
    }

    private static boolean isDue(RecurringRuleEntity rule, LocalDate runDate, LocalDate today) {
        return rule.isActive()
                && !runDate.isAfter(today)
                && (rule.getEndDate() == null || !runDate.isAfter(rule.getEndDate()));
    }

    // ---------------------------------------------------------------------------------------------
    // Locking
    // ---------------------------------------------------------------------------------------------

    private RecurringRuleEntity lockById(Long ruleId) {
        return ruleRepository.findById(ruleId).map(this::lock).orElse(null);
    }

    private RecurringRuleEntity lockOwned(Long ruleId, Long profileId) {
        return ruleRepository.findByIdAndProfileId(ruleId, profileId)
                .map(this::lock)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NOT_FOUND_MESSAGE));
    }

    // Takes the row lock and reloads the row. The reload matters: the persistence context of a web request
    // can still hold an older copy, and a parallel run may have moved the next run date meanwhile.
    private RecurringRuleEntity lock(RecurringRuleEntity rule) {
        try {
            entityManager.refresh(rule, LockModeType.PESSIMISTIC_WRITE);
            return rule;
        } catch (EntityNotFoundException e) {
            return null; // deleted in the meantime
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Validation
    // ---------------------------------------------------------------------------------------------

    private CategoryEntity findOwnedCategory(Long categoryId, Long profileId) {
        if (categoryId == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Category is required");
        }
        return categoryRepository.findByIdAndProfileId(categoryId, profileId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Category not found"));
    }

    private static RecurrenceFrequency parseFrequency(String value) {
        if (value == null || value.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Frequency is required");
        }
        try {
            return RecurrenceFrequency.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Frequency must be weekly, monthly or yearly");
        }
    }

    private static LocalDate requireStartDate(LocalDate startDate) {
        if (startDate == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Start date is required");
        }
        LocalDate today = LocalDate.now();
        // One day of tolerance covers timezone differences, like TransactionValidator.rejectFutureDate
        if (startDate.isBefore(today.minusDays(1))) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Start date cannot be in the past. Add earlier transactions manually");
        }
        if (startDate.isAfter(today.plusYears(MAX_YEARS_AHEAD))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Start date is too far in the future");
        }
        return startDate;
    }

    private static LocalDate checkEndDate(LocalDate endDate, LocalDate startDate) {
        if (endDate == null) {
            return null;
        }
        if (endDate.isBefore(startDate)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "End date cannot be before the start date");
        }
        if (endDate.isAfter(LocalDate.now().plusYears(MAX_YEARS_AHEAD))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "End date is too far in the future");
        }
        return endDate;
    }

    // Blank becomes null; the column holds 255 characters
    private static String normalizeIcon(String icon) {
        if (icon == null || icon.isBlank()) {
            return null;
        }
        String trimmed = icon.trim();
        if (trimmed.length() > MAX_ICON_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Icon is invalid");
        }
        return trimmed;
    }

    private static ApiException conflictOf(DataIntegrityViolationException e) {
        String cause = e.getMostSpecificCause().getMessage();
        if (cause != null && cause.contains("uk_recurring_identical")) {
            return new ApiException(HttpStatus.CONFLICT, DUPLICATE_MESSAGE);
        }
        // For example the category was deleted between the check and the insert
        return new ApiException(HttpStatus.CONFLICT,
                "The rule could not be saved because your data just changed. Please reload and try again");
    }

    // ---------------------------------------------------------------------------------------------
    // Mapping
    // ---------------------------------------------------------------------------------------------

    private RecurringOverviewDto buildOverview(Long profileId, int created) {
        List<RecurringRuleDto> rules = ruleRepository.findByProfileId(profileId).stream()
                .map(RecurringRuleService::toDto)
                .sorted(DISPLAY_ORDER)
                .toList();

        return RecurringOverviewDto.builder().rules(rules).created(created).build();
    }

    private static RecurringRuleDto toDto(RecurringRuleEntity rule) {
        CategoryEntity category = rule.getCategory();
        String status = statusOf(rule);

        return RecurringRuleDto.builder()
                .id(rule.getId())
                .name(rule.getName())
                .icon(rule.getIcon())
                .categoryId(category.getId())
                .categoryName(category.getName())
                .type(category.getType().toLowerCase(Locale.ROOT))
                .amount(rule.getAmount())
                .frequency(rule.getFrequency().name())
                .startDate(rule.getStartDate())
                .endDate(rule.getEndDate())
                .nextRunDate(ACTIVE.equals(status) ? rule.getNextRunDate() : null)
                .status(status)
                .build();
    }

    // The next run date is always moved past the last occurrence, so "ended" is simply "next is after the end"
    private static String statusOf(RecurringRuleEntity rule) {
        if (rule.getEndDate() != null && rule.getNextRunDate().isAfter(rule.getEndDate())) {
            return ENDED;
        }
        return rule.isActive() ? ACTIVE : PAUSED;
    }

    private static int statusRank(String status) {
        return switch (status) {
            case ACTIVE -> 0;
            case PAUSED -> 1;
            default -> 2;
        };
    }
}