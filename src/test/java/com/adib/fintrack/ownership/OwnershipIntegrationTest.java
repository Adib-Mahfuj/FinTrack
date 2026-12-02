package com.adib.fintrack.ownership;

import com.adib.fintrack.entity.CategoryEntity;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OwnershipIntegrationTest extends PostgresTestBase {

    private ProfileEntity owner;
    private ProfileEntity other;
    private String ownerToken;
    private String otherToken;

    @BeforeEach
    void createTwoUsers() {
        owner = createUser("alice");
        other = createUser("bob");
        ownerToken = tokenFor(owner);
        otherToken = tokenFor(other);
    }

    // ------------------------------------------------------------ authentication

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
            "GET,/incomes",
            "GET,/expenses",
            "POST,/incomes",
            "POST,/expenses",
            "DELETE,/incomes/1",
            "DELETE,/expenses/1",
            "GET,/categories",
            "GET,/categories/income",
            "POST,/categories",
            "PUT,/categories/1",
            "DELETE,/categories/1",
            "POST,/filter",
            "POST,/filter/range",
            "GET,/dashboard",
            "GET,/excel/download/income",
            "GET,/excel/download/expense",
            "GET,/email/income-excel",
            "GET,/email/expense-excel",
            "GET,/profile",
            "PUT,/profile",
            "PUT,/profile/password"
    })
    void everyEndpointNeedsAToken(String method, String path) throws Exception {
        String body = "POST".equals(method) || "PUT".equals(method) ? "{}" : null;

        call(methodOf(method), path, body, null)
                .andExpect(status().isUnauthorized());
    }

    // -------------------------------------------------------- income and expense

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void delete_ofAnotherUsersRow_isNotFoundAndKeepsTheRow(String type) throws Exception {
        CategoryEntity otherCategory = createCategory(other, "Private", type);
        long otherRow = seedTransaction(type, other, otherCategory, "Private row", "99.00", LocalDate.now());

        doDelete(listPath(type) + "/" + otherRow, ownerToken)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").exists());
        assertTrue(transactionExists(type, otherRow));

        // The real owner can delete it
        doDelete(listPath(type) + "/" + otherRow, otherToken)
                .andExpect(status().isNoContent());
        assertFalse(transactionExists(type, otherRow));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void add_usesOnlyTheCallersOwnCategoriesOfTheRightType(String type) throws Exception {
        LocalDate today = LocalDate.now();
        String otherType = INCOME.equals(type) ? EXPENSE : INCOME;
        CategoryEntity ownCategory = createCategory(owner, "Own", type);
        CategoryEntity otherCategory = createCategory(other, "Theirs", type);
        CategoryEntity wrongTypeCategory = createCategory(owner, "Wrong type", otherType);

        // Somebody else's category
        doPost(listPath(type), transactionJson("Sneaky", "10.00", today, otherCategory.getId()), ownerToken)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Category not found for this profile"));

        // Own category, but of the other type
        doPost(listPath(type), transactionJson("Wrong", "10.00", today, wrongTypeCategory.getId()), ownerToken)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Selected category is not an " + type + " category"));

        // Own category of the right type
        ResultActions created = doPost(listPath(type), transactionJson("Fine", "12.34", today, ownCategory.getId()), ownerToken)
                .andExpect(status().isCreated());
        assertEquals(ownCategory.getId().longValue(), jsonLong(created, "$.categoryId"));

        // Only the successful request left a row
        doGet(listPath(type), ownerToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void listsSearchesAndExportsShowOnlyTheCallersRows(String type) throws Exception {
        LocalDate today = LocalDate.now();
        CategoryEntity ownCategory = createCategory(owner, "Rent", type);
        CategoryEntity otherCategory = createCategory(other, "Rent", type);

        Set<Long> ownIds = new HashSet<>();
        ownIds.add(seedTransaction(type, owner, ownCategory, "rent-a", "10.00", today));
        ownIds.add(seedTransaction(type, owner, ownCategory, "rent-b", "20.00", today));
        ownIds.add(seedTransaction(type, owner, ownCategory, "rent-c", "30.50", today));

        // Same names, same dates, much larger amounts: they must never show up for the owner
        for (int i = 0; i < 4; i++) {
            seedTransaction(type, other, otherCategory, "rent-x" + i, "1000.00", today);
        }

        // Paged list of the current month
        ResultActions list = doGet(listPath(type), ownerToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));
        assertEquals(ownIds, new HashSet<>(jsonLongs(list, "$.content[*].id")));

        // Keyword search: rows and the total amount cover only the owner
        String filter = filterJson(type, "rent", today.minusDays(1), today.plusDays(1), null, null, null, null);
        ResultActions filtered = doPost("/filter", filter, ownerToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));
        assertEquals(ownIds, new HashSet<>(jsonLongs(filtered, "$.content[*].id")));
        assertEquals(0, new BigDecimal("60.50").compareTo(jsonDecimal(filtered, "$.totalAmount")));

        // Unpaged range
        ResultActions range = doPost("/filter/range", filter, ownerToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));
        assertEquals(ownIds, new HashSet<>(jsonLongs(range, "$[*].id")));

        // Excel export: header plus the owner's three rows
        byte[] file = doGet("/excel/download/" + type, ownerToken)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        List<List<String>> rows = readExcel(file);
        assertEquals(4, rows.size());
        Set<String> names = new HashSet<>();
        for (int i = 1; i < rows.size(); i++) {
            names.add(rows.get(i).get(1));
        }
        assertEquals(Set.of("rent-a", "rent-b", "rent-c"), names);
    }

    // ----------------------------------------------------------------- dashboard

    @Test
    void dashboard_showsOnlyTheCallersTotalsAndRecentRows() throws Exception {
        LocalDate today = LocalDate.now();
        CategoryEntity ownIncome = createCategory(owner, "Salary", INCOME);
        CategoryEntity ownExpense = createCategory(owner, "Food", EXPENSE);
        CategoryEntity otherIncome = createCategory(other, "Salary", INCOME);
        CategoryEntity otherExpense = createCategory(other, "Food", EXPENSE);

        long income1 = seedTransaction(INCOME, owner, ownIncome, "Pay", "100.00", today);
        long income2 = seedTransaction(INCOME, owner, ownIncome, "Bonus", "50.00", today);
        long expense1 = seedTransaction(EXPENSE, owner, ownExpense, "Lunch", "30.00", today);
        seedTransaction(INCOME, other, otherIncome, "Their pay", "1000.00", today);
        seedTransaction(EXPENSE, other, otherExpense, "Their rent", "700.00", today);

        ResultActions dashboard = doGet("/dashboard", ownerToken).andExpect(status().isOk());
        assertEquals(0, new BigDecimal("150.00").compareTo(jsonDecimal(dashboard, "$.totalIncome")));
        assertEquals(0, new BigDecimal("30.00").compareTo(jsonDecimal(dashboard, "$.totalExpense")));
        assertEquals(0, new BigDecimal("120.00").compareTo(jsonDecimal(dashboard, "$.totalBalance")));
        assertEquals(Set.of(income1, income2), new HashSet<>(jsonLongs(dashboard, "$.recent5Incomes[*].id")));
        assertEquals(List.of(expense1), jsonLongs(dashboard, "$.recent5Expenses[*].id"));

        List<Long> profileIds = jsonLongs(dashboard, "$.recentTransactions[*].profileId");
        assertEquals(3, profileIds.size());
        assertTrue(profileIds.stream().allMatch(id -> id.equals(owner.getId())));

        // A user without any data sees zeros, not somebody else's numbers
        ResultActions empty = doGet("/dashboard", tokenFor(createUser("empty"))).andExpect(status().isOk());
        assertEquals(0, BigDecimal.ZERO.compareTo(jsonDecimal(empty, "$.totalIncome")));
        assertEquals(0, BigDecimal.ZERO.compareTo(jsonDecimal(empty, "$.totalExpense")));
        assertEquals(0, BigDecimal.ZERO.compareTo(jsonDecimal(empty, "$.totalBalance")));
        empty.andExpect(jsonPath("$.recentTransactions").isEmpty());
    }

    // ---------------------------------------------------------------- categories

    @Test
    void categories_ofAnotherUserAreInvisibleAndUntouchable() throws Exception {
        CategoryEntity ownCategory = createCategory(owner, "Salary", INCOME);
        // The same name for another user is fine
        CategoryEntity otherIncome = createCategory(other, "Salary", INCOME);
        CategoryEntity otherExpense = createCategory(other, "Food", EXPENSE);

        ResultActions all = doGet("/categories", ownerToken).andExpect(status().isOk());
        assertEquals(List.of(ownCategory.getId()), jsonLongs(all, "$[*].id"));

        ResultActions incomeOnly = doGet("/categories/income", ownerToken).andExpect(status().isOk());
        assertEquals(List.of(ownCategory.getId()), jsonLongs(incomeOnly, "$[*].id"));

        doGet("/categories/expense", ownerToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Changing or deleting somebody else's category looks like "not found" and changes nothing
        doPut("/categories/" + otherIncome.getId(), categoryJson("Hacked", "income"), ownerToken)
                .andExpect(status().isNotFound());
        assertEquals("Salary", categoryRepository.findById(otherIncome.getId()).orElseThrow().getName());

        doDelete("/categories/" + otherExpense.getId(), ownerToken)
                .andExpect(status().isNotFound());
        assertTrue(categoryRepository.existsById(otherExpense.getId()));

        // The real owner can change it
        doPut("/categories/" + otherIncome.getId(), categoryJson("Renamed", "income"), otherToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed"));
    }

    @Test
    void categories_arePerUser_andTheProfileIdInTheBodyIsIgnored() throws Exception {
        // The same name is allowed for two users, but not twice for one user
        doPost("/categories", categoryJson("Bonus", "income"), ownerToken).andExpect(status().isCreated());
        doPost("/categories", categoryJson("Bonus", "income"), otherToken).andExpect(status().isCreated());
        doPost("/categories", categoryJson("bonus", "income"), ownerToken).andExpect(status().isConflict());

        // A profileId sent by the client never decides who owns the category
        String spoofed = "{\"name\":\"Spoof\",\"type\":\"expense\",\"profileId\":" + other.getId() + "}";
        ResultActions created = doPost("/categories", spoofed, ownerToken).andExpect(status().isCreated());
        assertEquals(owner.getId().longValue(), jsonLong(created, "$.profileId"));

        long createdId = jsonLong(created, "$.id");
        assertTrue(categoryRepository.findByIdAndProfileId(createdId, owner.getId()).isPresent());
        assertTrue(categoryRepository.findByIdAndProfileId(createdId, other.getId()).isEmpty());

        // A category that has transactions cannot be deleted
        CategoryEntity used = createCategory(owner, "Used", INCOME);
        seedTransaction(INCOME, owner, used, "Pay", "10.00", LocalDate.now());
        doDelete("/categories/" + used.getId(), ownerToken)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("cannot be deleted")));
        assertTrue(categoryRepository.existsById(used.getId()));
    }

    // -------------------------------------------------------------------- helpers

    private static HttpMethod methodOf(String name) {
        return switch (name) {
            case "GET" -> HttpMethod.GET;
            case "POST" -> HttpMethod.POST;
            case "PUT" -> HttpMethod.PUT;
            case "DELETE" -> HttpMethod.DELETE;
            default -> throw new IllegalArgumentException("Unsupported method " + name);
        };
    }

    private static String categoryJson(String name, String type) {
        return """
                {"name":"%s","type":"%s"}""".formatted(name, type);
    }
}