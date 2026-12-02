package com.adib.fintrack.service;

import com.adib.fintrack.repository.ProfileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * Deletes accounts whose email was never confirmed. The age counts from the last time the account was touched
 * (a repeated sign-up refreshes it), so someone who signs up again is not cleaned up on the old date.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UnactivatedAccountCleanupService {

    private final ProfileRepository profileRepository;

    @Value("${app.cleanup.unactivated-days:30}")
    private int retentionDays;

    @Scheduled(cron = "0 30 3 * * *", zone = "Asia/Dhaka")
    public void scheduledCleanup() {
        try {
            int deleted = deleteExpired();
            log.info("Unactivated account cleanup finished, {} account(s) deleted", deleted);
        } catch (Exception e) {
            log.error("Unactivated account cleanup failed", e);
        }
    }

    // Returns how many accounts were deleted
    public int deleteExpired() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        return profileRepository.deleteUnactivatedUpdatedBefore(cutoff);
    }
}