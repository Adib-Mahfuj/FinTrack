package com.adib.fintrack.security;

import com.adib.fintrack.exception.TooManyRequestsException;
import com.adib.fintrack.util.RateLimiter;
import com.adib.fintrack.util.RateLimiter.Rule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Rate-limit policy for the authentication endpoints and the account endpoints.
 * Blocked requests are rejected with 429 instead of being delayed, so they never tie up a thread,
 * and the check runs before the (expensive) password hashing.
 * No account is ever locked: the limits are per IP, per IP and email, and per email, so a stranger
 * cannot lock the real owner out from another address.
 */
@Component
@RequiredArgsConstructor
public class AuthRateLimits {

    // Failed logins
    private static final Rule LOGIN_BY_IP = new Rule(20, Duration.ofMinutes(15));
    private static final Rule LOGIN_BY_IP_AND_EMAIL = new Rule(5, Duration.ofMinutes(15));
    private static final Rule LOGIN_BY_EMAIL = new Rule(30, Duration.ofHours(1));

    // Every request counts: each one may send an email
    private static final Rule REGISTER_BY_IP = new Rule(10, Duration.ofHours(1));
    private static final Rule FORGOT_BY_IP = new Rule(10, Duration.ofHours(1));
    private static final Rule FORGOT_BY_EMAIL = new Rule(5, Duration.ofHours(1));

    // Wrong current passwords on the change-password endpoint
    private static final Rule CHANGE_PASSWORD_BY_USER = new Rule(5, Duration.ofMinutes(15));

    // Wrong passwords on the delete-account endpoint
    private static final Rule DELETE_ACCOUNT_BY_USER = new Rule(5, Duration.ofMinutes(15));

    // Every export reads all rows of the user, so it is limited per user
    private static final Rule EXPORT_BY_USER = new Rule(5, Duration.ofHours(1));

    // Public warm-up endpoint: a few database pings per minute and IP are plenty
    private static final Rule WARMUP_BY_IP = new Rule(10, Duration.ofMinutes(1));

    private final RateLimiter limiter;

    // Login

    public void checkLogin(String ip, String email) {
        long wait = Math.max(
                limiter.secondsUntilAllowed(loginIpKey(ip), LOGIN_BY_IP),
                Math.max(
                        limiter.secondsUntilAllowed(loginPairKey(ip, email), LOGIN_BY_IP_AND_EMAIL),
                        limiter.secondsUntilAllowed(loginEmailKey(email), LOGIN_BY_EMAIL)));
        if (wait > 0) throw tooMany("login attempts", wait);
    }

    public void recordLoginFailure(String ip, String email) {
        limiter.record(loginIpKey(ip), LOGIN_BY_IP);
        limiter.record(loginPairKey(ip, email), LOGIN_BY_IP_AND_EMAIL);
        limiter.record(loginEmailKey(email), LOGIN_BY_EMAIL);
    }

    // The owner who finally typed the right password starts fresh; the IP-wide counters keep running
    public void recordLoginSuccess(String ip, String email) {
        limiter.clear(loginPairKey(ip, email));
    }

    // Registration and password reset requests

    public void checkRegister(String ip) {
        acquire("register:ip:" + ip, REGISTER_BY_IP, "sign-up attempts");
    }

    // Counted before the account lookup, so the answer never depends on whether the email exists
    public void checkForgotPassword(String ip, String email) {
        acquire("forgot:ip:" + ip, FORGOT_BY_IP, "password reset requests");
        acquire("forgot:email:" + email, FORGOT_BY_EMAIL, "password reset requests");
    }

    // Change password

    public void checkChangePassword(String userEmail) {
        long wait = limiter.secondsUntilAllowed(changePasswordKey(userEmail), CHANGE_PASSWORD_BY_USER);
        if (wait > 0) throw tooMany("password attempts", wait);
    }

    public void recordChangePasswordFailure(String userEmail) {
        limiter.record(changePasswordKey(userEmail), CHANGE_PASSWORD_BY_USER);
    }

    public void clearChangePassword(String userEmail) {
        limiter.clear(changePasswordKey(userEmail));
    }

    // Delete account

    public void checkDeleteAccount(String userEmail) {
        long wait = limiter.secondsUntilAllowed(deleteAccountKey(userEmail), DELETE_ACCOUNT_BY_USER);
        if (wait > 0) throw tooMany("password attempts", wait);
    }

    public void recordDeleteAccountFailure(String userEmail) {
        limiter.record(deleteAccountKey(userEmail), DELETE_ACCOUNT_BY_USER);
    }

    public void clearDeleteAccount(String userEmail) {
        limiter.clear(deleteAccountKey(userEmail));
    }

    // Data export: every request counts

    public void checkExport(String userEmail) {
        acquire("export:user:" + userEmail, EXPORT_BY_USER, "data exports");
    }

    // Warm-up: true when the call may touch the database

    public boolean allowWarmup(String ip) {
        return limiter.tryAcquire("warmup:ip:" + ip, WARMUP_BY_IP) == 0;
    }

    private void acquire(String key, Rule rule, String what) {
        long wait = limiter.tryAcquire(key, rule);
        if (wait > 0) throw tooMany(what, wait);
    }

    private static String loginIpKey(String ip) {
        return "login:ip:" + ip;
    }

    private static String loginPairKey(String ip, String email) {
        return "login:pair:" + ip + "|" + email;
    }

    private static String loginEmailKey(String email) {
        return "login:email:" + email;
    }

    private static String changePasswordKey(String userEmail) {
        return "change-password:user:" + userEmail;
    }

    private static String deleteAccountKey(String userEmail) {
        return "delete-account:user:" + userEmail;
    }

    private static TooManyRequestsException tooMany(String what, long seconds) {
        return new TooManyRequestsException("Too many " + what + ". Try again in " + describe(seconds) + ".", seconds);
    }

    private static String describe(long seconds) {
        if (seconds < 60) return seconds + (seconds == 1 ? " second" : " seconds");

        long minutes = (seconds + 59) / 60;
        return minutes + (minutes == 1 ? " minute" : " minutes");
    }
}