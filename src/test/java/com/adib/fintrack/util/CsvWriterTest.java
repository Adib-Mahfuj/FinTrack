package com.adib.fintrack.util;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsvWriterTest {

    @Test
    void plainCellsAreWrittenAsIs_andRowsEndWithCrLf() throws IOException {
        StringWriter out = new StringWriter();
        new CsvWriter(out).writeRow("id", "name", "amount");

        assertEquals("id,name,amount\r\n", out.toString());
    }

    @Test
    void cellsWithCommasQuotesAndLineBreaksAreQuoted() {
        assertEquals("\"a,b\"", CsvWriter.quote("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", CsvWriter.quote("say \"hi\""));
        assertEquals("\"line1\nline2\"", CsvWriter.quote("line1\nline2"));
        assertEquals("", CsvWriter.quote(null));
    }

    @Test
    void safeText_defusesSpreadsheetFormulas() {
        assertEquals("'=1+1", CsvWriter.safeText("=1+1"));
        assertEquals("'+cmd", CsvWriter.safeText("+cmd"));
        assertEquals("'-5", CsvWriter.safeText("-5"));
        assertEquals("'@SUM(A1)", CsvWriter.safeText("@SUM(A1)"));

        assertEquals("Salary", CsvWriter.safeText("Salary"));
        assertEquals("a=b", CsvWriter.safeText("a=b"));
        assertEquals("", CsvWriter.safeText(null));
        assertEquals("", CsvWriter.safeText(""));
    }
}