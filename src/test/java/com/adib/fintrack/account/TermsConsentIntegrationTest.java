package com.adib.fintrack.account;

import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.support.PostgresTestBase;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TermsConsentIntegrationTest extends PostgresTestBase {

    @Test
    void register_storesWhenAndWhichTermsWereAccepted() throws Exception {
        String email = uniqueEmail("terms");
        LocalDateTime before = LocalDateTime.now().minusSeconds(1);

        doPost("/register", registerJson(email, "\"acceptedTerms\":true,\"termsVersion\":\"2026-12-02\""), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.termsAcceptedAt").doesNotExist());

        ProfileEntity saved = profileRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertNotNull(saved.getTermsAcceptedAt());
        assertTrue(saved.getTermsAcceptedAt().isAfter(before));
        assertEquals("2026-12-02", saved.getTermsVersion());
    }

    @Test
    void register_withoutTheTermsFields_stillWorks_andStoresNothing() throws Exception {
        String email = uniqueEmail("legacy");

        doPost("/register", registerJson(email, null), null).andExpect(status().isCreated());

        ProfileEntity saved = profileRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertNull(saved.getTermsAcceptedAt());
        assertNull(saved.getTermsVersion());
    }

    @Test
    void register_withAcceptedTermsFalse_storesNothing() throws Exception {
        String email = uniqueEmail("declined");

        doPost("/register", registerJson(email, "\"acceptedTerms\":false,\"termsVersion\":\"2026-12-02\""), null)
                .andExpect(status().isCreated());

        ProfileEntity saved = profileRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertNull(saved.getTermsAcceptedAt());
        assertNull(saved.getTermsVersion());
    }

    @Test
    void register_rejectsAnInvalidTermsVersion_andCreatesNoAccount() throws Exception {
        String email = uniqueEmail("badversion");

        doPost("/register", registerJson(email, "\"acceptedTerms\":true,\"termsVersion\":\"not a version!\""), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid terms version"));

        assertFalse(profileRepository.findByEmailIgnoreCase(email).isPresent());
    }

    @Test
    void register_stampsPasswordChangedAtOnNewAccounts() throws Exception {
        String email = uniqueEmail("stamped");

        doPost("/register", registerJson(email, null), null).andExpect(status().isCreated());

        // Keeps a token of an earlier, deleted account with the same email from working on this one
        assertNotNull(profileRepository.findByEmailIgnoreCase(email).orElseThrow().getPasswordChangedAt());
    }

    // extraFields is raw JSON like "\"acceptedTerms\":true"; null adds nothing
    private static String registerJson(String email, String extraFields) {
        String extra = extraFields == null ? "" : "," + extraFields;
        return "{\"fullName\":\"Terms User\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"" + extra + "}";
    }
}