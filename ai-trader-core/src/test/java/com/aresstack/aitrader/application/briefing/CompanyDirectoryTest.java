package com.aresstack.aitrader.application.briefing;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanyDirectoryTest {
    private static List<String> lines() throws IOException {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(CompanyDirectory.class.getResourceAsStream("companies.tsv"), StandardCharsets.UTF_8))) {
            return in.lines().filter(line -> !line.startsWith("#")).toList();
        }
    }

    @Test void theShippedListIsWellFormed() throws IOException {
        List<String> wrong = new ArrayList<>();
        for (String line : lines()) {
            String[] parts = line.split("\t");
            boolean sentence = parts.length == 3 && parts[2].endsWith(".") && !Character.isLowerCase(parts[2].charAt(0)) && parts[2].length() <= 125;
            if (!sentence || !validIsin(parts[0])) wrong.add(line);
        }
        assertEquals(List.of(), wrong);
        assertEquals(lines().size(), CompanyDirectory.bundled().size(), "no company twice");
        assertTrue(CompanyDirectory.bundled().size() > 1800);
    }

    /** A share needs at least two others beside it before anything can be compared. */
    @Test void everyIndustryHasNeighbours() {
        CompanyDirectory directory = CompanyDirectory.bundled();
        for (String industry : directory.industries()) assertTrue(directory.members(industry).size() >= 3, industry);
        assertTrue(directory.industries().size() > 50);
    }

    @Test void largeCompaniesAreWhereOneLooksForThem() {
        CompanyDirectory directory = CompanyDirectory.bundled();
        assertEquals("Halbleiter", directory.industryOf("US67066G1040"));
        assertEquals("Halbleiter", directory.industryOf("DE0006231004"));
        assertEquals("Versicherungen", directory.industryOf("DE0008404005"));
        assertEquals("Software", directory.industryOf("DE0007164600"));
        assertEquals("Fluggesellschaften", directory.industryOf("DE0008232125"));
        assertTrue(directory.of("US0378331005").orElseThrow().portrait().contains("iPhone"));
        assertEquals("", directory.industryOf("XX0000000000"));
        assertEquals("", directory.industryOf(null));
    }

    @Test void readsALineWithAndWithoutASentenceAndSkipsRemarks() {
        CompanyDirectory directory = CompanyDirectory.parse(List.of("# Kopf", "", "xx000000000a\tMaschinenbau\tBaut Pumpen.", "XX000000000B\tMaschinenbau", "kaputt"));
        assertEquals(2, directory.size());
        assertEquals("Baut Pumpen.", directory.of("XX000000000A").orElseThrow().portrait());
        assertTrue(directory.of("XX000000000B").orElseThrow().portrait().isEmpty());
        assertEquals(List.of("XX000000000A", "XX000000000B"), directory.members("maschinenbau"));
        assertEquals(List.of(), directory.members(""));
    }

    @Test void twoListsTogetherKeepTheFirstEntry() {
        CompanyDirectory own = CompanyDirectory.parse(List.of("XX000000000A\tChemie\tMischt Farben."));
        CompanyDirectory both = own.and(CompanyDirectory.parse(List.of("XX000000000A\tBanken", "XX000000000B\tBanken")));
        assertEquals("Chemie", both.industryOf("XX000000000A"));
        assertEquals("Banken", both.industryOf("XX000000000B"));
        assertEquals(1, own.size());
        assertFalse(CompanyDirectory.none().of("XX000000000A").isPresent());
    }

    /** The check digit of an ISIN, so that a slip of the pen does not hide a company. */
    private static boolean validIsin(String isin) {
        if (!isin.matches("[A-Z]{2}[A-Z0-9]{9}[0-9]")) return false;
        StringBuilder digits = new StringBuilder();
        for (char sign : isin.toCharArray()) digits.append(Character.digit(sign, 36));
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(digits.length() - 1 - i) - '0';
            if (i % 2 == 1) digit *= 2;
            sum += digit / 10 + digit % 10;
        }
        return sum % 10 == 0;
    }
}
