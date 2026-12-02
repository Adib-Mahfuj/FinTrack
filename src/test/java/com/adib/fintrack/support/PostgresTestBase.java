package com.adib.fintrack.support;

import com.adib.fintrack.entity.CategoryEntity;
import com.adib.fintrack.entity.ExpenseEntity;
import com.adib.fintrack.entity.IncomeEntity;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.repository.CategoryRepository;
import com.adib.fintrack.repository.ExpenseRepository;
import com.adib.fintrack.repository.IncomeRepository;
import com.adib.fintrack.repository.ProfileRepository;
import com.adib.fintrack.service.EmailService;
import com.adib.fintrack.util.JwtUtil;
import com.jayway.jsonpath.JsonPath;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Base class of the integration tests: one PostgreSQL container and one Spring context are shared
 * by every subclass, Flyway builds the real schema, and the email service is a mock.
 * Tests do not clean the database: each test creates its own users, and every query is scoped to a user.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class PostgresTestBase {

    public static final String INCOME = "income";
    public static final String EXPENSE = "expense";
    public static final String PASSWORD = "Passw0rd!test";

    protected static final String CLIENT_IP_HEADER = "X-Test-Client-Ip";

    private static final PostgreSQLContainer POSTGRES;
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);
    private static String passwordHash;

    static {
        // Same zone as FintrackApplication.main(), so "today" and month boundaries match production
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Dhaka"));

        // Same major version as docker-compose.yml; stopped by Testcontainers when the JVM ends
        POSTGRES = new PostgreSQLContainer("postgres:17");
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    /**
     * JUnit creates a new instance for every test method, so each test gets its own client IP and
     * sends it with all of its requests. Rate-limit counters (keyed by IP) never leak between tests.
     */
    protected final String ip = nextIp();

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ProfileRepository profileRepository;

    @Autowired
    protected CategoryRepository categoryRepository;

    @Autowired
    protected IncomeRepository incomeRepository;

    @Autowired
    protected ExpenseRepository expenseRepository;

    @Autowired
    protected JwtUtil jwtUtil;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    // No real mail is ever sent; tests verify the calls instead
    @MockitoBean
    protected EmailService emailService;

    // ---------------------------------------------------------------- requests

    protected ResultActions call(HttpMethod method, String path, String body, String token) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path)
                .header(CLIENT_IP_HEADER, ip);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request);
    }

    protected ResultActions doGet(String path, String token) throws Exception {
        return call(HttpMethod.GET, path, null, token);
    }

    protected ResultActions doPost(String path, String body, String token) throws Exception {
        return call(HttpMethod.POST, path, body, token);
    }

    protected ResultActions doPut(String path, String body, String token) throws Exception {
        return call(HttpMethod.PUT, path, body, token);
    }

    protected ResultActions doDelete(String path, String token) throws Exception {
        return call(HttpMethod.DELETE, path, null, token);
    }

    // -------------------------------------------------------------------- json

    protected static String bodyOf(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    protected static <T> T jsonValue(ResultActions result, String path) throws Exception {
        return JsonPath.read(bodyOf(result), path);
    }

    protected static long jsonLong(ResultActions result, String path) throws Exception {
        Number value = JsonPath.read(bodyOf(result), path);
        return value.longValue();
    }

    // JSON numbers come back as Integer or Long, so ids are normalised to Long
    protected static List<Long> jsonLongs(ResultActions result, String path) throws Exception {
        List<Number> values = JsonPath.read(bodyOf(result), path);
        return values.stream().map(Number::longValue).toList();
    }

    protected static List<String> jsonStrings(ResultActions result, String path) throws Exception {
        List<String> values = JsonPath.read(bodyOf(result), path);
        return new ArrayList<>(values);
    }

    protected static BigDecimal jsonDecimal(ResultActions result, String path) throws Exception {
        Object value = JsonPath.read(bodyOf(result), path);
        return new BigDecimal(String.valueOf(value));
    }

    // ----------------------------------------------------------------- request bodies

    // Only the fields that are not null are sent
    protected static String filterJson(String type, String keyword, LocalDate startDate, LocalDate endDate,
                                       String sortField, String sortOrder, Integer page, Integer size) {
        List<String> fields = new ArrayList<>();
        fields.add("\"type\":\"" + type + "\"");
        if (keyword != null) fields.add("\"keyword\":\"" + keyword + "\"");
        if (startDate != null) fields.add("\"startDate\":\"" + startDate + "\"");
        if (endDate != null) fields.add("\"endDate\":\"" + endDate + "\"");
        if (sortField != null) fields.add("\"sortField\":\"" + sortField + "\"");
        if (sortOrder != null) fields.add("\"sortOrder\":\"" + sortOrder + "\"");
        if (page != null) fields.add("\"page\":" + page);
        if (size != null) fields.add("\"size\":" + size);
        return "{" + String.join(",", fields) + "}";
    }

    protected static String transactionJson(String name, String amount, LocalDate date, long categoryId) {
        return "{\"name\":\"" + name + "\",\"amount\":" + amount + ",\"date\":\"" + date
                + "\",\"categoryId\":" + categoryId + "}";
    }

    protected static String listPath(String type) {
        return "/" + type + "s";
    }

    // ------------------------------------------------------------------- test data

    protected String uniqueEmail(String prefix) {
        return prefix.toLowerCase(Locale.ROOT) + "-" + UUID.randomUUID().toString().substring(0, 8) + "@fintrack.test";
    }

    // An activated user whose password is PASSWORD
    protected ProfileEntity createUser(String prefix) {
        return saveUser(prefix, true);
    }

    protected ProfileEntity createInactiveUser(String prefix) {
        return saveUser(prefix, false);
    }

    protected String tokenFor(ProfileEntity user) {
        return jwtUtil.generateToken(user.getEmail());
    }

    protected CategoryEntity createCategory(ProfileEntity owner, String name, String type) {
        return categoryRepository.save(CategoryEntity.builder()
                .name(name)
                .type(type)
                .icon("tag")
                .profile(owner)
                .build());
    }

    // Saves one income or expense directly (the API rejects nothing here, and seeding stays fast)
    protected long seedTransaction(String type, ProfileEntity owner, CategoryEntity category,
                                   String name, String amount, LocalDate date) {
        BigDecimal value = new BigDecimal(amount);
        if (INCOME.equals(type)) {
            return incomeRepository.save(IncomeEntity.builder()
                    .name(name).amount(value).date(date).category(category).profile(owner).build()).getId();
        }
        return expenseRepository.save(ExpenseEntity.builder()
                .name(name).amount(value).date(date).category(category).profile(owner).build()).getId();
    }

    protected boolean transactionExists(String type, long id) {
        return INCOME.equals(type) ? incomeRepository.existsById(id) : expenseRepository.existsById(id);
    }

    // ----------------------------------------------------------------------- excel

    // Every row of the first sheet (header included) as 5 display strings
    protected static List<List<String>> readExcel(byte[] file) throws IOException {
        DataFormatter formatter = new DataFormatter();
        List<List<String>> rows = new ArrayList<>();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(file))) {
            Sheet sheet = workbook.getSheetAt(0);
            for (int rowIndex = 0; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
                Row row = sheet.getRow(rowIndex);
                List<String> cells = new ArrayList<>();
                for (int column = 0; column < 5; column++) {
                    boolean missing = row == null || row.getCell(column) == null;
                    cells.add(missing ? "" : formatter.formatCellValue(row.getCell(column)));
                }
                rows.add(cells);
            }
        }
        return rows;
    }

    // ---------------------------------------------------------------------- private

    private ProfileEntity saveUser(String prefix, boolean active) {
        return profileRepository.save(ProfileEntity.builder()
                .fullName("Test " + prefix)
                .email(uniqueEmail(prefix))
                .password(passwordHash())
                .isActive(active)
                .build());
    }

    // BCrypt is slow on purpose, so it runs once and every test user shares the hash
    private String passwordHash() {
        if (passwordHash == null) {
            passwordHash = passwordEncoder.encode(PASSWORD);
        }
        return passwordHash;
    }

    private static String nextIp() {
        int n = NEXT_IP.getAndIncrement();
        return "10." + ((n >> 16) & 255) + "." + ((n >> 8) & 255) + "." + (n & 255);
    }
}