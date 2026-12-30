package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.domain.Instrument;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Puts search hits into the order people expect. The provider names its hits without saying how well they fit;
 * here the one that is called what was typed comes first, then well-known ones, and hits that have nothing in
 * common with the text come last.
 */
final class InstrumentRanking {
    private static final int STEP = 10;
    /** A well-known instrument wins against an unknown one that fits one step better, not against two. */
    private static final int UNKNOWN = STEP + STEP / 2;

    /** One hit with everything that decides on its place. */
    private record Hit(Instrument instrument, SearchFit fit, int place, int rank, int position, int kind, boolean leads, int order) {
    }

    private static final Comparator<Hit> ORDER = Comparator.comparingInt(Hit::place)
            .thenComparing(Hit::fit)
            .thenComparing(Comparator.comparingInt(Hit::rank).reversed())
            .thenComparingInt(Hit::position)
            .thenComparingInt(Hit::kind)
            .thenComparing(hit -> !hit.leads())
            .thenComparingInt(Hit::order);

    private InstrumentRanking() {
    }

    /** The smaller, the further up. */
    static int place(SearchFit fit, boolean wellKnown) {
        if (fit.tier() == SearchFit.Tier.NUMBER) return 0;
        return fit.tier().ordinal() * STEP + (wellKnown ? 0 : UNKNOWN);
    }

    /** The same hits, best first; equally good ones keep the order of the provider. */
    static List<Instrument> order(SearchQuery query, List<Instrument> instruments, InstrumentDirectory directory) {
        List<Hit> hits = new ArrayList<>(instruments.size());
        for (Instrument instrument : instruments) hits.add(hit(query, instrument, directory, hits.size()));
        return hits.stream().sorted(ORDER).map(Hit::instrument).toList();
    }

    private static Hit hit(SearchQuery query, Instrument instrument, InstrumentDirectory directory, int order) {
        Optional<InstrumentDirectory.Entry> known = directory.entry(instrument.isin())
                .or(() -> directory.entry(instrument.id()));
        boolean wellKnown = known.map(entry -> entry.instrument().wellKnown()).orElse(false);
        int kind = kind(instrument);
        SearchFit fit = fit(query, instrument, kind);
        SearchFit byDirectory = known.map(entry -> entry.fit(query)).orElse(SearchFit.NONE);
        if (byDirectory.better(fit)) fit = byDirectory;
        return new Hit(instrument, fit, place(fit, wellKnown), known.map(entry -> entry.instrument().rank()).orElse(0),
                known.map(InstrumentDirectory.Entry::position).orElse(Integer.MAX_VALUE), kind, leads(query, instrument), order);
    }

    /** How well the provider's own data fits. */
    private static SearchFit fit(SearchQuery query, Instrument instrument, int kind) {
        if (query.isNumberOf(instrument)) return SearchFit.of(SearchFit.Tier.NUMBER);
        SearchNames name = SearchNames.of(List.of(instrument.name()));
        SearchFit fit = name.fit(query, false);
        if (!fit.atLeast(SearchFit.Tier.SIMILAR)) {
            SearchFit similar = name.similar(query);
            if (similar.better(fit)) fit = similar;
        }
        if (!instrument.symbol().isBlank()) {
            // Tickers repeat from exchange to exchange, so an equal one says less than an equal name.
            SearchFit symbol = SearchNames.of(List.of(instrument.symbol())).fit(query, false).atBest(SearchFit.Tier.NAME);
            if (symbol.atLeast(SearchFit.Tier.NAME) && symbol.better(fit)) fit = symbol;
        }
        // Certificates, warrants and bonds are named after what they refer to but are not it.
        return kind >= NAMED_AFTER_OTHERS ? fit.atBest(SearchFit.Tier.WORDS) : fit;
    }

    private static final int NAMED_AFTER_OTHERS = 5;

    /** Order among instruments nobody has to know: what most people look for first. */
    private static int kind(Instrument instrument) {
        if (instrument.isIndex()) return 0;
        return switch (instrument.type().strip().toLowerCase(Locale.ROOT)) {
            case "aktie" -> 1;
            case "spot", "referenzinstrument", "future", "rohstoff", "währung" -> 2;
            case "fonds", "etf", "etc", "etn" -> 3;
            case "" -> 4;
            case "anleihe" -> NAMED_AFTER_OTHERS;
            default -> NAMED_AFTER_OTHERS + 1;
        };
    }

    private static boolean leads(SearchQuery query, Instrument instrument) {
        String name = String.join("", SearchText.words(SearchText.fold(instrument.name())));
        return !query.forms().isEmpty() && name.startsWith(query.forms().getFirst().coreCompact());
    }
}
