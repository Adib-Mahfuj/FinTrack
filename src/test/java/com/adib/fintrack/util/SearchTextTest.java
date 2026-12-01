package com.adib.fintrack.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SearchTextTest {

    @Test
    void blankKeywordMatchesEverything() {
        assertEquals("%%", SearchText.containsPattern(null));
        assertEquals("%%", SearchText.containsPattern("   "));
    }

    @Test
    void trimsAndLowerCases() {
        assertEquals("%rent%", SearchText.containsPattern("  RENT "));
    }

    @Test
    void wildcardsAreMatchedLiterally() {
        assertEquals("%50!%%", SearchText.containsPattern("50%"));
        assertEquals("%a!_b%", SearchText.containsPattern("a_b"));
    }

    @Test
    void escapeCharacterIsEscapedFirst() {
        assertEquals("%wow!!%", SearchText.containsPattern("wow!"));
        assertEquals("%!!!%%", SearchText.containsPattern("!%"));
    }
}