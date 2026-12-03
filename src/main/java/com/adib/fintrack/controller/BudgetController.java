package com.adib.fintrack.controller;

import com.adib.fintrack.dto.BudgetOverviewDto;
import com.adib.fintrack.dto.BudgetRequest;
import com.adib.fintrack.service.BudgetService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Needs a valid token (SecurityConfig protects everything that is not listed as public).
// Every endpoint answers with the refreshed overview of the current month.
@RestController
@RequiredArgsConstructor
@RequestMapping("/budgets")
public class BudgetController {

    private final BudgetService budgetService;

    @GetMapping
    public ResponseEntity<BudgetOverviewDto> getOverview() {
        return ResponseEntity.ok(budgetService.getOverview());
    }

    @PostMapping
    public ResponseEntity<BudgetOverviewDto> create(@RequestBody BudgetRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(budgetService.create(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<BudgetOverviewDto> update(@PathVariable Long id, @RequestBody BudgetRequest request) {
        return ResponseEntity.ok(budgetService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<BudgetOverviewDto> delete(@PathVariable Long id) {
        return ResponseEntity.ok(budgetService.delete(id));
    }
}