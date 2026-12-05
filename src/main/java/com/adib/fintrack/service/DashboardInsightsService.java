package com.adib.fintrack.service;

import com.adib.fintrack.dto.BudgetItemDto;
import com.adib.fintrack.dto.BudgetOverviewDto;
import com.adib.fintrack.dto.CategorySpendRow;
import com.adib.fintrack.dto.DashboardInsightsDto;
import com.adib.fintrack.dto.DashboardInsightsDto.BudgetAlert;
import com.adib.fintrack.dto.DashboardInsightsDto.Comparison;
import com.adib.fintrack.dto.DashboardInsightsDto.MonthPoint;
import com.adib.fintrack.dto.DashboardInsightsDto.TopCategory;
import com.adib.fintrack.dto.DashboardInsightsDto.Upcoming;
import com.adib.fintrack.dto.MonthTotalRow;
import com.adib.fintrack.entity.CategoryEntity;
import com.adib.fintrack.entity.RecurringRuleEntity;
import com.adib.fintrack.repository.BudgetRepository;
import com.adib.fintrack.repository.CategoryRepository;
import com.adib.fintrack.repository.RecurringRuleRepository;
import com.adib.fintrack.repository.TransactionStatsRepository;
import com.adib.fintrack.repository.TransactionStatsRepository.Kind;
import com.adib.fintrack.util.RecurrenceSchedule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * Read-only insights for the dashboard: this month against the same days of last month, savings rate,
 * top spending category, a six-month trend, the recurring items still to come and the budgets at risk.
 * Everything is summed in SQL (never by loading rows), and every query is filtered by the profile id.
 */
@Service
@RequiredArgsConstructor
public class DashboardInsightsService {

    private static final int TREND_MONTHS = 6;
    private static final int AVERAGE_MONTHS = 3;
    private static final int MAX_BUDGET_ALERTS = 3;
    // Same cap as one recurring run; a weekly rule has at most 5 dates left in a month
    private static final int MAX_OCCURRENCES = 31;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final TransactionStatsRepository statsRepository;
    private final BudgetRepository budgetRepository;
    private final CategoryRepository categoryRepository;
    private final RecurringRuleRepository ruleRepository;
    private final BudgetService budgetService;
    private final ProfileService profileService;

    // One transaction, so all the reads below use a single connection
    @Transactional(readOnly = true)
    public DashboardInsightsDto getInsights() {
        Long profileId = profileService.getCurrentProfile().getId();

        LocalDate today = LocalDate.now();
        YearMonth month = YearMonth.from(today);
        YearMonth previousMonth = month.minusMonths(1);
        LocalDate monthStart = month.atDay(1);
        LocalDate monthEnd = month.atEndOfMonth();
        LocalDate previousStart = previousMonth.atDay(1);
        // Same number of days as have passed this month, but never past the end of the previous month
        LocalDate previousSameDay = previousMonth.atDay(
                Math.min(today.getDayOfMonth(), previousMonth.lengthOfMonth()));
        YearMonth trendStart = month.minusMonths(TREND_MONTHS - 1L);

        // One grouped query per type covers the current month, the previous month and the whole trend
        Map<YearMonth, BigDecimal> incomeByMonth =
                totalsByMonth(Kind.INCOME, profileId, trendStart.atDay(1), monthEnd);
        Map<YearMonth, BigDecimal> expenseByMonth =
                totalsByMonth(Kind.EXPENSE, profileId, trendStart.atDay(1), monthEnd);

        Comparison income = compare(
                incomeByMonth.getOrDefault(month, BigDecimal.ZERO),
                statsRepository.sumBetween(Kind.INCOME, profileId, previousStart, previousSameDay),
                incomeByMonth.getOrDefault(previousMonth, BigDecimal.ZERO));
        Comparison expense = compare(
                expenseByMonth.getOrDefault(month, BigDecimal.ZERO),
                statsRepository.sumBetween(Kind.EXPENSE, profileId, previousStart, previousSameDay),
                expenseByMonth.getOrDefault(previousMonth, BigDecimal.ZERO));
        Comparison net = compare(
                income.current().subtract(expense.current()),
                income.previousSamePeriod().subtract(expense.previousSamePeriod()),
                income.previousFullMonth().subtract(expense.previousFullMonth()));

        List<MonthPoint> trend = buildTrend(trendStart, incomeByMonth, expenseByMonth);
        List<MonthPoint> fullMonths = trend.isEmpty() ? List.of() : trend.subList(0, trend.size() - 1);
        List<MonthPoint> averaged = fullMonths.subList(Math.max(0, fullMonths.size() - AVERAGE_MONTHS), fullMonths.size());

        UpcomingResult upcoming = upcoming(profileId, today, monthEnd, net.current());
        BudgetOverviewDto budgets = budgetService.getOverview();

        return new DashboardInsightsDto(
                month.toString(),
                today.getDayOfMonth(),
                month.lengthOfMonth(),
                income,
                expense,
                net,
                percentOf(net.current(), income.current()),
                percentOf(net.previousFullMonth(), income.previousFullMonth()),
                topCategory(profileId, monthStart, monthEnd, previousStart, previousSameDay, expense.current()),
                trend,
                average(averaged),
                averaged.size(),
                upcoming.summary(),
                budgets.getBudgets().size(),
                budgetAlerts(budgets.getBudgets(), upcoming.expenseByCategory()));
    }

    // ---------------------------------------------------------------------------------------------
    // Pieces
    // ---------------------------------------------------------------------------------------------

    private Map<YearMonth, BigDecimal> totalsByMonth(Kind kind, Long profileId, LocalDate start, LocalDate end) {
        Map<YearMonth, BigDecimal> totals = new HashMap<>();
        for (MonthTotalRow row : statsRepository.monthlyTotals(kind, profileId, start, end)) {
            totals.put(YearMonth.of(row.year(), row.month()), row.total());
        }
        return totals;
    }

    private static Comparison compare(BigDecimal current, BigDecimal previousSamePeriod, BigDecimal previousFullMonth) {
        return new Comparison(current, previousSamePeriod, previousFullMonth,
                changePercent(current, previousSamePeriod));
    }

    // Null when there is nothing to compare with (no division by zero)
    private static BigDecimal changePercent(BigDecimal current, BigDecimal previous) {
        if (previous.signum() == 0) {
            return null;
        }
        return current.subtract(previous).multiply(HUNDRED).divide(previous.abs(), 1, RoundingMode.HALF_UP);
    }

    // part / whole as a percent; null when the whole is zero
    private static BigDecimal percentOf(BigDecimal part, BigDecimal whole) {
        if (whole.signum() <= 0) {
            return null;
        }
        return part.multiply(HUNDRED).divide(whole, 1, RoundingMode.HALF_UP);
    }

    // The category with the highest spending this month, compared with the same days of the previous month
    private TopCategory topCategory(Long profileId, LocalDate monthStart, LocalDate monthEnd,
                                    LocalDate previousStart, LocalDate previousSameDay, BigDecimal totalExpense) {
        // Reuses the grouped query behind the budgets
        Optional<CategorySpendRow> top = budgetRepository.sumExpensesByCategory(profileId, monthStart, monthEnd)
                .stream()
                .max(Comparator.comparing(CategorySpendRow::total).thenComparing(CategorySpendRow::categoryId));
        if (top.isEmpty() || top.get().total().signum() <= 0) {
            return null;
        }

        Long categoryId = top.get().categoryId();
        CategoryEntity category = categoryRepository.findByIdAndProfileId(categoryId, profileId).orElse(null);
        if (category == null) {
            return null;
        }

        BigDecimal previousAmount = budgetRepository.sumExpensesByCategory(profileId, previousStart, previousSameDay)
                .stream()
                .filter(row -> row.categoryId().equals(categoryId))
                .map(CategorySpendRow::total)
                .findFirst()
                .orElse(BigDecimal.ZERO);

        BigDecimal share = percentOf(top.get().total(), totalExpense);
        return new TopCategory(categoryId, category.getName(), category.getIcon(), top.get().total(),
                share == null ? BigDecimal.ZERO : share, previousAmount,
                changePercent(top.get().total(), previousAmount));
    }

    // Oldest first, without the empty months before the user's first transaction
    private static List<MonthPoint> buildTrend(YearMonth start, Map<YearMonth, BigDecimal> incomeByMonth,
                                               Map<YearMonth, BigDecimal> expenseByMonth) {
        List<MonthPoint> points = IntStream.range(0, TREND_MONTHS).mapToObj(index -> {
            YearMonth month = start.plusMonths(index);
            BigDecimal income = incomeByMonth.getOrDefault(month, BigDecimal.ZERO);
            BigDecimal expense = expenseByMonth.getOrDefault(month, BigDecimal.ZERO);
            return new MonthPoint(month.toString(), income, expense, income.subtract(expense));
        }).toList();

        for (int index = 0; index < points.size(); index++) {
            MonthPoint point = points.get(index);
            if (point.income().signum() > 0 || point.expense().signum() > 0) {
                return new ArrayList<>(points.subList(index, points.size()));
            }
        }
        return List.of();
    }

    private static BigDecimal average(List<MonthPoint> months) {
        if (months.isEmpty()) {
            return null;
        }
        BigDecimal sum = months.stream().map(MonthPoint::net).reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(months.size()), 2, RoundingMode.HALF_UP);
    }

    // The summary plus the upcoming expense per category (used to see which budgets would be pushed over)
    private record UpcomingResult(Upcoming summary, Map<Long, BigDecimal> expenseByCategory) {
    }

    /**
     * Occurrences of the active rules after today until the end of the month. Occurrences that are due today or
     * earlier are not counted: the catch-up turns them into real transactions, which the totals already contain.
     * At most 50 rules per profile exist, so reading them all is cheap.
     */
    private UpcomingResult upcoming(Long profileId, LocalDate today, LocalDate monthEnd, BigDecimal netSoFar) {
        BigDecimal incomeAmount = BigDecimal.ZERO;
        BigDecimal expenseAmount = BigDecimal.ZERO;
        int incomeCount = 0;
        int expenseCount = 0;
        Map<Long, BigDecimal> expenseByCategory = new HashMap<>();
        LocalDate tomorrow = today.plusDays(1);

        for (RecurringRuleEntity rule : ruleRepository.findByProfileId(profileId)) {
            if (!rule.isActive()) {
                continue;
            }

            LocalDate firstAfterToday = RecurrenceSchedule.firstOnOrAfter(rule.getStartDate(), rule.getFrequency(), tomorrow);
            // The next run date is never earlier than what the schedule says, but may be later (after a resume)
            LocalDate date = firstAfterToday.isBefore(rule.getNextRunDate()) ? rule.getNextRunDate() : firstAfterToday;
            boolean isIncome = "income".equalsIgnoreCase(rule.getCategory().getType());

            int guard = 0;
            while (!date.isAfter(monthEnd)
                    && (rule.getEndDate() == null || !date.isAfter(rule.getEndDate()))
                    && guard++ < MAX_OCCURRENCES) {
                if (isIncome) {
                    incomeAmount = incomeAmount.add(rule.getAmount());
                    incomeCount++;
                } else {
                    expenseAmount = expenseAmount.add(rule.getAmount());
                    expenseCount++;
                    expenseByCategory.merge(rule.getCategory().getId(), rule.getAmount(), BigDecimal::add);
                }
                date = RecurrenceSchedule.next(rule.getStartDate(), rule.getFrequency(), date);
            }
        }

        Upcoming summary = new Upcoming(incomeAmount, expenseAmount, incomeCount, expenseCount,
                netSoFar.add(incomeAmount).subtract(expenseAmount));
        return new UpcomingResult(summary, expenseByCategory);
    }

    // Budgets that are near or over the limit, or that the upcoming recurring expenses would push over it
    private static List<BudgetAlert> budgetAlerts(List<BudgetItemDto> budgets, Map<Long, BigDecimal> upcomingByCategory) {
        return budgets.stream()
                .map(item -> {
                    BigDecimal upcoming = upcomingByCategory.getOrDefault(item.getCategoryId(), BigDecimal.ZERO);
                    boolean exceeded = "EXCEEDED".equals(item.getLevel());
                    boolean willExceed = !exceeded && upcoming.signum() > 0
                            && item.getSpent().add(upcoming).compareTo(item.getAmountLimit()) >= 0;

                    return new BudgetAlert(item.getCategoryId(), item.getCategoryName(), item.getCategoryIcon(),
                            item.getAmountLimit(), item.getSpent(), item.getPercentUsed(), item.getLevel(),
                            upcoming, willExceed);
                })
                .filter(alert -> !"OK".equals(alert.level()) || alert.willExceed())
                .sorted(Comparator.comparingInt(DashboardInsightsService::severity)
                        .thenComparing(BudgetAlert::percentUsed, Comparator.reverseOrder()))
                .limit(MAX_BUDGET_ALERTS)
                .toList();
    }

    private static int severity(BudgetAlert alert) {
        return switch (alert.level()) {
            case "EXCEEDED" -> 0;
            case "WARNING" -> 1;
            default -> 2;
        };
    }
}