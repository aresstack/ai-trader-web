package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Proposes the US ticker symbol of an instrument by its company name in the SEC's symbol list.
 * Only instruments with a US ISIN are looked up, only an unambiguous name counts, and the result
 * is marked as unconfirmed until the user accepts it.
 */
public final class SecSymbols implements SymbolLookup {
    private static final Set<String> NOISE = Set.of("inc", "incorporated", "corp", "corporation", "co", "company", "ltd",
            "limited", "plc", "the", "holdings", "holding", "group", "sa", "nv", "ag", "se", "lp", "llc", "trust", "new",
            "de", "registered", "shares", "shs", "class", "cl", "common", "stock", "com", "dl", "a", "b", "c", "o", "n",
            "on", "and");

    private final SecDirectory directory;

    SecSymbols(SecDirectory directory) {
        this.directory = directory;
    }

    @Override public SymbolMatch symbolOf(Instrument instrument) {
        if (instrument == null || !instrument.isin().toUpperCase(Locale.ROOT).startsWith("US")) {
            return SymbolMatch.none("Kein US-Wertpapier: kein Symbol bei der SEC gesucht");
        }
        String wanted = normalized(instrument.name());
        if (wanted.isEmpty()) return SymbolMatch.none("Name ohne unterscheidbare Bestandteile");
        List<SecDirectory.Company> hits = new ArrayList<>();
        try {
            for (SecDirectory.Company company : directory.all()) {
                if (normalized(company.title()).equals(wanted)) hits.add(company);
            }
        } catch (IllegalStateException failure) {
            return SymbolMatch.none(failure.getMessage());
        }
        long companies = hits.stream().map(SecDirectory.Company::cik).distinct().count();
        if (hits.size() == 1) {
            return new SymbolMatch(hits.get(0).ticker(), false, "über den Firmennamen bei der SEC gefunden, unbestätigt");
        }
        if (hits.isEmpty()) return SymbolMatch.none("Kein Unternehmen dieses Namens bei der SEC gefunden");
        return SymbolMatch.none(companies == 1 ? "Mehrere Aktiengattungen bei der SEC: Symbol bitte von Hand zuordnen"
                : "Name bei der SEC mehrdeutig: Symbol bitte von Hand zuordnen");
    }

    /** Lower case, without punctuation, legal forms and share descriptions such as "DL -,01". */
    static String normalized(String name) {
        if (name == null) return "";
        StringBuilder result = new StringBuilder();
        for (String word : name.toLowerCase(Locale.ROOT).replace("&", " and ").replaceAll("[^\\p{L}\\p{Nd}]+", " ").strip().split(" ")) {
            if (word.isEmpty() || NOISE.contains(word) || word.chars().allMatch(Character::isDigit)) continue;
            if (!result.isEmpty()) result.append(' ');
            result.append(word);
        }
        return result.toString();
    }
}
