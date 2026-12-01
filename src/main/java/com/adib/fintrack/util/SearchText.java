package com.adib.fintrack.util;

import java.util.Locale;

/**
 * Turns a search keyword into a lower-case LIKE pattern that matches it literally.
 * Queries using it compare LOWER(column) and must declare ESCAPE '!'.
 */
public final class SearchText {

    private static final String ESCAPE = "!";

    private SearchText() {
    }

    // "50%" must match the text "50%", not "50" followed by anything
    public static String containsPattern(String keyword) {
        String text = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String escaped = text
                .replace(ESCAPE, ESCAPE + ESCAPE)
                .replace("%", ESCAPE + "%")
                .replace("_", ESCAPE + "_");
        return "%" + escaped + "%";
    }
}