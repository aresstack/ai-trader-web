package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.domain.InstrumentCode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * The instruments the application knows by name: large indexes with their members, their usual short names and
 * tickers. Providers list "DAX" or "Apple" far back or not at all; with the ISIN from here they can be asked for
 * them directly. Names and numbers only, everything else comes from the provider.
 *
 * <p>The list is a text resource built by {@code tools/known-instruments}.
 */
public final class InstrumentDirectory {
    private static final String RESOURCE = "known-instruments.tsv";

    /** One instrument with its prepared names; {@code position} is its place in the list, best known first. */
    record Entry(KnownInstrument instrument, int position, SearchNames names) {
        SearchFit fit(SearchQuery query) {
            if (query.mayBeNumber() && (query.isNumber(instrument.isin()) || query.isNumber(instrument.wkn()))) {
                return SearchFit.of(SearchFit.Tier.NUMBER);
            }
            return names.fit(query, instrument.isIndex() && instrument.wellKnown());
        }
    }

    /** An entry together with how well it fits. */
    private record Match(Entry entry, SearchFit fit) {
    }

    private static final class Bundled {
        private static final InstrumentDirectory DIRECTORY = of(read());
    }

    private final List<Entry> entries;
    private final Map<String, Entry> byIsin = new HashMap<>();
    private final Map<String, Optional<String>> signs = new ConcurrentHashMap<>();

    private InstrumentDirectory(List<KnownInstrument> instruments) {
        List<Entry> read = new ArrayList<>(instruments.size());
        for (KnownInstrument instrument : instruments) {
            Entry entry = new Entry(instrument, read.size(), SearchNames.of(names(instrument)));
            if (byIsin.putIfAbsent(instrument.isin(), entry) == null) read.add(entry);
        }
        entries = List.copyOf(read);
    }

    private static List<String> names(KnownInstrument instrument) {
        List<String> names = new ArrayList<>();
        // "DAX Indikation (Société Générale)" is no answer to somebody looking for the bank.
        names.add(instrument.name().replaceAll("\\s*\\(.*\\)$", ""));
        if (!instrument.isIndex()) names.add(instrument.name());
        names.addAll(instrument.others());
        return names;
    }

    /** The list shipped with the application; read on first use. */
    public static InstrumentDirectory bundled() {
        return Bundled.DIRECTORY;
    }

    /** Knows nothing, for providers with invented instruments. */
    public static InstrumentDirectory empty() {
        return of(List.of());
    }

    /** @param instruments best known first */
    public static InstrumentDirectory of(List<KnownInstrument> instruments) {
        return new InstrumentDirectory(instruments);
    }

    private static List<KnownInstrument> read() {
        try (InputStream in = InstrumentDirectory.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Verzeichnis bekannter Werte fehlt: " + RESOURCE);
            return parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** @param lines {@code ISIN <tab> kind <tab> rank <tab> name <tab> other|names}; blank lines and {@code #} are skipped */
    static List<KnownInstrument> parse(List<String> lines) {
        List<KnownInstrument> read = new ArrayList<>(lines.size());
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length < 4) throw new IllegalStateException("Unlesbare Zeile im Verzeichnis bekannter Werte: " + line);
            List<String> others = parts.length < 5 || parts[4].isBlank() ? List.of() : List.of(parts[4].split("\\|"));
            read.add(new KnownInstrument(parts[0], parts[1], Integer.parseInt(parts[2]), parts[3], others));
        }
        return read;
    }

    public int size() {
        return entries.size();
    }

    public Optional<KnownInstrument> byIsin(String isin) {
        return entry(isin).map(Entry::instrument);
    }

    /** Its place in the list, the best known first; behind all of them for what is not in it. */
    public int place(String isin) {
        return entry(isin).map(Entry::position).orElse(entries.size());
    }

    Optional<Entry> entry(String isin) {
        return isin == null || isin.isBlank() ? Optional.empty()
                : Optional.ofNullable(byIsin.get(isin.strip().toUpperCase(Locale.ROOT)));
    }

    /**
     * The instrument everybody means with this text because it is one of its names: "dax" is the index, although an
     * indication goes by that name, too. Empty when another one is just as well known by it: "Porsche".
     */
    Optional<KnownInstrument> named(SearchQuery query) {
        List<KnownInstrument> named = matches(query, Integer.MAX_VALUE).stream()
                .filter(match -> match.fit().atLeast(SearchFit.Tier.NAME)).map(match -> match.entry().instrument()).toList();
        if (named.isEmpty()) return Optional.empty();
        KnownInstrument best = named.getFirst();
        return named.stream().skip(1).anyMatch(other -> other.rank() >= best.rank()) ? Optional.empty() : Optional.of(best);
    }

    /**
     * The index, commodity, currency, fund or future everybody means with this name, ISIN or WKN: "DAX" is no short form of
     * the company Daxor. Empty for a share, and when a well-known company has that very name: "Nasdaq" runs the
     * exchange, too.
     */
    public Optional<KnownInstrument> noShare(String text) {
        SearchQuery query = SearchQuery.of(text);
        List<KnownInstrument> named = matches(query, Integer.MAX_VALUE).stream()
                .filter(match -> match.fit().atLeast(SearchFit.Tier.NAME)).map(match -> match.entry().instrument()).toList();
        if (named.isEmpty() || named.getFirst().isShare()) return Optional.empty();
        // A symbol is no name: GOLD was Barrick's. And few know that a company is called Ibex, too.
        boolean company = named.stream().filter(share -> share.isShare() && share.wellKnown())
                .anyMatch(share -> SearchNames.of(List.of(share.name())).fit(query, false).atLeast(SearchFit.Tier.NAME));
        return company ? Optional.empty() : Optional.of(named.getFirst())
                .filter(best -> best.wellKnown() || query.isNumber(best.isin()) || query.isNumber(best.wkn()));
    }

    /**
     * The first of its names that is short enough for a sign and means nothing else: the index is DAX, its
     * indication is not.
     */
    Optional<String> sign(KnownInstrument instrument) {
        return signs.computeIfAbsent(instrument.isin(), isin -> Stream.concat(Stream.of(instrument.name()), instrument.others().stream())
                .filter(name -> name.length() <= InstrumentCode.LENGTH && !name.contains(" "))
                .filter(name -> named(SearchQuery.of(name)).filter(instrument::equals).isPresent()).findFirst());
    }

    /** The known instruments somebody may mean with this text, the most likely first. */
    List<KnownInstrument> candidates(SearchQuery query, int limit) {
        return matches(query, limit).stream().map(match -> match.entry().instrument()).toList();
    }

    private List<Match> matches(SearchQuery query, int limit) {
        List<Match> found = new ArrayList<>();
        List<Match> partly = new ArrayList<>();
        for (Entry entry : entries) {
            SearchFit fit = entry.fit(query);
            if (fit.atLeast(SearchFit.Tier.INSIDE)) found.add(new Match(entry, fit));
            else if (fit.tier() == SearchFit.Tier.PARTLY) partly.add(new Match(entry, fit));
        }
        // "sap" also stands inside "Chesapeake": of no interest once the SAP itself is found.
        if (found.stream().anyMatch(match -> match.fit().atLeast(SearchFit.Tier.BEGINNINGS))) {
            found.removeIf(match -> match.fit().tier() == SearchFit.Tier.INSIDE);
        }
        if (found.isEmpty()) {
            for (Entry entry : entries) {
                SearchFit fit = entry.names().similar(query);
                if (fit.tier() == SearchFit.Tier.SIMILAR) found.add(new Match(entry, fit));
            }
        }
        if (found.isEmpty()) {
            int fewest = partly.stream().mapToInt(match -> match.fit().distance()).min().orElse(0);
            partly.stream().filter(match -> match.fit().distance() == fewest).forEach(found::add);
        }
        return found.stream()
                .sorted(Comparator.comparingInt((Match match) -> InstrumentRanking.place(match.fit(), match.entry().instrument().wellKnown()))
                        .thenComparing(Match::fit)
                        .thenComparingInt(match -> match.entry().position()))
                .limit(limit).toList();
    }
}
