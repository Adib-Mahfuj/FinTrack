package com.adib.fintrack.service;

import com.adib.fintrack.dto.OnboardingDto;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.repository.OnboardingStatusRepository;
import com.adib.fintrack.repository.OnboardingStatusRepository.Progress;
import com.adib.fintrack.repository.ProfileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

// Getting-started checklist of the current user. Every query is scoped to the profile of the token.
@Service
@RequiredArgsConstructor
public class OnboardingService {

    private final ProfileService profileService;
    private final ProfileRepository profileRepository;
    private final OnboardingStatusRepository statusRepository;

    public OnboardingDto getStatus() {
        ProfileEntity profile = profileService.getCurrentProfile();
        return toDto(
                profile.getWelcomeCompletedAt() != null,
                profile.getOnboardingDismissedAt() != null,
                statusRepository.findProgress(profile.getId()));
    }

    // Idempotent: finishing (or skipping) the welcome setup twice changes nothing and still answers 200
    public OnboardingDto completeWelcome() {
        ProfileEntity profile = profileService.getCurrentProfile();
        profileRepository.markWelcomeCompleted(profile.getId(), LocalDateTime.now());
        return toDto(
                true,
                profile.getOnboardingDismissedAt() != null,
                statusRepository.findProgress(profile.getId()));
    }

    // Idempotent: hiding an already hidden checklist changes nothing and still answers 200
    public OnboardingDto dismiss() {
        ProfileEntity profile = profileService.getCurrentProfile();
        profileRepository.markOnboardingDismissed(profile.getId(), LocalDateTime.now());
        return toDto(
                profile.getWelcomeCompletedAt() != null,
                true,
                statusRepository.findProgress(profile.getId()));
    }

    private static OnboardingDto toDto(boolean welcomeCompleted, boolean dismissed, Progress progress) {
        return new OnboardingDto(
                welcomeCompleted,
                dismissed,
                progress.hasTransaction(),
                progress.hasBudget(),
                progress.hasRecurring(),
                progress.currencyChosen());
    }
}