
package com.adib.fintrack.util;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * In-memory sliding-window limiter. Every key remembers its recent hits and is blocked
 * while it holds {@code max} hits inside the window.
 * State is lost on restart and is not shared between instances, which is fine for a single instance.
 */
@Component
public class RateLimiter {

    /** At most {@code max} hits per {@code window}. */
    public record Rule(int max, Duration window) {
    }

    private static final class Bucket {
        final ArrayDeque<Long> hits = new ArrayDeque<>();
        long expiresAt;
    }

    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    // Monotonic clock in nanoseconds; replaceable in tests
    private final LongSupplier clock;

    public RateLimiter() {
        this(System::nanoTime);
    }

    RateLimiter(LongSupplier clock) {
        this.clock = clock;
    }

    /** Seconds until the key is under its limit again; 0 when it is not blocked. Records nothing. */
    public long secondsUntilAllowed(String key, Rule rule) {
        long[] wait = {0};

        buckets.computeIfPresent(key, (k, bucket) -> {
            long now = clock.getAsLong();
            prune(bucket, now, rule);
            wait[0] = waitSeconds(bucket, now, rule);

            return bucket.hits.isEmpty() ? null : bucket;
        });

        return wait[0];
    }

    /** Records one hit, e.g. a failed login. */
    public void record(String key, Rule rule) {
        buckets.compute(key, (k, bucket) -> {
            long now = clock.getAsLong();
            Bucket target = bucket == null ? new Bucket() : bucket;

            prune(target, now, rule);

            target.hits.addLast(now);
            target.expiresAt = now + rule.window().toNanos();

            return target;
        });
    }

    /** Records a hit when the key is under its limit and returns 0; otherwise returns the seconds to wait. */
    public long tryAcquire(String key, Rule rule) {
        long[] wait = {0};

        buckets.compute(key, (k, bucket) -> {
            long now = clock.getAsLong();
            Bucket target = bucket == null ? new Bucket() : bucket;

            prune(target, now, rule);

            wait[0] = waitSeconds(target, now, rule);

            if (wait[0] == 0) {
                target.hits.addLast(now);
                target.expiresAt = now + rule.window().toNanos();
            }

            return target.hits.isEmpty() ? null : target;
        });

        return wait[0];
    }

    /** Forgets a key, e.g. after a successful login. */
    public void clear(String key) {
        buckets.remove(key);
    }

    // Keeps memory bounded: drops keys whose last hit is older than their window
    @Scheduled(fixedDelay = 10, timeUnit = TimeUnit.MINUTES)
    void evictExpired() {
        long now = clock.getAsLong();

        buckets.entrySet().removeIf(
                entry -> now - entry.getValue().expiresAt >= 0
        );
    }

    private static void prune(Bucket bucket, long now, Rule rule) {
        long windowNanos = rule.window().toNanos();

        while (!bucket.hits.isEmpty()
                && now - bucket.hits.peekFirst() >= windowNanos) {
            bucket.hits.pollFirst();
        }
    }

    // Blocked until enough old hits expire for the count to drop below max
    private static long waitSeconds(Bucket bucket, long now, Rule rule) {
        int excess = bucket.hits.size() - rule.max();

        if (excess < 0) {
            return 0;
        }

        Iterator<Long> oldestFirst = bucket.hits.iterator();

        long mustExpire = oldestFirst.next();

        for (int i = 0; i < excess; i++) {
            mustExpire = oldestFirst.next();
        }

        long remainingNanos =
                mustExpire + rule.window().toNanos() - now;

        return Math.max(
                1,
                TimeUnit.NANOSECONDS.toSeconds(
                        remainingNanos + TimeUnit.SECONDS.toNanos(1) - 1
                )
        );
    }
}
