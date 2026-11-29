package com.adib.fintrack.util;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory cooldown per key, used to stop repeated email sending (activation mails, report mails).
 * State is lost on restart and is not shared between instances; real rate limiting comes later.
 */
@Component
public class CooldownGuard {

    private static final int CLEANUP_THRESHOLD = 5_000;

    // key -> moment the cooldown ends
    private final ConcurrentHashMap<String, Instant> blockedUntil = new ConcurrentHashMap<>();

    // Returns true and starts the cooldown if the key is free; false while it is still cooling down
    public boolean tryAcquire(String key, Duration cooldown) {
        Instant now = Instant.now();
        if (blockedUntil.size() > CLEANUP_THRESHOLD) {
            blockedUntil.values().removeIf(end -> end.isBefore(now));
        }

        boolean[] acquired = {false};
        blockedUntil.compute(key, (k, end) -> {
            if (end == null || end.isBefore(now)) {
                acquired[0] = true;
                return now.plus(cooldown);
            }
            return end;
        });
        return acquired[0];
    }

    // Frees the key again, e.g. when the guarded action failed and the user should be able to retry
    public void release(String key) {
        blockedUntil.remove(key);
    }
}