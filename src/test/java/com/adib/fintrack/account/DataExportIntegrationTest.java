package com.adib.fintrack.account;

import com.adib.fintrack.entity.CategoryEntity;
import com.adib.fintrack.entity.IncomeEntity;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.support.PostgresTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DataExportIntegrationTest extends PostgresTestBase {

    private static final String CSV_HEADER = "id,date,name,category,amount,icon,created_at";

    @Test
    void export_containsTheUsersOwnData_andNothingOfOtherUsers() throws Exception {
        ProfileEntity user = createUser("export");
        ProfileEntity other = createUser("exportother");

        CategoryEntity salary = createCategory(user, "Salary", INCOME);
        CategoryEntity food = createCategory(user, "Food", EXPENSE);
        seedTransaction(INCOME, user, salary, "Monthly salary", "5000.50", LocalDate.of(2026, 11, 1));
        seedTransaction(EXPENSE, user, food, "Lunch", "120.00", LocalDate.of(2026, 11, 2));

        CategoryEntity secret = createCategory(other, "Secret category", INCOME);
        seedTransaction(INCOME, other, secret, "Other person's pay", "999.00", LocalDate.of(2026, 11, 3));

        MvcResult result = doGet("/profile/export", tokenFor(user))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/zip"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("attachment")))
                .andReturn();
        Map<String, String> files = unzip(result.getResponse().getContentAsByteArray());

        assertEquals(Set.of("fintrack-data.json", "incomes.csv", "expenses.csv"), files.keySet());

        String json = files.get("fintrack-data.json");
        assertEquals(user.getEmail(), JsonPath.<String>read(json, "$.profile.email"));
        assertEquals(2, JsonPath.<List<Object>>read(json, "$.categories").size());

        List<Map<String, Object>> incomes = JsonPath.read(json, "$.incomes");
        assertEquals(1, incomes.size());
        assertEquals("Monthly salary", incomes.get(0).get("name"));
        assertEquals("Salary", incomes.get(0).get("category"));
        assertEquals("2026-11-01", incomes.get(0).get("date"));
        assertEquals(0, new BigDecimal("5000.50").compareTo(new BigDecimal(String.valueOf(incomes.get(0).get("amount")))));

        List<Map<String, Object>> expenses = JsonPath.read(json, "$.expenses");
        assertEquals(1, expenses.size());
        assertEquals("Lunch", expenses.get(0).get("name"));

        for (String content : files.values()) {
            assertFalse(content.contains(other.getEmail()));
            assertFalse(content.contains("Other person's pay"));
            assertFalse(content.contains("Secret category"));
        }
    }

    @Test
    void export_neverContainsThePasswordHashOrAnyToken() throws Exception {
        ProfileEntity user = createUser("secrets");
        user.setActivationToken("activation-token-1234567890");
        user.setPasswordResetToken("a".repeat(64));
        profileRepository.save(user);
        String passwordHash = user.getPassword();

        Map<String, String> files = exportOf(tokenFor(user));

        for (String content : files.values()) {
            assertFalse(content.contains(passwordHash));
            assertFalse(content.contains("activation-token-1234567890"));
            assertFalse(content.contains("a".repeat(64)));
        }
        String json = files.get("fintrack-data.json");
        assertFalse(json.contains("\"password\""));
        assertFalse(json.toLowerCase().contains("token"));
    }

    @Test
    void export_csvIsSafeForSpreadsheets() throws Exception {
        ProfileEntity user = createUser("csv");
        CategoryEntity category = createCategory(user, "Misc", INCOME);
        LocalDate date = LocalDate.of(2026, 11, 5);
        seedTransaction(INCOME, user, category, "=HYPERLINK(\"http://evil\",\"x\")", "10.00", date);
        seedTransaction(INCOME, user, category, "বেতন, মার্চ", "20.00", date);

        String csv = exportOf(tokenFor(user)).get("incomes.csv");

        // BOM first, so Excel reads the file as UTF-8
        assertTrue(csv.startsWith("\uFEFF" + CSV_HEADER + "\r\n"));
        // A formula is defused with a leading ' and quoted because it holds commas and quotes
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://evil\"\",\"\"x\"\")\""));
        // Commas inside a value are quoted; Bangla text survives
        assertTrue(csv.contains("\"বেতন, মার্চ\""));
    }

    @Test
    void export_readsMoreRowsThanOneBatch_withoutSkippingOrRepeatingAny() throws Exception {
        ProfileEntity user = createUser("bulk");
        CategoryEntity category = createCategory(user, "Bulk", INCOME);

        int rows = 2_350;
        List<IncomeEntity> incomes = new ArrayList<>();
        for (int i = 1; i <= rows; i++) {
            incomes.add(IncomeEntity.builder()
                    .name("Row " + i)
                    .amount(new BigDecimal("1.00"))
                    .date(LocalDate.of(2026, 1, 1))
                    .category(category)
                    .profile(user)
                    .build());
        }
        incomeRepository.saveAll(incomes);

        Map<String, String> files = exportOf(tokenFor(user));

        List<Number> ids = JsonPath.read(files.get("fintrack-data.json"), "$.incomes[*].id");
        assertEquals(rows, ids.size());
        Set<Long> distinctIds = new HashSet<>();
        for (Number id : ids) {
            distinctIds.add(id.longValue());
        }
        assertEquals(rows, distinctIds.size());

        // Header + one line per row
        assertEquals(rows + 1, files.get("incomes.csv").split("\r\n").length);
    }

    @Test
    void export_ofAnEmptyAccount_isStillAValidFile() throws Exception {
        ProfileEntity user = createUser("empty");

        Map<String, String> files = exportOf(tokenFor(user));

        String json = files.get("fintrack-data.json");
        assertEquals(0, JsonPath.<List<Object>>read(json, "$.categories").size());
        assertEquals(0, JsonPath.<List<Object>>read(json, "$.incomes").size());
        assertEquals(0, JsonPath.<List<Object>>read(json, "$.expenses").size());
        assertEquals(1, files.get("incomes.csv").split("\r\n").length);
        assertEquals(1, files.get("expenses.csv").split("\r\n").length);
    }

    @Test
    void export_needsAToken() throws Exception {
        doGet("/profile/export", null).andExpect(status().isUnauthorized());
    }

    @Test
    void export_isRateLimitedToFiveAnHour() throws Exception {
        ProfileEntity user = createUser("ratelimit");
        String token = tokenFor(user);

        for (int attempt = 1; attempt <= 5; attempt++) {
            doGet("/profile/export", token).andExpect(status().isOk());
        }

        doGet("/profile/export", token)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    // -------------------------------------------------------------------- helpers

    private Map<String, String> exportOf(String token) throws Exception {
        MvcResult result = doGet("/profile/export", token).andExpect(status().isOk()).andReturn();
        return unzip(result.getResponse().getContentAsByteArray());
    }

    // File name -> UTF-8 text of every entry
    private static Map<String, String> unzip(byte[] zip) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                files.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return files;
    }
}