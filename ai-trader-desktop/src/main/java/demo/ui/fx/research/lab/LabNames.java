package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.chart.ComparisonPartners;
import com.aresstack.aitrader.application.company.NamedShare;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.MarketIndex;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * What a name in a script means. Indexes come first, because "DAX" is the index and not whoever is called similarly,
 * then the shares the program knows anyway, and only then whatever else the broker's search has to offer.
 */
final class LabNames {
    private static final long KEEP_NANOS = 600_000_000_000L;
    /** The folder the world map keeps its indexes in, so nothing is read twice. */
    private static final HomeMarket INDEXES = new HomeMarket("index", "Leitindizes", "", List.of(), List.of(), ZoneId.of("Europe/Berlin"));

    /**
     * Something with a price.
     *
     * @param isin       empty when it has none, e.g. an exchange rate, or when the program knows only the symbol of an American company
     * @param name       the one people know it by, as in the titles of the program
     * @param market     where it is at home; decides which of its listings is read
     * @param instrument the broker's description when the broker was asked, otherwise null
     */
    record Found(String isin, String wkn, String symbol, String name, String type, HomeMarket market, Instrument instrument) {
        /** "Siemens AG (DE0007236101)". */
        String described() {
            if (isin.isEmpty() && !american().isEmpty()) return name + " (US-Symbol " + american() + ")";
            return isin.isEmpty() || isin.equals(name) ? name : name + " (" + isin + ")";
        }

        /** The symbol on the American exchanges; what the broker calls a symbol may be another company's there. */
        String american() {
            return instrument == null ? symbol : "";
        }

        /** It is quoted in points, whatever a source writes where the currency goes. */
        boolean index() {
            return market.equals(INDEXES);
        }
    }

    private final DesktopContext context;
    private final ResearchServices services;
    private final SecurityLookup shares;
    private final NamedShare named;
    private final Map<String, Found> found = new ConcurrentHashMap<>();
    /** The indexes shares are compared with, by the names a script got for them. */
    private final Map<String, Found> compared = new ConcurrentHashMap<>();
    private volatile Indexes kept;

    /** What the program has collected about indexes, kept for a while because every reading goes to disk. */
    private record Indexes(List<MarketIndex> all, List<IndexUniverses.Universe> universes, AtomicReference<MarketMap> map, long readAt) {
    }

    LabNames(DesktopContext context, ResearchServices services, SecurityLookup shares) {
        this.context = context;
        this.services = services;
        this.shares = shares;
        named = new NamedShare(context.overview());
    }

    /** @throws PythonData.Missing when nothing goes by that name, or more than one company */
    Found find(String text) {
        String wanted = text == null ? "" : text.strip();
        if (wanted.isEmpty()) throw new PythonData.Missing("Es fehlt der Name des Werts.");
        String key = wanted.toLowerCase(Locale.ROOT);
        Found known = found.get(key);
        if (known != null) return known;
        known = index(wanted).orElseGet(() -> share(wanted));
        // Without an ISIN it is looked for again: the user may log in only after the first question.
        if (!known.isin().isEmpty() || known.instrument() != null) found.put(key, known);
        return known;
    }

    private Found share(String wanted) {
        SecurityLookup.Answer answer = shares.find(wanted);
        if (answer.found()) return listed(answer.security());
        if (!answer.others().isEmpty()) {
            throw new PythonData.Missing("„" + wanted + "“ passt auf mehrere Werte: " + answer.others().stream()
                    .map(SecurityLookup.Security::described).collect(Collectors.joining(", ")) + ". Eine ISIN ist eindeutig.");
        }
        // Exchange rates, commodities and other things without an ISIN.
        List<Instrument> hits;
        try {
            hits = context.overview().findInstruments(wanted).instruments();
        } catch (RuntimeException unreachable) {
            throw new PythonData.Missing("„" + wanted + "“ kennt das Programm nicht, und die Suche beim Broker geht gerade nicht. "
                    + "Mit einer ISIN oder dem Namen eines Indexmitglieds klappt es auch ohne Verbindung.");
        }
        return SelectionDefaults.instrument(hits, wanted).map(this::found)
                .orElseThrow(() -> new PythonData.Missing("Zu „" + wanted + "“ gibt es keinen Wert. desk.search(\"…\") zeigt, was es gibt."));
    }

    /** Everything a text could mean, the likeliest first. */
    List<Found> search(String text, int limit) {
        Map<String, Found> hits = new LinkedHashMap<>();
        index(text).ifPresent(one -> add(hits, one));
        SecurityLookup.Answer answer = shares.find(text);
        if (answer.found()) add(hits, listed(answer.security()));
        List<Found> others = answer.others().stream().map(this::found).toList();
        others.stream().filter(one -> !one.isin().isEmpty()).forEach(one -> add(hits, one));
        try {
            for (Instrument hit : context.overview().findInstruments(text).instruments()) add(hits, found(hit));
        } catch (RuntimeException unreachable) {
            if (hits.isEmpty() && others.isEmpty()) {
                throw new PythonData.Missing("Die Suche beim Broker geht gerade nicht, und sonst kennt das Programm „" + text + "“ nicht.");
            }
        }
        // Of these only the symbol is known, so what has an ISIN comes first.
        others.forEach(one -> add(hits, one));
        return hits.values().stream().limit(Math.max(1, limit)).toList();
    }

    private static void add(Map<String, Found> hits, Found one) {
        hits.putIfAbsent(one.isin().isEmpty() ? one.name() : one.isin(), one);
    }

    /**
     * Of most smaller American companies the program knows only symbol and name; prices go by the ISIN, and that the broker has.
     * Without it the symbol still leads to what the company reports.
     */
    private Found listed(SecurityLookup.Security share) {
        if (!share.isin().isEmpty()) return found(share);
        // A preferred share or a warrant goes by the name of its company, too; the share of that name is another security.
        SecurityLookup.Security main = shares.find(share.name()).security();
        if (main != null && !main.symbol().isEmpty() && !main.symbol().equals(share.symbol())) return found(share);
        try {
            return found(named.find(share.name()).map(hit -> new SecurityLookup.Security(hit.isin(), hit.wkn(), share.symbol(), share.name())).orElse(share));
        } catch (RuntimeException unreachable) {
            return found(share);
        }
    }

    private Found found(SecurityLookup.Security share) {
        return new Found(share.isin(), share.wkn(), share.symbol(), called(share.isin(), share.name().isEmpty() ? share.isin() : share.name()), "Aktie",
                home(share.isin()), null);
    }

    private Found found(Instrument hit) {
        Instrument full = InstrumentMasterData.withIsinFromId(hit);
        String isin = Isin.valid(full.isin()) ? full.isin().strip().toUpperCase(Locale.ROOT) : "";
        return new Found(isin, full.wkn(), full.symbol(), called(full), full.type(), full.isIndex() ? INDEXES : home(isin), full);
    }

    /** American shares trade in New York, and so do the foreign members of the American indexes. */
    private HomeMarket home(String isin) {
        if (isin.startsWith("US")) return HomeMarket.US;
        if (isin.isEmpty() || isin.startsWith("DE")) return HomeMarket.GERMANY;
        List<IndexUniverses.Universe> homes = indexes().universes().stream()
                .filter(universe -> universe.members().stream().anyMatch(member -> isin.equals(member.isin()))).toList();
        return !homes.isEmpty() && homes.stream().allMatch(universe -> universe.definition().market().equals(HomeMarket.US))
                ? HomeMarket.US : HomeMarket.GERMANY;
    }

    /** The name people know it by, as in the titles of the program. */
    String called(Instrument one) {
        return context.overview().commonName(one);
    }

    private String called(String isin, String name) {
        return isin.isEmpty() ? name : called(new Instrument(isin, name, "", "", isin, "", BigDecimal.ONE, List.of()));
    }

    /** The broker's instrument behind it; needed for everything but the daily prices of the shared store. */
    Instrument instrument(Found one) {
        if (one.instrument() != null) return one.instrument();
        if (one.isin().isEmpty() && !one.american().isEmpty()) {
            throw new PythonData.Missing("Zu " + one.described() + " ist beim Broker keine Aktie eindeutig zu finden. "
                    + "Mit der ISIN klappt es; desk.search(\"…\") zeigt, was der Broker hat.");
        }
        return BrokerInstruments.byIsin(context.overview(), one.isin())
                .orElseThrow(() -> new PythonData.Missing("Der Broker führt " + one.described() + " nicht."));
    }

    // ── Indexes ─────────────────────────────────────────────────

    /**
     * The index a share is compared with, by the name people say, e.g. "DAX"; the chart and the page about a company compare
     * it with the same one. Empty for everything but a share.
     */
    String market(Found share) {
        if (share.isin().isEmpty() || share.index() || share.instrument() != null && SecurityForm.of(share.instrument()) != SecurityForm.STOCK) return "";
        AtomicReference<MarketMap> map = indexes().map();
        if (map.get() == null) map.set(context.indices() == null ? MarketMap.empty() : MarketMap.of(context.indices().catalog(), context.indices()::composition));
        ComparisonPartners.Partner market = ComparisonPartners.of(share.isin(), map.get(), CompanyDirectory.bundled(), LeadIndexes.bundled()).market();
        if (market == null) return "";
        compared.put(plain(market.name()), index(market.isin(), market.name()));
        return market.name();
    }

    private Optional<Found> index(String text) {
        String wanted = plain(text);
        if (compared.containsKey(wanted)) return Optional.of(compared.get(wanted));
        return marketIndex(text).map(index -> index(index.isin(), index.name()))
                .or(() -> LeadIndexes.bundled().stream().filter(index -> plain(index.name()).equals(wanted) || index.isin().equalsIgnoreCase(text.strip()))
                        .findFirst().map(index -> index(index.isin(), index.name())));
    }

    private Found index(String isin, String name) {
        return new Found(isin, "", "", called(isin, name), "Index", INDEXES, null);
    }

    /** An index of the program's collection by the short name everybody uses, its full name or its ISIN. */
    private Optional<MarketIndex> marketIndex(String text) {
        String wanted = plain(text);
        List<MarketIndex> all = indexes().all();
        for (IndexUniverses.Definition definition : IndexUniverses.defaults()) {
            if (!wanted.equals(plain(definition.code())) && !wanted.equals(plain(definition.label()))) continue;
            Optional<MarketIndex> named = all.stream().filter(index -> index.name().equalsIgnoreCase(definition.index())).findFirst();
            if (named.isPresent()) return named;
        }
        return all.stream().filter(index -> plain(index.name()).equals(wanted) || index.isin().equalsIgnoreCase(text.strip())).findFirst();
    }

    /** @throws PythonData.Missing when the program has not collected the members of such an index */
    List<IndexMember> members(String index) {
        String wanted = plain(index);
        for (IndexUniverses.Universe universe : indexes().universes()) {
            IndexUniverses.Definition definition = universe.definition();
            if (wanted.equals(plain(definition.code())) || wanted.equals(plain(definition.label())) || wanted.equals(plain(definition.index()))) {
                return universe.members();
            }
        }
        return marketIndex(index).flatMap(known -> context.indices().composition(known.isin())).map(composition -> composition.members())
                .filter(members -> !members.isEmpty()).orElseThrow(() -> new PythonData.Missing("Zu „" + index + "“ hat das Programm keine Mitglieder. "
                        + "Es hat sie zu: " + indexes().universes().stream().map(universe -> universe.definition().label()).collect(Collectors.joining(", ")) + "."));
    }

    private Indexes indexes() {
        Indexes known = kept;
        if (known != null && System.nanoTime() - known.readAt() < KEEP_NANOS) return known;
        List<IndexUniverses.Universe> universes = new ArrayList<>();
        services.find(IndexUniverses.class).ifPresent(source -> source.definitions()
                .forEach(definition -> source.find(definition.code()).ifPresent(universes::add)));
        known = new Indexes(context.indices() == null ? List.of() : context.indices().catalog().indexes(), List.copyOf(universes), new AtomicReference<>(), System.nanoTime());
        kept = known;
        return known;
    }

    static String plain(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
