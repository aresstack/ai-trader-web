package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A company that only a foreign source has classified stands beside those of its kind. */
class IndustryNamesTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"Semiconductors|Halbleiter", "Semiconductor Equipment & Materials|Halbleiter", "Banks - Regional|Banken",
            "Furnishings, Fixtures & Appliances|Möbel und Hausgeräte", "Oil & Gas E&P|Öl und Gas", " software - application |Software"})
    void whatASourceCallsAnIndustryHasItsOwnName(String source, String own) {
        assertEquals(own, IndustryNames.of(source));
    }

    @Test void anOwnNameStaysAndSoDoTheWordsOfTheInventedCompanies() {
        assertEquals("Versorger", IndustryNames.of("Versorger"));
        assertEquals("Lebensmittel", IndustryNames.of("Nahrungsmittel"));
        assertEquals("Wohnungsbau", IndustryNames.of("Hausbau"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Exchange Traded Fund", "Closed-End Fund - Debt", "Shell Companies"})
    void aFundWorksInNoIndustryAndTheListSaysSo(String fund) {
        assertEquals("", IndustryNames.of(fund));
        assertTrue(IndustryNames.known(fund));
    }

    @Test void aNameNobodyKnowsStaysOpen() {
        assertEquals("", IndustryNames.of("Teleportation"));
        assertEquals("", IndustryNames.of(null));
        assertFalse(IndustryNames.known("Teleportation"));
    }

    /** An own name that is written differently somewhere would make companies vanish from their industry without a word. */
    @Test void everyLineLeadsToAnIndustryOfTheProgramAndNoNameStandsTwice() throws IOException {
        List<String> industries = CompanyDirectory.bundled().industries();
        Map<String, String> seen = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(IndustryNames.class.getResourceAsStream("industry-names.txt"), StandardCharsets.UTF_8))) {
            for (String line : reader.lines().filter(text -> !text.isBlank() && !text.startsWith("#")).toList()) {
                String own = line.substring(0, line.indexOf(':')).strip();
                if (!own.equals("-")) {
                    assertTrue(industries.contains(own), own + " is no industry of the program");
                    assertFalse(IndustryGroups.bundled().of(own).unknown(), own + " is in no group");
                    assertTrue(StockSectors.sectorOf(own).isPresent(), own + " has no sector");
                }
                for (String other : line.substring(line.indexOf(':') + 1).split("\\|")) {
                    assertEquals(null, seen.put(other.strip(), own), other.strip() + " stands twice");
                }
            }
        }
        assertTrue(seen.size() > 180, "only " + seen.size() + " names");
    }
}
