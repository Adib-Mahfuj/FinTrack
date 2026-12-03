package com.adib.fintrack.service;

import com.adib.fintrack.dto.CategoryExportRow;
import com.adib.fintrack.dto.TransactionExportRow;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.entity.UserSettingsEntity;
import com.adib.fintrack.repository.CategoryRepository;
import com.adib.fintrack.repository.ExpenseRepository;
import com.adib.fintrack.repository.IncomeRepository;
import com.adib.fintrack.repository.UserSettingsRepository;
import com.adib.fintrack.security.AuthRateLimits;
import com.adib.fintrack.util.CsvWriter;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds the "download my data" ZIP: one JSON file with everything and a CSV file each for incomes and expenses.
 * Rows are read in batches of {@link #BATCH_SIZE} as plain records, and the ZIP is compressed while it is written,
 * so memory use stays small even for large accounts. Only an explicit list of fields is exported:
 * password hash and tokens can never end up in the file.
 */
@Service
public class DataExportService {

    static final int BATCH_SIZE = 1_000;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    // Makes Excel read the CSV as UTF-8 (needed for Bangla and emoji)
    private static final String BOM = "\uFEFF";

    private final CategoryRepository categoryRepository;
    private final IncomeRepository incomeRepository;
    private final ExpenseRepository expenseRepository;
    private final UserSettingsRepository userSettingsRepository;
    private final AuthRateLimits rateLimits;
    private final TransactionTemplate snapshotTransaction;

    public DataExportService(CategoryRepository categoryRepository,
                             IncomeRepository incomeRepository,
                             ExpenseRepository expenseRepository,
                             UserSettingsRepository userSettingsRepository,
                             AuthRateLimits rateLimits,
                             PlatformTransactionManager transactionManager) {
        this.categoryRepository = categoryRepository;
        this.incomeRepository = incomeRepository;
        this.expenseRepository = expenseRepository;
        this.userSettingsRepository = userSettingsRepository;
        this.rateLimits = rateLimits;

        // One consistent snapshot for the whole export, even if the user adds data meanwhile
        this.snapshotTransaction = new TransactionTemplate(transactionManager);
        this.snapshotTransaction.setReadOnly(true);
        this.snapshotTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    public byte[] export(ProfileEntity profile) {
        rateLimits.checkExport(profile.getEmail().trim().toLowerCase(Locale.ROOT));
        return snapshotTransaction.execute(status -> buildZip(profile));
    }

    private byte[] buildZip(ProfileEntity profile) {
        final long profileId = profile.getId();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            // Only flushed, never closed: closing it would close the ZIP stream
            Writer writer = new OutputStreamWriter(zip, StandardCharsets.UTF_8);

            zip.putNextEntry(new ZipEntry("fintrack-data.json"));
            writeJson(writer, profile, profileId);
            writer.flush();
            zip.closeEntry();

            zip.putNextEntry(new ZipEntry("incomes.csv"));
            writeTransactionsCsv(writer, afterId ->
                    incomeRepository.findExportRows(profileId, afterId, PageRequest.ofSize(BATCH_SIZE)));
            writer.flush();
            zip.closeEntry();

            zip.putNextEntry(new ZipEntry("expenses.csv"));
            writeTransactionsCsv(writer, afterId ->
                    expenseRepository.findExportRows(profileId, afterId, PageRequest.ofSize(BATCH_SIZE)));
            writer.flush();
            zip.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException("Data export failed", e);
        }
        return bytes.toByteArray();
    }

    // ------------------------------------------------------------------ JSON

    private void writeJson(Writer out, ProfileEntity profile, long profileId) throws IOException {
        out.write("{\"exportVersion\":1,\"exportedAt\":");
        out.write(MAPPER.writeValueAsString(LocalDateTime.now().toString()));

        out.write(",\"profile\":");
        out.write(MAPPER.writeValueAsString(profileMap(profile)));

        // null until the user saves settings for the first time
        out.write(",\"settings\":");
        UserSettingsEntity settings = userSettingsRepository.findById(profileId).orElse(null);
        out.write(settings == null ? "null" : MAPPER.writeValueAsString(settingsMap(settings)));

        out.write(",\"categories\":[");
        writeJsonArray(out,
                afterId -> categoryRepository.findExportRows(profileId, afterId, PageRequest.ofSize(BATCH_SIZE)),
                CategoryExportRow::id,
                DataExportService::categoryMap);

        out.write("],\"incomes\":[");
        writeJsonArray(out,
                afterId -> incomeRepository.findExportRows(profileId, afterId, PageRequest.ofSize(BATCH_SIZE)),
                TransactionExportRow::id,
                DataExportService::transactionMap);

        out.write("],\"expenses\":[");
        writeJsonArray(out,
                afterId -> expenseRepository.findExportRows(profileId, afterId, PageRequest.ofSize(BATCH_SIZE)),
                TransactionExportRow::id,
                DataExportService::transactionMap);

        out.write("]}");
    }

    private <T> void writeJsonArray(Writer out,
                                    BatchReader<T> reader,
                                    ToLongFunction<T> idOf,
                                    Function<T, Map<String, Object>> toMap) throws IOException {
        boolean[] first = {true};
        forEachRow(reader, idOf, row -> {
            if (!first[0]) out.write(',');
            out.write(MAPPER.writeValueAsString(toMap.apply(row)));
            first[0] = false;
        });
    }

    private static Map<String, Object> profileMap(ProfileEntity profile) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("fullName", profile.getFullName());
        map.put("email", profile.getEmail());
        map.put("profileImageUrl", profile.getProfileImageUrl());
        map.put("createdAt", text(profile.getCreatedAt()));
        map.put("updatedAt", text(profile.getUpdatedAt()));
        map.put("termsAcceptedAt", text(profile.getTermsAcceptedAt()));
        map.put("termsVersion", profile.getTermsVersion());
        return map;
    }

    private static Map<String, Object> settingsMap(UserSettingsEntity settings) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("currencyCode", settings.getCurrencyCode());
        map.put("currencyDisplay", settings.getCurrencyDisplay());
        map.put("numberFormat", settings.getNumberFormat());
        map.put("weekStart", settings.getWeekStart());
        return map;
    }

    private static Map<String, Object> categoryMap(CategoryExportRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("name", row.name());
        map.put("type", row.type());
        map.put("icon", row.icon());
        map.put("createdAt", text(row.createdAt()));
        return map;
    }

    private static Map<String, Object> transactionMap(TransactionExportRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("name", row.name());
        map.put("icon", row.icon());
        map.put("category", row.categoryName());
        map.put("amount", row.amount());
        map.put("date", text(row.date()));
        map.put("createdAt", text(row.createdAt()));
        return map;
    }

    // ------------------------------------------------------------------- CSV

    private void writeTransactionsCsv(Writer out, BatchReader<TransactionExportRow> reader) throws IOException {
        out.write(BOM);
        CsvWriter csv = new CsvWriter(out);
        csv.writeRow("id", "date", "name", "category", "amount", "icon", "created_at");

        forEachRow(reader, TransactionExportRow::id, row -> csv.writeRow(
                String.valueOf(row.id()),
                text(row.date()),
                CsvWriter.safeText(row.name()),
                CsvWriter.safeText(row.categoryName()),
                row.amount() == null ? "" : row.amount().toPlainString(),
                CsvWriter.safeText(row.icon()),
                text(row.createdAt())));
    }

    // ----------------------------------------------------------------- paging

    @FunctionalInterface
    private interface BatchReader<T> {
        List<T> read(long afterId);
    }

    @FunctionalInterface
    private interface RowWriter<T> {
        void write(T row) throws IOException;
    }

    // Keyset paging: every batch continues after the last id of the previous one, so no row is skipped or repeated
    private <T> void forEachRow(BatchReader<T> reader, ToLongFunction<T> idOf, RowWriter<T> writer) throws IOException {
        long afterId = 0;
        while (true) {
            List<T> batch = reader.read(afterId);
            for (T row : batch) {
                writer.write(row);
            }
            if (batch.size() < BATCH_SIZE) return;
            afterId = idOf.applyAsLong(batch.get(batch.size() - 1));
        }
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }
}