package com.adib.fintrack.controller;

import com.adib.fintrack.dto.RecurringOverviewDto;
import com.adib.fintrack.dto.RecurringRuleRequest;
import com.adib.fintrack.service.RecurringRuleService;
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
// Pause and resume are POST because the CORS configuration does not allow PATCH.
@RestController
@RequiredArgsConstructor
@RequestMapping("/recurring-rules")
public class RecurringRuleController {

    private final RecurringRuleService recurringRuleService;

    @GetMapping
    public ResponseEntity<RecurringOverviewDto> getOverview() {
        return ResponseEntity.ok(recurringRuleService.getOverview());
    }

    // Creates the transactions that are due; the app calls it once a day when it opens
    @PostMapping("/catch-up")
    public ResponseEntity<RecurringOverviewDto> catchUp() {
        return ResponseEntity.ok(recurringRuleService.catchUpCurrentUser());
    }

    @PostMapping
    public ResponseEntity<RecurringOverviewDto> create(@RequestBody RecurringRuleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(recurringRuleService.create(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<RecurringOverviewDto> update(@PathVariable Long id, @RequestBody RecurringRuleRequest request) {
        return ResponseEntity.ok(recurringRuleService.update(id, request));
    }

    @PostMapping("/{id}/pause")
    public ResponseEntity<RecurringOverviewDto> pause(@PathVariable Long id) {
        return ResponseEntity.ok(recurringRuleService.pause(id));
    }

    @PostMapping("/{id}/resume")
    public ResponseEntity<RecurringOverviewDto> resume(@PathVariable Long id) {
        return ResponseEntity.ok(recurringRuleService.resume(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<RecurringOverviewDto> delete(@PathVariable Long id) {
        return ResponseEntity.ok(recurringRuleService.delete(id));
    }
}