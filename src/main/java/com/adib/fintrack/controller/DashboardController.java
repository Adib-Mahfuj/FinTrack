package com.adib.fintrack.controller;

import com.adib.fintrack.dto.DashboardInsightsDto;
import com.adib.fintrack.service.DashboardInsightsService;
import com.adib.fintrack.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;
    private final DashboardInsightsService dashboardInsightsService;

    @GetMapping
    public ResponseEntity<Map<String, Object>> getDashboardData() {
        Map<String, Object> dashboardData = dashboardService.getDashboardData();
        return ResponseEntity.ok(dashboardData);
    }

    // Month comparison, savings rate, top category, trend, upcoming recurring items and budgets at risk
    @GetMapping("/insights")
    public ResponseEntity<DashboardInsightsDto> getInsights() {
        return ResponseEntity.ok(dashboardInsightsService.getInsights());
    }
}