package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Assigns a screener symbol to one of the broker instruments a search for it returned. An
 * assignment is only made on evidence that singles out one security: the symbol itself, the
 * membership in the index the screener is restricted to, or the company name. Anything else is
 * left to the user, with the candidates on offer.
 */
public final class SymbolMatcher {
    private SymbolMatcher() {
    }

    /**
     * @param link       the assignment; empty when the symbol is unknown or ambiguous
     * @param candidates stocks the user can choose from when there is no assignment
     */
    public record Match(Optional<SymbolLink> link, List<Instrument> candidates) {
        public Match {
            candidates = List.copyOf(candidates);
        }

        public boolean ambiguous() {
            return link.isEmpty() && candidates.size() > 1;
        }
    }

    /**
     * @param found    instruments the broker search returned for the row's symbol
     * @param universe ISINs of the index the screener is restricted to; empty when unknown
     */
    public static Match match(ScreenerRow row, List<Instrument> found, Set<String> universe) {
        List<Instrument> stocks = securities(found);
        String symbol = compact(row.symbol());
        List<Instrument> bySymbol = stocks.stream().filter(candidate -> compact(candidate.symbol()).equals(symbol)).toList();
        List<Instrument> pool = bySymbol.isEmpty() ? stocks : bySymbol;

        if (!universe.isEmpty()) {
            List<Instrument> members = pool.stream().filter(candidate -> universe.contains(candidate.isin().toUpperCase(Locale.ROOT))).toList();
            if (members.size() == 1) return linked(row, members.get(0), SymbolLink.Origin.INDEX);
            if (members.size() > 1) return new Match(Optional.empty(), members);
        }
        if (!row.company().isEmpty()) {
            List<Instrument> named = pool.stream().filter(candidate -> sameCompany(row.company(), candidate.name())).toList();
            if (named.size() == 1) return linked(row, named.get(0), SymbolLink.Origin.NAME);
            if (named.size() > 1) return new Match(Optional.empty(), named);
        }
        if (bySymbol.size() == 1) return linked(row, bySymbol.get(0), SymbolLink.Origin.SYMBOL);
        return new Match(Optional.empty(), pool);
    }

    public static SymbolLink link(ScreenerRow row, Instrument instrument, SymbolLink.Origin origin) {
        return new SymbolLink(row.listingKey(), instrument.id(), instrument.name(), instrument.isin(), instrument.wkn(), origin);
    }

    private static Match linked(ScreenerRow row, Instrument instrument, SymbolLink.Origin origin) {
        return new Match(Optional.of(link(row, instrument, origin)), List.of(instrument));
    }

    /** Shares only, one entry per security: the same ISIN under several ids counts once. */
    private static List<Instrument> securities(List<Instrument> found) {
        Map<String, Instrument> unique = new LinkedHashMap<>();
        for (Instrument candidate : found) {
            String type = candidate.type().toLowerCase(Locale.ROOT);
            boolean share = type.isEmpty() || type.contains("aktie") || type.contains("stock") || type.contains("share")
                    || type.contains("equity");
            if (!share) continue;
            unique.putIfAbsent(candidate.isin().isBlank() ? "id:" + candidate.id() : candidate.isin().toUpperCase(Locale.ROOT), candidate);
        }
        return new ArrayList<>(unique.values());
    }

    /** Share classes are written BRK-B, BRK.B or BRK/B depending on the source. */
    private static String compact(String symbol) {
        return symbol == null ? "" : symbol.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }

    /** The first distinctive word of the company name has to appear in the instrument name. */
    private static boolean sameCompany(String company, String instrumentName) {
        String name = instrumentName.toLowerCase(Locale.ROOT);
        for (String word : company.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (word.length() < 3 || word.equals("the")) continue;
            return name.contains(word);
        }
        return false;
    }
}
