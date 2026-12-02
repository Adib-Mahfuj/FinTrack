package com.adib.fintrack.account;

import com.adib.fintrack.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WarmupIntegrationTest extends PostgresTestBase {

    @Test
    void warmup_isPublic_andReachesTheDatabase() throws Exception {
        doGet("/warmup", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
    }

    @Test
    void warmup_neverFails_evenWhenCalledFarTooOften() throws Exception {
        // The per-IP limit only stops the database ping; the answer stays 200
        for (int call = 1; call <= 15; call++) {
            doGet("/warmup", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ok"));
        }
    }
}