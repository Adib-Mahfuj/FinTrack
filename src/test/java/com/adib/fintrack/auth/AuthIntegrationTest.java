package com.adib.fintrack.auth;

import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.support.PostgresTestBase;
import com.adib.fintrack.util.CooldownGuard;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthIntegrationTest extends PostgresTestBase {

    private static final String NEW_PASSWORD = "NewPassw0rd!test";
    private static final String RESET_SENT = "If an account exists for this email, a reset link has been sent";
    private static final String INVALID_RESET = "This reset link is invalid or has expired";
    private static final Pattern RESET_TOKEN = Pattern.compile("reset-password\\?token=([A-Za-z0-9_-]+)");

    @Autowired
    private CooldownGuard cooldownGuard;

    // ------------------------------------------------------------------ register

    @Test
    void register_createsAnInactiveAccountAndEmailsTheActivationLink() throws Exception {
        String email = uniqueEmail("register");

        doPost("/register", registerJson("Reg User", email, PASSWORD), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.password").doesNotExist());

        ProfileEntity saved = profileRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertFalse(saved.getIsActive());
        assertNotNull(saved.getActivationToken());
        assertNotEquals(PASSWORD, saved.getPassword());
        assertTrue(passwordEncoder.matches(PASSWORD, saved.getPassword()));

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq(email), anyString(), body.capture());
        assertTrue(body.getValue().contains("/api/v1.0/activate?token=" + saved.getActivationToken()));
    }

    @Test
    void register_rejectsTheEmailOfAnActiveAccount_ignoringCase() throws Exception {
        ProfileEntity existing = createUser("taken");

        doPost("/register", registerJson("Other Person", existing.getEmail().toUpperCase(Locale.ROOT), PASSWORD), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("An account with this email already exists"));

        verify(emailService, never()).sendEmail(eq(existing.getEmail()), anyString(), anyString());
    }

    @Test
    void register_validatesTheInput() throws Exception {
        doPost("/register", registerJson("", uniqueEmail("blank"), PASSWORD), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Full name is required"));

        doPost("/register", registerJson("Bad Email", "not-an-email", PASSWORD), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Enter a valid email address"));

        doPost("/register", registerJson("Short Password", uniqueEmail("short"), "short"), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Password must be at least 8 characters"));
    }

    @Test
    void register_secondAttemptRightAway_isThrottled() throws Exception {
        String email = uniqueEmail("throttled");

        doPost("/register", registerJson("First Try", email, PASSWORD), null)
                .andExpect(status().isCreated());
        doPost("/register", registerJson("Second Try", email, PASSWORD), null)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message", containsString("activation email was sent a moment ago")));

        verify(emailService, times(1)).sendEmail(eq(email), anyString(), anyString());
    }

    @Test
    void register_again_replacesAnUnactivatedAccountAndKillsTheOldLink() throws Exception {
        String email = uniqueEmail("again");

        doPost("/register", registerJson("First Name", email, PASSWORD), null)
                .andExpect(status().isCreated());
        String oldToken = profileRepository.findByEmailIgnoreCase(email).orElseThrow().getActivationToken();

        // The 60 second cooldown is time based, so free it instead of waiting
        cooldownGuard.release("activation:" + email);

        doPost("/register", registerJson("Second Name", email, NEW_PASSWORD), null)
                .andExpect(status().isCreated());

        ProfileEntity replaced = profileRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertEquals("Second Name", replaced.getFullName());
        assertNotEquals(oldToken, replaced.getActivationToken());
        assertTrue(passwordEncoder.matches(NEW_PASSWORD, replaced.getPassword()));

        doGet("/activate?token=" + oldToken, null).andExpect(status().isBadRequest());
        doGet("/activate?token=" + replaced.getActivationToken(), null).andExpect(status().isOk());
        doPost("/login", credentials(email, NEW_PASSWORD), null).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- activation

    @Test
    void activation_unlocksLogin() throws Exception {
        String email = uniqueEmail("activate");
        doPost("/register", registerJson("Activate Me", email, PASSWORD), null)
                .andExpect(status().isCreated());
        String token = profileRepository.findByEmailIgnoreCase(email).orElseThrow().getActivationToken();

        // Right password, but the account is not active yet
        doPost("/login", credentials(email, PASSWORD), null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Account is not active. Please activate your account first."));

        doGet("/activate?token=" + token, null)
                .andExpect(status().isOk())
                .andExpect(content().string("Profile activated successfully"));

        doPost("/login", credentials(email, PASSWORD), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void activation_rejectsUnknownAndMissingTokens() throws Exception {
        doGet("/activate?token=does-not-exist", null)
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Invalid activation Token"));

        doGet("/activate", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing required parameter 'token'"));
    }

    // --------------------------------------------------------------------- login

    @Test
    void login_succeedsWithTheRightPassword_ignoringEmailCase() throws Exception {
        ProfileEntity user = createUser("login");

        ResultActions login = doPost("/login", credentials(user.getEmail().toUpperCase(Locale.ROOT), PASSWORD), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value(user.getEmail()))
                .andExpect(jsonPath("$.user.password").doesNotExist());

        String token = jsonValue(login, "$.token");
        doGet("/profile", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(user.getEmail()));
    }

    @Test
    void login_wrongPasswordAndUnknownEmail_giveTheSameAnswer() throws Exception {
        ProfileEntity user = createUser("wrong");

        doPost("/login", credentials(user.getEmail(), "wrong-password"), null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"));

        doPost("/login", credentials(uniqueEmail("nobody"), PASSWORD), null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    void login_requiresEmailAndPassword() throws Exception {
        doPost("/login", credentials("", ""), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Email and password are required"));

        doPost("/login", "{}", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Email and password are required"));
    }

    @Test
    void login_isBlockedAfterFiveFailedAttempts() throws Exception {
        ProfileEntity user = createUser("limited");
        ProfileEntity bystander = createUser("bystander");

        // All requests of this test come from the same IP (see PostgresTestBase)
        for (int attempt = 1; attempt <= 5; attempt++) {
            doPost("/login", credentials(user.getEmail(), "wrong-password"), null)
                    .andExpect(status().isUnauthorized());
        }

        doPost("/login", credentials(user.getEmail(), "wrong-password"), null)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.retryAfterSeconds").isNumber())
                .andExpect(jsonPath("$.message", containsString("Too many login attempts")));

        // The limit is checked before the password, so the right password does not help either
        doPost("/login", credentials(user.getEmail(), PASSWORD), null)
                .andExpect(status().isTooManyRequests());

        // The block is per IP and email: another account from the same IP can still sign in
        doPost("/login", credentials(bystander.getEmail(), PASSWORD), null)
                .andExpect(status().isOk());
    }

    @Test
    void protectedEndpoint_rejectsMissingBadAndUnusableTokens() throws Exception {
        ProfileEntity inactive = createInactiveUser("inactive");

        doGet("/profile", null).andExpect(status().isUnauthorized());
        doGet("/profile", "not-a-jwt").andExpect(status().isUnauthorized());

        // Signed correctly, but the account does not exist (deleted) or was never activated
        doGet("/profile", jwtUtil.generateToken(uniqueEmail("ghost"))).andExpect(status().isUnauthorized());
        doGet("/profile", tokenFor(inactive)).andExpect(status().isUnauthorized());
    }

    // ----------------------------------------------------------- forgot password

    @Test
    void forgotPassword_unknownAndInactiveAccounts_getTheSameAnswerAndNoEmail() throws Exception {
        String unknown = uniqueEmail("nobody");
        ProfileEntity inactive = createInactiveUser("pending");

        doPost("/forgot-password", emailJson(unknown), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(RESET_SENT));
        doPost("/forgot-password", emailJson(inactive.getEmail()), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(RESET_SENT));
        doPost("/forgot-password", emailJson("not-an-email"), null)
                .andExpect(status().isBadRequest());

        // The mail would be sent in the background, so give it a moment before checking
        verify(emailService, after(300).never()).sendEmailAsync(eq(unknown), anyString(), anyString());
        verify(emailService, never()).sendEmailAsync(eq(inactive.getEmail()), anyString(), anyString());
    }

    @Test
    void forgotPassword_sendsOneLink_andAnImmediateSecondRequestSendsNone() throws Exception {
        ProfileEntity user = createUser("forgot");

        String rawToken = requestResetToken(user.getEmail());

        // Only the hash of the token is stored
        String stored = profileRepository.findByEmailIgnoreCase(user.getEmail()).orElseThrow().getPasswordResetToken();
        assertNotEquals(rawToken, stored);
        assertEquals(64, stored.length());

        doPost("/forgot-password", emailJson(user.getEmail()), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(RESET_SENT));
        verify(emailService, after(300).times(1)).sendEmailAsync(eq(user.getEmail()), anyString(), anyString());
    }

    // ------------------------------------------------------------ reset password

    @Test
    void resetPassword_changesThePasswordAndConsumesTheToken() throws Exception {
        ProfileEntity user = createUser("reset");
        String token = requestResetToken(user.getEmail());

        doPost("/reset-password", resetJson(token, NEW_PASSWORD), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password has been reset successfully"));

        doPost("/login", credentials(user.getEmail(), NEW_PASSWORD), null).andExpect(status().isOk());
        doPost("/login", credentials(user.getEmail(), PASSWORD), null).andExpect(status().isUnauthorized());

        // A reset link works only once
        doPost("/reset-password", resetJson(token, "Another1pass!"), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(INVALID_RESET));

        ProfileEntity saved = profileRepository.findByEmailIgnoreCase(user.getEmail()).orElseThrow();
        assertNull(saved.getPasswordResetToken());
        assertNotNull(saved.getPasswordChangedAt());
    }

    @Test
    void resetPassword_signsOutOlderTokens() throws Exception {
        ProfileEntity user = createUser("signout");
        String oldToken = tokenFor(user);
        doGet("/profile", oldToken).andExpect(status().isOk());

        // A JWT stores its issue time in whole seconds, so the reset has to happen in a later second
        waitForNextSecond();
        String resetToken = requestResetToken(user.getEmail());
        doPost("/reset-password", resetJson(resetToken, NEW_PASSWORD), null).andExpect(status().isOk());

        doGet("/profile", oldToken).andExpect(status().isUnauthorized());

        ResultActions login = doPost("/login", credentials(user.getEmail(), NEW_PASSWORD), null)
                .andExpect(status().isOk());
        String newToken = jsonValue(login, "$.token");
        doGet("/profile", newToken).andExpect(status().isOk());
    }

    @Test
    void resetPassword_rejectsUnknownMissingAndExpiredTokens() throws Exception {
        doPost("/reset-password", resetJson("unknown-token", NEW_PASSWORD), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(INVALID_RESET));

        doPost("/reset-password", "{\"newPassword\":\"" + NEW_PASSWORD + "\"}", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(INVALID_RESET));

        ProfileEntity user = createUser("expired");
        String token = requestResetToken(user.getEmail());

        ProfileEntity stored = profileRepository.findByEmailIgnoreCase(user.getEmail()).orElseThrow();
        stored.setPasswordResetExpiresAt(LocalDateTime.now().minusMinutes(1));
        profileRepository.save(stored);

        doPost("/reset-password", resetJson(token, NEW_PASSWORD), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(INVALID_RESET));

        // The password did not change
        doPost("/login", credentials(user.getEmail(), PASSWORD), null).andExpect(status().isOk());
    }

    @Test
    void resetPassword_weakPasswordIsRejectedAndTheLinkStaysUsable() throws Exception {
        ProfileEntity user = createUser("weak");
        String token = requestResetToken(user.getEmail());

        doPost("/reset-password", resetJson(token, "short"), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Password must be at least 8 characters"));

        doPost("/reset-password", resetJson(token, NEW_PASSWORD), null)
                .andExpect(status().isOk());
    }

    // ----------------------------------------------------------- change password

    @Test
    void changePassword_returnsAFreshTokenAndSignsOutTheOldOne() throws Exception {
        ProfileEntity user = createUser("change");
        String oldToken = tokenFor(user);

        // A JWT stores its issue time in whole seconds, so the change has to happen in a later second
        waitForNextSecond();

        ResultActions changed = doPut("/profile/password", changeJson(PASSWORD, NEW_PASSWORD), oldToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password updated successfully"));
        String newToken = jsonValue(changed, "$.token");

        doGet("/profile", oldToken).andExpect(status().isUnauthorized());
        doGet("/profile", newToken).andExpect(status().isOk());

        doPost("/login", credentials(user.getEmail(), NEW_PASSWORD), null).andExpect(status().isOk());
        doPost("/login", credentials(user.getEmail(), PASSWORD), null).andExpect(status().isUnauthorized());
    }

    @Test
    void changePassword_validatesTheInputAndBlocksPasswordGuessing() throws Exception {
        ProfileEntity user = createUser("guess");
        String token = tokenFor(user);

        doPut("/profile/password", changeJson(PASSWORD, PASSWORD), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("New password must be different from the current password"));
        doPut("/profile/password", changeJson(PASSWORD, "short"), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Password must be at least 8 characters"));

        for (int attempt = 1; attempt <= 5; attempt++) {
            doPut("/profile/password", changeJson("wrong-password", NEW_PASSWORD), token)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Current password is incorrect"));
        }

        doPut("/profile/password", changeJson("wrong-password", NEW_PASSWORD), token)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // Blocked before the password is checked, so the right password does not help either
        doPut("/profile/password", changeJson(PASSWORD, NEW_PASSWORD), token)
                .andExpect(status().isTooManyRequests());
    }

    // -------------------------------------------------------------------- helpers

    // Asks for a reset link and returns the raw token from the (mocked) email
    private String requestResetToken(String email) throws Exception {
        doPost("/forgot-password", emailJson(email), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(RESET_SENT));

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        // The mail is sent in the background, so wait for it
        verify(emailService, timeout(3000)).sendEmailAsync(eq(email), anyString(), body.capture());

        Matcher matcher = RESET_TOKEN.matcher(body.getValue());
        assertTrue(matcher.find(), "The email has no reset link");
        return matcher.group(1);
    }

    private static void waitForNextSecond() throws InterruptedException {
        Thread.sleep(1_200);
    }

    private static String registerJson(String fullName, String email, String password) {
        return """
                {"fullName":"%s","email":"%s","password":"%s"}""".formatted(fullName, email, password);
    }

    private static String credentials(String email, String password) {
        return """
                {"email":"%s","password":"%s"}""".formatted(email, password);
    }

    private static String emailJson(String email) {
        return """
                {"email":"%s"}""".formatted(email);
    }

    private static String resetJson(String token, String newPassword) {
        return """
                {"token":"%s","newPassword":"%s"}""".formatted(token, newPassword);
    }

    private static String changeJson(String currentPassword, String newPassword) {
        return """
                {"currentPassword":"%s","newPassword":"%s"}""".formatted(currentPassword, newPassword);
    }
}