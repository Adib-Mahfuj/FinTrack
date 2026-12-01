package com.adib.fintrack.controller;

import com.adib.fintrack.dto.ExpenseDto;
import com.adib.fintrack.dto.FilterDto;
import com.adib.fintrack.dto.IncomeDto;
import com.adib.fintrack.dto.PageResponse;
import com.adib.fintrack.exception.ApiException;
import com.adib.fintrack.service.ExpenseService;
import com.adib.fintrack.service.IncomeService;
import com.adib.fintrack.util.PageParams;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

@RestController
@RequiredArgsConstructor
@RequestMapping("/filter")
public class FilterController {

    private static final List<String> ALLOWED_SORT_FIELDS = List.of("date", "amount", "name");

    // Longest range the unpaged endpoint serves; it exists for monthly charts and summaries
    private static final long MAX_RANGE_DAYS = 62;

    private final ExpenseService expenseService;
    private final IncomeService incomeService;

    // Paged search for the Filter page
    @PostMapping
    public ResponseEntity<PageResponse<?>> filterTransactions(@RequestBody FilterDto filter) {
        String type = requireType(filter);

        // No end date means "everything so far"; one day of tolerance matches the date validator
        LocalDate startDate = filter.getStartDate() != null ? filter.getStartDate() : LocalDate.of(1970, 1, 1);
        LocalDate endDate = filter.getEndDate() != null ? filter.getEndDate() : LocalDate.now().plusDays(1);
        requireOrderedRange(startDate, endDate);

        String keyword = filter.getKeyword() != null ? filter.getKeyword() : "";
        Pageable pageable = PageParams.of(filter.getPage(), filter.getSize(), buildSort(filter));

        PageResponse<?> result = "income".equals(type)
                ? incomeService.searchIncomes(startDate, endDate, keyword, pageable)
                : expenseService.searchExpenses(startDate, endDate, keyword, pageable);
        return ResponseEntity.ok(result);
    }

    // Unpaged list for one bounded range (monthly charts, category activity, previous-month summary)
    @PostMapping("/range")
    public ResponseEntity<List<?>> filterRange(@RequestBody FilterDto filter) {
        String type = requireType(filter);

        if (filter.getStartDate() == null || filter.getEndDate() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Start date and end date are required");
        }
        LocalDate startDate = filter.getStartDate();
        LocalDate endDate = filter.getEndDate();
        requireOrderedRange(startDate, endDate);

        if (ChronoUnit.DAYS.between(startDate, endDate) > MAX_RANGE_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Date range cannot be longer than " + MAX_RANGE_DAYS + " days");
        }

        String keyword = filter.getKeyword() != null ? filter.getKeyword() : "";
        Sort sort = buildSort(filter);

        if ("income".equals(type)) {
            List<IncomeDto> incomes = incomeService.filterIncomes(startDate, endDate, keyword, sort);
            return ResponseEntity.ok(incomes);
        }
        List<ExpenseDto> expenses = expenseService.filterExpenses(startDate, endDate, keyword, sort);
        return ResponseEntity.ok(expenses);
    }

    // Returns "income" or "expense" in lower case, or rejects the request
    private String requireType(FilterDto filter) {
        String type = filter.getType() == null ? "" : filter.getType().toLowerCase(Locale.ROOT);
        if (!"income".equals(type) && !"expense".equals(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid type. Must be 'income' or 'expense'");
        }
        return type;
    }

    private void requireOrderedRange(LocalDate startDate, LocalDate endDate) {
        if (startDate.isAfter(endDate)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Start date cannot be after end date");
        }
    }

    // Whitelisted field first, then the id: rows that tie on the field keep one fixed order
    private Sort buildSort(FilterDto filter) {
        String sortField = ALLOWED_SORT_FIELDS.contains(filter.getSortField()) ? filter.getSortField() : "date";
        Sort.Direction direction = "desc".equalsIgnoreCase(filter.getSortOrder()) ? Sort.Direction.DESC : Sort.Direction.ASC;

        Sort.Order primary = new Sort.Order(direction, sortField);
        if ("name".equals(sortField)) {
            primary = primary.ignoreCase();
        }
        return Sort.by(primary, new Sort.Order(direction, "id"));
    }
}