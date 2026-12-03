package com.adib.fintrack.service;

import com.adib.fintrack.dto.BudgetItemDto;
import com.adib.fintrack.dto.BudgetOverviewDto;
import com.adib.fintrack.dto.BudgetRequest;
import com.adib.fintrack.dto.CategorySpendRow;
import com.adib.fintrack.entity.BudgetEntity;
import com.adib.fintrack.entity.CategoryEntity;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.exception.ApiException;
import com.adib.fintrack.repository.BudgetRepository;
import com.adib.fintrack.repository.CategoryRepository;
import com.adib.fintrack.util.TransactionValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Monthly budgets per expense category. Spending is not stored: it is summed from the expenses of the current
 * calendar month on every request, so it can never drift from the real transactions.
 * Every write returns the refreshed overview, so the client needs no second request.
 */
@Service
@RequiredArgsConstructor
public class BudgetService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    // Keep in sync with WARNING_RATIO in the frontend (src/util/budget.js)
    private static final BigDecimal WARNING_PERCENT = BigDecimal.valueOf(80);
    private static final String DUPLICATE_MESSAGE = "This category already has a budget";

    private final BudgetRepository budgetRepository;
    private final CategoryRepository categoryRepository;
    private final ProfileService profileService;

    @Transactional(readOnly = true)
    public BudgetOverviewDto getOverview() {
        return buildOverview(profileService.getCurrentProfile());
    }

    @Transactional
    public BudgetOverviewDto create(BudgetRequest request) {
        ProfileEntity profile = profileService.getCurrentProfile();
        TransactionValidator.requirePositiveAmount(request.getAmountLimit());

        if (request.getCategoryId() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Category is required");
        }
        CategoryEntity category = categoryRepository.findByIdAndProfileId(request.getCategoryId(), profile.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Category not found"));

        if (!"expense".equalsIgnoreCase(category.getType())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Budgets can only be set for expense categories");
        }
        if (budgetRepository.existsByProfileIdAndCategoryId(profile.getId(), category.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_MESSAGE);
        }

        try {
            budgetRepository.saveAndFlush(BudgetEntity.builder()
                    .amountLimit(request.getAmountLimit())
                    .category(category)
                    .profile(profile)
                    .build());
        } catch (DataIntegrityViolationException e) {
            // Two concurrent requests can both pass the check; the unique constraint catches the second
            throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_MESSAGE);
        }
        return buildOverview(profile);
    }

    // Only the limit can change; to move a budget to another category, delete it and add a new one
    @Transactional
    public BudgetOverviewDto update(Long budgetId, BudgetRequest request) {
        ProfileEntity profile = profileService.getCurrentProfile();
        TransactionValidator.requirePositiveAmount(request.getAmountLimit());

        BudgetEntity budget = findOwned(budgetId, profile);
        budget.setAmountLimit(request.getAmountLimit());
        budgetRepository.saveAndFlush(budget);
        return buildOverview(profile);
    }

    @Transactional
    public BudgetOverviewDto delete(Long budgetId) {
        ProfileEntity profile = profileService.getCurrentProfile();

        budgetRepository.delete(findOwned(budgetId, profile));
        budgetRepository.flush();
        return buildOverview(profile);
    }

    private BudgetEntity findOwned(Long budgetId, ProfileEntity profile) {
        return budgetRepository.findByIdAndProfileId(budgetId, profile.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Budget not found"));
    }

    private BudgetOverviewDto buildOverview(ProfileEntity profile) {
        LocalDate today = LocalDate.now();
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate monthEnd = today.withDayOfMonth(today.lengthOfMonth());

        Map<Long, BigDecimal> spentByCategory = budgetRepository
                .sumExpensesByCategory(profile.getId(), monthStart, monthEnd).stream()
                .collect(Collectors.toMap(CategorySpendRow::categoryId, CategorySpendRow::total));

        // The riskiest budgets come first, ties are sorted by name
        List<BudgetItemDto> items = budgetRepository.findActiveByProfileId(profile.getId()).stream()
                .map(budget -> toItem(budget,
                        spentByCategory.getOrDefault(budget.getCategory().getId(), BigDecimal.ZERO)))
                .sorted(Comparator.<BudgetItemDto, BigDecimal>comparing(
                                BudgetItemDto::getPercentUsed, Comparator.reverseOrder())
                        .thenComparing(BudgetItemDto::getCategoryName, String.CASE_INSENSITIVE_ORDER))
                .toList();

        BigDecimal totalBudget = items.stream().map(BudgetItemDto::getAmountLimit)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalSpent = items.stream().map(BudgetItemDto::getSpent)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Set<Long> budgetedCategoryIds = items.stream().map(BudgetItemDto::getCategoryId).collect(Collectors.toSet());
        BigDecimal unbudgetedSpent = spentByCategory.entrySet().stream()
                .filter(entry -> !budgetedCategoryIds.contains(entry.getKey()))
                .map(Map.Entry::getValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return BudgetOverviewDto.builder()
                .month(YearMonth.from(today).toString())
                .daysLeft(monthEnd.getDayOfMonth() - today.getDayOfMonth() + 1)
                .totalBudget(totalBudget)
                .totalSpent(totalSpent)
                .totalPercentUsed(percentUsed(totalSpent, totalBudget))
                .totalLevel(levelOf(totalSpent, totalBudget))
                .unbudgetedSpent(unbudgetedSpent)
                .budgets(items)
                .build();
    }

    private BudgetItemDto toItem(BudgetEntity budget, BigDecimal spent) {
        BigDecimal limit = budget.getAmountLimit();
        CategoryEntity category = budget.getCategory();

        return BudgetItemDto.builder()
                .id(budget.getId())
                .categoryId(category.getId())
                .categoryName(category.getName())
                .categoryIcon(category.getIcon())
                .amountLimit(limit)
                .spent(spent)
                .remaining(limit.subtract(spent))
                .percentUsed(percentUsed(spent, limit))
                .level(levelOf(spent, limit))
                .build();
    }

    // Rounded down, so "100%" is never shown before the limit is really reached
    private static BigDecimal percentUsed(BigDecimal spent, BigDecimal limit) {
        if (limit.signum() <= 0) return BigDecimal.ZERO;
        return spent.multiply(HUNDRED).divide(limit, 1, RoundingMode.DOWN);
    }

    // Compared on the exact amounts, not on the rounded percentage
    private static String levelOf(BigDecimal spent, BigDecimal limit) {
        if (limit.signum() <= 0) return "OK";
        if (spent.compareTo(limit) >= 0) return "EXCEEDED";
        if (spent.multiply(HUNDRED).compareTo(limit.multiply(WARNING_PERCENT)) >= 0) return "WARNING";
        return "OK";
    }
}