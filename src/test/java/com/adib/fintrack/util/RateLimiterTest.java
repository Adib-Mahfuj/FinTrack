
package com.adib.fintrack.util;

import com.adib.fintrack.util.RateLimiter.Rule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimiterTest {

    private static final Rule THREE_PER_MINUTE =
            new Rule(3, Duration.ofMinutes(1));

    private final AtomicLong nanos = new AtomicLong();
    private RateLimiter limiter;

    @BeforeEach
    void setUp() {
        limiter = new RateLimiter(nanos::get);
    }

    private void advanceSeconds(long seconds) {
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(seconds));
    }

    @Test
    void tryAcquireAllowsUpToMaxThenReportsWait() {
        for (int i = 0; i < 3; i++) {
            assertEquals(0, limiter.tryAcquire("k", THREE_PER_MINUTE));
        }

        assertEquals(60, limiter.tryAcquire("k", THREE_PER_MINUTE));

        advanceSeconds(20);
        assertEquals(40, limiter.tryAcquire("k", THREE_PER_MINUTE));
    }

    @Test
    void windowSlidesSoOldHitsExpire() {
        limiter.tryAcquire("k", THREE_PER_MINUTE);

        advanceSeconds(30);

        limiter.tryAcquire("k", THREE_PER_MINUTE);
        limiter.tryAcquire("k", THREE_PER_MINUTE);

        // Blocked until the first hit leaves the window
        assertEquals(30, limiter.tryAcquire("k", THREE_PER_MINUTE));

        advanceSeconds(30);

        assertEquals(0, limiter.tryAcquire("k", THREE_PER_MINUTE));
    }

    @Test
    void failuresBlockOnlyAfterMaxAndCheckRecordsNothing() {
        for (int i = 0; i < 3; i++) {
            assertEquals(0, limiter.secondsUntilAllowed("k", THREE_PER_MINUTE));
            limiter.record("k", THREE_PER_MINUTE);
        }

        assertEquals(60, limiter.secondsUntilAllowed("k", THREE_PER_MINUTE));

        // Checking again does not add hits, so the wait only shrinks with time
        advanceSeconds(10);

        assertEquals(50, limiter.secondsUntilAllowed("k", THREE_PER_MINUTE));
    }

    @Test
    void clearResetsTheKey() {
        for (int i = 0; i < 3; i++) {
            limiter.record("k", THREE_PER_MINUTE);
        }

        limiter.clear("k");

        assertEquals(0, limiter.secondsUntilAllowed("k", THREE_PER_MINUTE));
    }

    @Test
    void keysAreIndependent() {
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire("a", THREE_PER_MINUTE);
        }

        assertEquals(0, limiter.tryAcquire("b", THREE_PER_MINUTE));
    }
}
