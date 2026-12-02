package com.adib.fintrack.util;

import java.io.IOException;
import java.io.Writer;

/**
 * Minimal CSV writer (RFC 4180 quoting, CRLF line ends).
 * Text typed by users must go through {@link #safeText(String)} so a spreadsheet never runs it as a formula.
 */
public final class CsvWriter {

    private static final String LINE_END = "\r\n";

    private final Writer out;

    public CsvWriter(Writer out) {
        this.out = out;
    }

    public void writeRow(String... cells) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) line.append(',');
            line.append(quote(cells[i]));
        }
        line.append(LINE_END);
        out.write(line.toString());
    }

    // A leading = + - @ (or tab / carriage return) is read as a formula by Excel and Sheets, so it gets a ' in front
    public static String safeText(String value) {
        if (value == null || value.isEmpty()) return "";

        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + value;
        }
        return value;
    }

    // Cells with a comma, quote or line break are wrapped in quotes, and inner quotes are doubled
    static String quote(String cell) {
        if (cell == null) return "";

        boolean needsQuotes = cell.indexOf(',') >= 0 || cell.indexOf('"') >= 0
                || cell.indexOf('\n') >= 0 || cell.indexOf('\r') >= 0;
        if (!needsQuotes) return cell;

        return "\"" + cell.replace("\"", "\"\"") + "\"";
    }
}