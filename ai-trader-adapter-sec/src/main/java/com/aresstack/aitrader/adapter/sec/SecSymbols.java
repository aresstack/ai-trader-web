package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The US ticker symbol of an instrument: by its ISIN for the shares of the shipped list, which is exact and knows
 * companies with their seat abroad too, e.g. Accenture; otherwise proposed by the company name in the SEC's list. Only
 * instruments with a US ISIN are looked up by name, only an unambiguous name counts, and such a proposal is marked as
 * unconfirmed until the user accepts it.
 */
public final class SecSymbols implements SymbolLookup {
    /** A company found for a security. */
    record Found(SecDirectory.Company company, boolean certain) {
    }

    private final SecDirectory directory;
    private SecNames names;
    private boolean namesOfCurrentList;

    SecSymbols(SecDirectory directory) {
        this.directory = directory;
    }

    @Override public SymbolMatch symbolOf(Instrument instrument) {
        Optional<SecDirectory.Company> share = instrument == null ? Optional.empty() : directory.byIsin(instrument.isin());
        if (share.isPresent()) return new SymbolMatch(share.get().ticker(), true, "über die ISIN bei der SEC zugeordnet");
        if (instrument == null || !instrument.isin().toUpperCase(Locale.ROOT).startsWith("US")) {
            return SymbolMatch.none("Kein US-Wertpapier: kein Symbol bei der SEC gesucht");
        }
        if (SecNames.words(instrument.name(), false).isEmpty()) return SymbolMatch.none("Name ohne unterscheidbare Bestandteile");
        SecNames.Hit hit = names().find(instrument.name());
        if (hit.ciks().isEmpty()) return SymbolMatch.none("Kein Unternehmen dieses Namens bei der SEC gefunden");
        if (!hit.unique()) return SymbolMatch.none("Name bei der SEC mehrdeutig: Symbol bitte von Hand zuordnen");
        List<SecDirectory.Company> classes = shareClasses(hit.ciks().get(0));
        if (classes.size() != 1) return SymbolMatch.none("Mehrere Aktiengattungen bei der SEC: Symbol bitte von Hand zuordnen");
        return new SymbolMatch(classes.get(0).ticker(), false, "über den Firmennamen bei der SEC gefunden, unbestätigt");
    }

    /**
     * The company behind a security, whatever its share class. Found by its name it is not certain: "Merck" from
     * Darmstadt has the name of another company in New Jersey, so whoever uses it has to compare something else.
     */
    Optional<Found> company(String isin, String name) {
        Optional<SecDirectory.Company> share = directory.byIsin(isin);
        if (share.isPresent()) return Optional.of(new Found(share.get(), true));
        SecNames.Hit hit = names().find(name);
        if (!hit.unique()) return Optional.empty();
        return directory.all().stream().filter(company -> company.cik().equals(hit.ciks().get(0))).findFirst()
                .map(company -> new Found(company, false));
    }

    /** The ordinary shares among a company's tickers: preferred shares, warrants, units and notes are left out. */
    private List<SecDirectory.Company> shareClasses(String cik) {
        List<SecDirectory.Company> all = directory.all().stream().filter(company -> company.cik().equals(cik)).toList();
        return all.stream().filter(company -> all.stream().noneMatch(other -> other != company && derived(company.ticker(), other.ticker()))).toList();
    }

    /** "CMS-PC", "AIMDW" and "BHFAL" are other securities of the company that trades as "CMS", "AIMD" and "BHF". */
    private static boolean derived(String ticker, String base) {
        String one = SecDirectory.key(ticker);
        String two = SecDirectory.key(base);
        if (!one.startsWith(two) || one.equals(two)) return false;
        String rest = one.substring(two.length());
        return rest.startsWith("-P") || rest.startsWith("-W") || rest.startsWith("-U") || rest.startsWith("-R")
                || !rest.startsWith("-") && one.length() >= 5;
    }

    private synchronized SecNames names() {
        List<SecDirectory.Company> companies = directory.all();
        // Built again once the current list has replaced the shipped one.
        if (names == null || namesOfCurrentList != directory.live()) {
            names = new SecNames(companies);
            namesOfCurrentList = directory.live();
        }
        return names;
    }
}
