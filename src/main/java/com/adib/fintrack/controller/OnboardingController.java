package com.adib.fintrack.controller;

import com.adib.fintrack.dto.OnboardingDto;
import com.adib.fintrack.service.OnboardingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Needs a valid token (SecurityConfig protects everything that is not listed as public)
@RestController
@RequiredArgsConstructor
@RequestMapping("/onboarding")
public class OnboardingController {

    private final OnboardingService onboardingService;

    @GetMapping
    public ResponseEntity<OnboardingDto> getStatus() {
        return ResponseEntity.ok(onboardingService.getStatus());
    }

    // Called when the user finishes or skips the welcome setup
    @PostMapping("/welcome-complete")
    public ResponseEntity<OnboardingDto> completeWelcome() {
        return ResponseEntity.ok(onboardingService.completeWelcome());
    }

    // Hides the checklist for good
    @PostMapping("/dismiss")
    public ResponseEntity<OnboardingDto> dismiss() {
        return ResponseEntity.ok(onboardingService.dismiss());
    }
}