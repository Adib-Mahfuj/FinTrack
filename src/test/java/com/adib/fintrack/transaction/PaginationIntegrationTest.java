package com.adib.fintrack.transaction;

import com.adib.fintrack.entity.CategoryEntity;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.support.PostgresTestBase;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import javax.sql.DataSource;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaginationIntegrationTest extends PostgresTestBase {

    private static final List<String> EXCEL_HEADER = List.of("SL", "Name", "Category", "Amount (BDT)", "Date");

    private record SeededRow(long id, String name, String amount, LocalDate date) {
    }

    @Autowired
    private DataSource dataSource;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private ProfileEntity user;
    private String token;

    @BeforeEach
    void createUserAndToken() {
        user = createUser("pages");
        token = tokenFor(user);
    }

    // ------------------------------------------------------------------- paging

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void sameDateRows_areNeverRepeatedOrSkippedAcrossPages(String type) throws Exception {
        CategoryEntity category = createCategory(user, "Daily", type);
        LocalDate today = LocalDate.now();
        List<Long> seeded = new ArrayList<>();
        for (int i = 1; i <= 45; i++) {
            seeded.add(seedTransaction(type, user, category, "same-day-" + i, "5.00", today));
        }

        List<Long> seen = new ArrayList<>();
        for (int page = 0; page < 5; page++) {
            ResultActions result = doGet(listPath(type) + "?page=" + page + "&size=10", token)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page").value(page))
                    .andExpect(jsonPath("$.size").value(10))
                    .andExpect(jsonPath("$.totalElements").value(45))
                    .andExpect(jsonPath("$.totalPages").value(5));
            seen.addAll(jsonLongs(result, "$.content[*].id"));
        }

        assertEquals(45, new HashSet<>(seen).size(), "A row was repeated on another page");

        // Same date for every row, so the id decides: the highest id comes first
        List<Long> newestFirst = new ArrayList<>(seeded);
        Collections.reverse(newestFirst);
        assertEquals(newestFirst, seen);

        doGet(listPath(type) + "?page=5&size=10", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(45));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void filter_ordersRowsThatTieOnTheSortField_byId(String type) throws Exception {
        CategoryEntity category = createCategory(user, "Ties", type);
        LocalDate day = LocalDate.of(2026, 3, 15);
        List<Long> seeded = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            seeded.add(seedTransaction(type, user, category, "same", "10.00", day));
        }

        for (String field : List.of("date", "amount", "name")) {
            for (String order : List.of("asc", "desc")) {
                List<Long> seen = new ArrayList<>();
                for (int page = 0; page < 5; page++) {
                    ResultActions result = doPost("/filter", filterJson(type, "", day, day, field, order, page, 7), token)
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.totalElements").value(30));
                    seen.addAll(jsonLongs(result, "$.content[*].id"));
                }

                List<Long> expected = new ArrayList<>(seeded);
                if ("desc".equals(order)) {
                    Collections.reverse(expected);
                }
                assertEquals(expected, seen, "Sort " + field + " " + order);
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void filter_sortsNamesWithoutCaringAboutCase(String type) throws Exception {
        CategoryEntity category = createCategory(user, "Names", type);
        LocalDate day = LocalDate.of(2026, 3, 16);
        for (String name : List.of("banana", "Apple", "Date", "cherry")) {
            seedTransaction(type, user, category, name, "1.00", day);
        }

        ResultActions ascending = doPost("/filter", filterJson(type, "", day, day, "name", "asc", null, null), token)
                .andExpect(status().isOk());
        assertEquals(List.of("Apple", "banana", "cherry", "Date"), jsonStrings(ascending, "$.content[*].name"));

        ResultActions descending = doPost("/filter", filterJson(type, "", day, day, "name", "desc", null, null), token)
                .andExpect(status().isOk());
        assertEquals(List.of("Date", "cherry", "banana", "Apple"), jsonStrings(descending, "$.content[*].name"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void keyword_treatsPercentUnderscoreAndBangAsPlainText(String type) throws Exception {
        CategoryEntity category = createCategory(user, "Search", type);
        LocalDate day = LocalDate.of(2026, 4, 10);
        String[] names = {"50% off", "50 off", "a_b", "axb", "100%", "wow!", "wow", "Mixed Case Name"};
        for (int i = 0; i < names.length; i++) {
            seedTransaction(type, user, category, names[i], ((i + 1) * 10) + ".00", day);
        }

        // keyword -> matching names, in alphabetical order
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("50%", List.of("50% off"));
        expected.put("%", List.of("100%", "50% off"));
        expected.put("a_b", List.of("a_b"));
        expected.put("_", List.of("a_b"));
        expected.put("wow!", List.of("wow!"));
        expected.put("!", List.of("wow!"));
        expected.put("WOW", List.of("wow", "wow!"));
        expected.put("mixed case", List.of("Mixed Case Name"));
        expected.put("nothing-like-this", List.of());

        for (Map.Entry<String, List<String>> entry : expected.entrySet()) {
            String keyword = entry.getKey();
            String filter = filterJson(type, keyword, day, day, "name", "asc", null, null);

            ResultActions paged = doPost("/filter", filter, token)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(entry.getValue().size()));
            assertEquals(entry.getValue(), sorted(jsonStrings(paged, "$.content[*].name")), "/filter with '" + keyword + "'");

            ResultActions range = doPost("/filter/range", filter, token)
                    .andExpect(status().isOk());
            assertEquals(entry.getValue(), sorted(jsonStrings(range, "$[*].name")), "/filter/range with '" + keyword + "'");
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void filter_totalsCoverEveryMatchingRow_notJustTheCurrentPage(String type) throws Exception {
        CategoryEntity category = createCategory(user, "Totals", type);
        ProfileEntity stranger = createUser("stranger");
        CategoryEntity strangerCategory = createCategory(stranger, "Totals", type);
        LocalDate may = LocalDate.of(2026, 5, 10);

        for (int i = 1; i <= 25; i++) {
            seedTransaction(type, user, category, "spend-" + i, i + ".00", may);
        }
        // Not counted: outside the date range, another name, and somebody else's rows
        seedTransaction(type, user, category, "spend-june", "1000.00", LocalDate.of(2026, 6, 10));
        seedTransaction(type, user, category, "other-name", "1000.00", may);
        for (int i = 0; i < 3; i++) {
            seedTransaction(type, stranger, strangerCategory, "spend-stranger", "1000.00", may);
        }

        LocalDate start = LocalDate.of(2026, 5, 1);
        LocalDate end = LocalDate.of(2026, 5, 31);

        ResultActions secondPage = doPost("/filter", filterJson(type, "spend", start, end, "amount", "asc", 1, 10), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(10)))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(25))
                .andExpect(jsonPath("$.totalPages").value(3));
        assertEquals(0, new BigDecimal("325.00").compareTo(jsonDecimal(secondPage, "$.totalAmount")));
        // Amounts 1..25 sorted ascending: the second page starts at 11
        assertEquals(0, new BigDecimal("11").compareTo(jsonDecimal(secondPage, "$.content[0].amount")));

        doPost("/filter", filterJson(type, "spend", start, end, "amount", "asc", 2, 10), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(5)));

        ResultActions nothing = doPost("/filter", filterJson(type, "no-such-name", start, end, null, null, null, null), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
        assertEquals(0, BigDecimal.ZERO.compareTo(jsonDecimal(nothing, "$.totalAmount")));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void pageSize_isCappedAtOneHundredAndDefaultsToTwenty(String type) throws Exception {
        CategoryEntity category = createCategory(user, "Many", type);
        LocalDate today = LocalDate.now();
        for (int i = 0; i < 120; i++) {
            seedTransaction(type, user, category, "row-" + i, "1.00", today);
        }

        doGet(listPath(type) + "?size=500", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.content", hasSize(100)))
                .andExpect(jsonPath("$.totalElements").value(120))
                .andExpect(jsonPath("$.totalPages").value(2));

        doGet(listPath(type), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.content", hasSize(20)));

        doPost("/filter", filterJson(type, "", today.minusDays(1), today, null, null, 0, 500), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.content", hasSize(100)))
                .andExpect(jsonPath("$.totalElements").value(120));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void invalidPageParameters_areRejected(String type) throws Exception {
        doGet(listPath(type) + "?page=-1", token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Page must be 0 or greater"));
        doGet(listPath(type) + "?size=0", token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Size must be at least 1"));
        doGet(listPath(type) + "?size=-5", token)
                .andExpect(status().isBadRequest());
        doGet(listPath(type) + "?page=abc", token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'page'"));

        doPost("/filter", filterJson(type, "", null, null, null, null, -1, 10), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Page must be 0 or greater"));
        doPost("/filter", filterJson(type, "", null, null, null, null, 0, 0), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Size must be at least 1"));
    }

    // ------------------------------------------------------------- /filter/range

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void filterRange_acceptsSixtyTwoDaysAndRejectsMore(String type) throws Exception {
        LocalDate start = LocalDate.of(2026, 1, 1);

        doPost("/filter/range", filterJson(type, "", start, start.plusDays(62), null, null, null, null), token)
                .andExpect(status().isOk());

        doPost("/filter/range", filterJson(type, "", start, start.plusDays(63), null, null, null, null), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Date range cannot be longer than 62 days"));

        doPost("/filter/range", filterJson(type, "", null, start, null, null, null, null), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Start date and end date are required"));
        doPost("/filter/range", filterJson(type, "", start, null, null, null, null, null), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Start date and end date are required"));

        doPost("/filter/range", filterJson(type, "", start.plusDays(5), start, null, null, null, null), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Start date cannot be after end date"));
        doPost("/filter", filterJson(type, "", start.plusDays(5), start, null, null, null, null), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Start date cannot be after end date"));

        doPost("/filter/range", filterJson("bogus", "", start, start.plusDays(1), null, null, null, null), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid type. Must be 'income' or 'expense'"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void filterRange_includesBothEndDays_andSortsAsRequested(String type) throws Exception {
        CategoryEntity category = createCategory(user, "Range", type);
        LocalDate start = LocalDate.of(2026, 7, 10);
        LocalDate end = LocalDate.of(2026, 7, 20);

        seedTransaction(type, user, category, "before", "1.00", start.minusDays(1));
        seedTransaction(type, user, category, "first", "30.00", start);
        seedTransaction(type, user, category, "middle", "10.00", LocalDate.of(2026, 7, 15));
        seedTransaction(type, user, category, "last", "20.00", end);
        seedTransaction(type, user, category, "after", "1.00", end.plusDays(1));

        assertEquals(List.of("middle", "last", "first"), rangeNames(type, start, end, "amount", "asc"));
        assertEquals(List.of("first", "last", "middle"), rangeNames(type, start, end, "amount", "desc"));
        assertEquals(List.of("first", "middle", "last"), rangeNames(type, start, end, "date", "asc"));
        // A sort field that is not on the whitelist falls back to the date
        assertEquals(List.of("first", "middle", "last"), rangeNames(type, start, end, "password", "asc"));
    }

    // ------------------------------------------------------------------- indexes

    @Test
    void migrationV2_replacesThePlainDateIndexesWithDateAndIdIndexes() throws Exception {
        Map<String, String> incomes = indexDefinitions("tbl_incomes");
        assertTrue(incomes.containsKey("idx_incomes_profile_date_id"));
        assertTrue(incomes.get("idx_incomes_profile_date_id").contains("(profile_id, date, id)"));
        assertFalse(incomes.containsKey("idx_incomes_profile_date"));

        Map<String, String> expenses = indexDefinitions("tbl_expenses");
        assertTrue(expenses.containsKey("idx_expenses_profile_date_id"));
        assertTrue(expenses.get("idx_expenses_profile_date_id").contains("(profile_id, date, id)"));
        assertFalse(expenses.containsKey("idx_expenses_profile_date"));
    }

    // --------------------------------------------------------------- query count

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void listRequests_runTheSameFewQueries_whateverTheNumberOfRows(String type) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);

        seedSpread(type, user, "small", 3, 3);
        ProfileEntity big = createUser("big");
        String bigToken = tokenFor(big);
        seedSpread(type, big, "big", 10, 30);

        String listUrl = listPath(type) + "?size=50";
        String filter = filterJson(type, "", LocalDate.now().minusDays(1), LocalDate.now(), "date", "desc", 0, 50);

        statistics.clear();
        doGet(listUrl, token).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        long smallList = statistics.getPrepareStatementCount();

        statistics.clear();
        doGet(listUrl, bigToken).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(30));
        long bigList = statistics.getPrepareStatementCount();

        statistics.clear();
        doPost("/filter", filter, token).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        long smallFilter = statistics.getPrepareStatementCount();

        statistics.clear();
        doPost("/filter", filter, bigToken).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(30));
        long bigFilter = statistics.getPrepareStatementCount();

        // Ten times the rows and categories must not mean more queries (no N+1)
        assertEquals(smallList, bigList, "GET list ran a query per row");
        assertEquals(smallFilter, bigFilter, "POST /filter ran a query per row");

        // Expected: 3-4 for the list (JWT filter profile lookup, current profile, page, count when needed)
        // and 4-5 for the filter (the same plus the sum). The bound only catches a runaway.
        assertTrue(bigList <= 6, "GET list ran " + bigList + " statements");
        assertTrue(bigFilter <= 6, "POST /filter ran " + bigFilter + " statements");
    }

    // ------------------------------------------------------------- excel and email

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void excelAndEmailReport_listOnlyTheCurrentMonthOfTheCaller(String type) throws Exception {
        LocalDate today = LocalDate.now();
        LocalDate monthStart = today.withDayOfMonth(1);
        CategoryEntity category = createCategory(user, "Report", type);
        ProfileEntity stranger = createUser("stranger");
        CategoryEntity strangerCategory = createCategory(stranger, "Report", type);

        List<SeededRow> inMonth = new ArrayList<>();
        inMonth.add(seedRow(type, category, "report-1", "10.00", today));
        inMonth.add(seedRow(type, category, "report-2", "20.00", monthStart));
        inMonth.add(seedRow(type, category, "report-3", "30.00", today));

        // Previous month, next month and somebody else's row stay out
        seedTransaction(type, user, category, "last-month", "99.00", monthStart.minusDays(1));
        seedTransaction(type, user, category, "next-month", "99.00", monthStart.plusMonths(1));
        seedTransaction(type, stranger, strangerCategory, "strangers", "99.00", today);

        // Oldest date first, then the lowest id (on the 1st of a month all dates are equal)
        List<SeededRow> expected = new ArrayList<>(inMonth);
        expected.sort(Comparator.comparing(SeededRow::date).thenComparing(SeededRow::id));

        byte[] downloaded = doGet("/excel/download/" + type, token)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString(type + "_details.xlsx")))
                .andReturn().getResponse().getContentAsByteArray();
        assertWorkbook(downloaded, expected, "Report");

        ArgumentCaptor<byte[]> attachment = ArgumentCaptor.forClass(byte[].class);
        doGet("/email/" + type + "-excel", token).andExpect(status().isOk());
        verify(emailService).sendEmailWithAttachment(
                eq(user.getEmail()), anyString(), anyString(), attachment.capture(), eq(type + "_details.xlsx"));
        assertWorkbook(attachment.getValue(), expected, "Report");

        // A second report right away is refused and sends nothing
        doGet("/email/" + type + "-excel", token)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message", containsString("A report was sent a moment ago")));
        verify(emailService, times(1)).sendEmailWithAttachment(any(), any(), any(), any(), any());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCOME, EXPENSE})
    void emailReport_whenTheMailFails_freesTheCooldownSoTheUserCanRetry(String type) throws Exception {
        // First call fails, every later call works
        doThrow(new RuntimeException("mail service is down")).doNothing()
                .when(emailService).sendEmailWithAttachment(any(), any(), any(), any(), any());

        doGet("/email/" + type + "-excel", token).andExpect(status().isInternalServerError());
        doGet("/email/" + type + "-excel", token).andExpect(status().isOk());
    }

    // -------------------------------------------------------------------- helpers

    private SeededRow seedRow(String type, CategoryEntity category, String name, String amount, LocalDate date) {
        long id = seedTransaction(type, user, category, name, amount, date);
        return new SeededRow(id, name, amount, date);
    }

    // Several categories and rows spread over them, to expose a query per row or per category
    private void seedSpread(String type, ProfileEntity owner, String prefix, int categories, int rows) {
        List<CategoryEntity> created = new ArrayList<>();
        for (int i = 0; i < categories; i++) {
            created.add(createCategory(owner, prefix + "-cat-" + i, type));
        }
        LocalDate today = LocalDate.now();
        for (int i = 0; i < rows; i++) {
            seedTransaction(type, owner, created.get(i % categories), prefix + "-row-" + i, "5.00", today);
        }
    }

    private List<String> rangeNames(String type, LocalDate start, LocalDate end, String sortField, String sortOrder)
            throws Exception {
        ResultActions result = doPost("/filter/range", filterJson(type, "", start, end, sortField, sortOrder, null, null), token)
                .andExpect(status().isOk());
        return jsonStrings(result, "$[*].name");
    }

    private static List<String> sorted(List<String> values) {
        return values.stream().sorted().toList();
    }

    private void assertWorkbook(byte[] file, List<SeededRow> expected, String categoryName) throws IOException {
        List<List<String>> rows = readExcel(file);

        assertEquals(EXCEL_HEADER, rows.get(0));
        assertEquals(expected.size() + 1, rows.size(), "Wrong number of rows in the workbook");

        for (int i = 0; i < expected.size(); i++) {
            SeededRow row = expected.get(i);
            List<String> cells = rows.get(i + 1);
            assertEquals(String.valueOf(i + 1), cells.get(0));
            assertEquals(row.name(), cells.get(1));
            assertEquals(categoryName, cells.get(2));
            assertEquals(0, new BigDecimal(row.amount()).compareTo(new BigDecimal(cells.get(3))));
            assertEquals(row.date().toString(), cells.get(4));
        }
    }

    // index name -> its definition, for one table
    private Map<String, String> indexDefinitions(String table) throws SQLException {
        Map<String, String> indexes = new HashMap<>();
        String sql = "select indexname, indexdef from pg_indexes where schemaname = current_schema() and tablename = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    indexes.put(rows.getString(1), rows.getString(2));
                }
            }
        }
        return indexes;
    }
}