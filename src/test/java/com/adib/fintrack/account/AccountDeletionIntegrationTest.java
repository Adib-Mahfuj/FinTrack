package com.adib.fintrack.account;

import com.adib.fintrack.entity.CategoryEntity;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccountDeletionIntegrationTest extends PostgresTestBase {

    @Test
    void delete_removesTheAccountAndAllItsData_butNotOtherUsersData() throws Exception {
        ProfileEntity leaving = createUser("leaving");
        ProfileEntity staying = createUser("staying");
        seedData(leaving, "Mine");
        seedData(staying, "Theirs");

        doPost("/profile/delete", passwordJson(PASSWORD), tokenFor(leaving))
                .andExpect(status().isNoContent());

        assertTrue(profileRepository.findById(leaving.getId()).isEmpty());
        assertTrue(categoryRepository.findByProfileId(leaving.getId()).isEmpty());
        assertTrue(incomeRepository.findByProfileIdOrderByDateDesc(leaving.getId()).isEmpty());
        assertTrue(expenseRepository.findByProfileIdOrderByDateDesc(leaving.getId()).isEmpty());

        // The other user is untouched
        assertTrue(profileRepository.findById(staying.getId()).isPresent());
        assertEquals(2, categoryRepository.findByProfileId(staying.getId()).size());
        assertEquals(2, incomeRepository.findByProfileIdOrderByDateDesc(staying.getId()).size());
        assertEquals(2, expenseRepository.findByProfileIdOrderByDateDesc(staying.getId()).size());
        doGet("/profile", tokenFor(staying)).andExpect(status().isOk());
    }

    @Test
    void delete_makesTheOldTokenUseless_right_away() throws Exception {
        ProfileEntity user = createUser("tokenless");
        String token = tokenFor(user);
        doGet("/profile", token).andExpect(status().isOk());

        doPost("/profile/delete", passwordJson(PASSWORD), token).andExpect(status().isNoContent());

        doGet("/profile", token).andExpect(status().isUnauthorized());
        doGet("/incomes", token).andExpect(status().isUnauthorized());
        doPost("/profile/delete", passwordJson(PASSWORD), token).andExpect(status().isUnauthorized());
    }

    @Test
    void delete_withTheWrongPassword_changesNothing_andKeepsTheSessionAlive() throws Exception {
        ProfileEntity user = createUser("wrongpass");
        seedData(user, "Keep");
        String token = tokenFor(user);

        // 400, not 401: the frontend must not treat this as an expired session
        doPost("/profile/delete", passwordJson("not-the-password"), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Password is incorrect"));

        assertTrue(profileRepository.findById(user.getId()).isPresent());
        assertEquals(2, incomeRepository.findByProfileIdOrderByDateDesc(user.getId()).size());
        doGet("/profile", token).andExpect(status().isOk());
    }

    @Test
    void delete_withoutAPassword_isRejected() throws Exception {
        ProfileEntity user = createUser("nopass");

        doPost("/profile/delete", "{}", tokenFor(user))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Enter your password to delete your account"));

        assertTrue(profileRepository.findById(user.getId()).isPresent());
    }

    @Test
    void delete_needsAToken() throws Exception {
        doPost("/profile/delete", passwordJson(PASSWORD), null).andExpect(status().isUnauthorized());
    }

    @Test
    void delete_isRateLimitedAfterFiveWrongPasswords() throws Exception {
        ProfileEntity user = createUser("limited");
        String token = tokenFor(user);

        for (int attempt = 1; attempt <= 5; attempt++) {
            doPost("/profile/delete", passwordJson("wrong-password"), token)
                    .andExpect(status().isBadRequest());
        }

        doPost("/profile/delete", passwordJson("wrong-password"), token)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // Blocked before the password is checked, so the right password does not help either
        doPost("/profile/delete", passwordJson(PASSWORD), token)
                .andExpect(status().isTooManyRequests());
        assertTrue(profileRepository.findById(user.getId()).isPresent());
    }

    @Test
    void delete_sendsOneConfirmationEmailWithoutPersonalData() throws Exception {
        ProfileEntity user = createUser("goodbye");

        doPost("/profile/delete", passwordJson(PASSWORD), tokenFor(user)).andExpect(status().isNoContent());

        ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        // The email is sent in the background, so wait for it
        verify(emailService, timeout(3000)).sendEmailAsync(eq(user.getEmail()), subject.capture(), body.capture());
        assertTrue(subject.getValue().contains("deleted"));
        assertFalse(body.getValue().contains(PASSWORD));
    }

    @Test
    void registeringTheSameEmailAgain_doesNotRevive_theOldToken() throws Exception {
        ProfileEntity old = createUser("comeback");
        String oldToken = tokenFor(old);
        String email = old.getEmail();

        doPost("/profile/delete", passwordJson(PASSWORD), oldToken).andExpect(status().isNoContent());

        // A JWT stores its issue time in whole seconds, so the new account has to be created in a later second
        Thread.sleep(1_200);

        doPost("/register", registerJson(email), null).andExpect(status().isCreated());
        String activationToken = profileRepository.findByEmailIgnoreCase(email).orElseThrow().getActivationToken();
        doGet("/activate?token=" + activationToken, null).andExpect(status().isOk());

        ResultActions login = doPost("/login", loginJson(email), null).andExpect(status().isOk());
        String newToken = jsonValue(login, "$.token");

        // Same email, but a different account: only the new token works
        doGet("/profile", oldToken).andExpect(status().isUnauthorized());
        doGet("/profile", newToken).andExpect(status().isOk());

        ProfileEntity renewed = profileRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertFalse(renewed.getId().equals(old.getId()));
        assertTrue(incomeRepository.findByProfileIdOrderByDateDesc(renewed.getId()).isEmpty());
    }

    // -------------------------------------------------------------------- helpers

    // Two categories, two incomes and two expenses owned by the user
    private void seedData(ProfileEntity user, String label) {
        CategoryEntity incomeCategory = createCategory(user, label + " income category", INCOME);
        CategoryEntity expenseCategory = createCategory(user, label + " expense category", EXPENSE);
        LocalDate today = LocalDate.now();

        seedTransaction(INCOME, user, incomeCategory, label + " income 1", "100.00", today);
        seedTransaction(INCOME, user, incomeCategory, label + " income 2", "200.00", today);
        seedTransaction(EXPENSE, user, expenseCategory, label + " expense 1", "10.00", today);
        seedTransaction(EXPENSE, user, expenseCategory, label + " expense 2", "20.00", today);
    }

    private static String passwordJson(String password) {
        return """
                {"password":"%s"}""".formatted(password);
    }

    private static String registerJson(String email) {
        return """
                {"fullName":"Comeback User","email":"%s","password":"%s","acceptedTerms":true,"termsVersion":"2026-12-02"}"""
                .formatted(email, PASSWORD);
    }

    private static String loginJson(String email) {
        return """
                {"email":"%s","password":"%s"}""".formatted(email, PASSWORD);
    }
}