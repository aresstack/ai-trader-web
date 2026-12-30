package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.world.LeadIndex;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.workspace.DesktopContext;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * What a name in a script means. The indexes and their members the program has collected are looked at first: that
 * needs no connection and leads to the shared price store. Everything else the broker's search has to know.
 */
final class LabNames {
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");
    /** Words of a company's name that nobody says. */
    private static final Pattern LEGAL = Pattern.compile("\\b(ag|se|co|kgaa|inc|incorporated|corp|corporation|company|plc|ltd|limited|n v|nv|s a|sa|"
            + "spa|s p a|holdings?|group|the|o n|on|st|na|namens aktien|inhaber aktien|vz|vorzugsaktien|vorzuege|stammaktien|registered|shares)\\b");
    /** The same folder the world map keeps its indexes in, so nothing is read twice. */
    private static final HomeMarket INDEXES = new HomeMarket("index", "Leitindizes", "", List.of(), List.of(), ZoneId.of("Europe/Berlin"));

    /**
     * Something with a price.
     *
     * @param isin       empty when it has none, e.g. an exchange rate
     * @param market     where it is at home; decides which of its listings is read
     * @param instrument the broker's description when the broker was asked, otherwise null
     */
    record Found(String isin, String name, HomeMarket market, Instrument instrument) {
    }

    private final DesktopContext context;
    private final ResearchServices services;
    private final Map<String, Found> found = new ConcurrentHashMap<>();

    LabNames(DesktopContext context, ResearchServices services) {
        this.context = context;
        this.services = services;
    }

    /** @throws PythonData.Missing when nothing goes by that name */
    Found find(String text) {
        String wanted = text == null ? "" : text.strip();
        if (wanted.isEmpty()) throw new PythonData.Missing("Es fehlt der Name des Werts.");
        String key = wanted.toLowerCase(Locale.ROOT);
        Found known = found.get(key);
        if (known != null) return known;
        Optional<Found> now = ISIN.matcher(wanted.toUpperCase(Locale.ROOT)).matches() ? Optional.of(byIsin(wanted.toUpperCase(Locale.ROOT)))
                : index(wanted).or(() -> member(wanted));
        if (now.isEmpty()) now = broker(wanted);
        if (now.isEmpty()) throw new PythonData.Missing("Zu „" + wanted + "“ finde ich keinen Wert. desk.search(\"…\") zeigt, was es gibt.");
        found.put(key, now.get());
        return now.get();
    }

    private Found byIsin(String isin) {
        for (MarketIndex index : indexes()) if (isin.equals(index.isin())) return new Found(isin, index.name(), INDEXES, null);
        for (Known member : members()) if (isin.equals(member.isin())) return new Found(isin, member.name(), member.market(), null);
        return new Found(isin, isin, home(isin), null);
    }

    static HomeMarket home(String isin) {
        return isin.startsWith("US") ? HomeMarket.US : HomeMarket.GERMANY;
    }

    // ── Indexes ─────────────────────────────────────────────────

    private Optional<Found> index(String text) {
        return marketIndex(text).map(index -> new Found(index.isin(), index.name(), INDEXES, null))
                .or(() -> leadIndex(text).map(index -> new Found(index.isin(), index.name(), INDEXES, null)));
    }

    /** An index of the program's collection by the short name everybody uses, or by its full name. */
    Optional<MarketIndex> marketIndex(String text) {
        String wanted = plain(text);
        List<MarketIndex> all = indexes();
        for (IndexUniverses.Definition definition : definitions()) {
            if (!wanted.equals(plain(definition.code())) && !wanted.equals(plain(definition.label()))) continue;
            Optional<MarketIndex> named = all.stream().filter(index -> index.name().equalsIgnoreCase(definition.index())).findFirst();
            if (named.isPresent()) return named;
        }
        return all.stream().filter(index -> plain(index.name()).equals(wanted) || index.isin().equalsIgnoreCase(text.strip())).findFirst();
    }

    private static Optional<LeadIndex> leadIndex(String text) {
        String wanted = plain(text);
        return LeadIndexes.bundled().stream().filter(index -> plain(index.name()).equals(wanted)).findFirst();
    }

    private List<MarketIndex> indexes() {
        return context.indices() == null ? List.of() : context.indices().catalog().indexes();
    }

    private List<IndexUniverses.Definition> definitions() {
        return services.find(IndexUniverses.class).map(IndexUniverses::definitions).orElse(List.of());
    }

    /** The names under which {@link #marketIndex} finds an index with members, for whoever asked for another one. */
    List<String> indexNames() {
        List<String> names = new ArrayList<>();
        services.find(IndexUniverses.class).ifPresent(universes -> universes.definitions().stream()
                .filter(definition -> universes.find(definition.code()).isPresent()).forEach(definition -> names.add(definition.label())));
        return names;
    }

    // ── Members ─────────────────────────────────────────────────

    private record Known(String isin, String name, HomeMarket market) {
    }

    private List<Known> members() {
        Map<String, Known> members = new LinkedHashMap<>();
        services.find(IndexUniverses.class).ifPresent(universes -> universes.definitions().forEach(definition ->
                universes.find(definition.code()).ifPresent(universe -> {
                    for (IndexMember member : universe.members()) {
                        members.putIfAbsent(member.isin(), new Known(member.isin(), member.name(), definition.market()));
                    }
                })));
        return List.copyOf(members.values());
    }

    private Optional<Found> member(String text) {
        List<Known> members = members();
        String wanted = company(text);
        if (wanted.isEmpty()) return Optional.empty();
        // The name itself, then a name that begins with it, the shortest first; a word somewhere in it must be unique.
        Optional<Known> best = members.stream().filter(member -> company(member.name()).equals(wanted)).findFirst()
                .or(() -> members.stream().filter(member -> (company(member.name()) + " ").startsWith(wanted + " "))
                        .min(Comparator.comparingInt(member -> member.name().length())));
        if (best.isEmpty()) {
            List<Known> containing = members.stream().filter(member -> (" " + company(member.name()) + " ").contains(" " + wanted + " ")).toList();
            if (containing.size() == 1) best = Optional.of(containing.get(0));
        }
        return best.map(member -> new Found(member.isin(), member.name(), member.market(), null));
    }

    /** Members of the collected indexes whose name contains the text, for a search without a connection. */
    List<Found> membersLike(String text) {
        String wanted = company(text);
        return members().stream().filter(member -> company(member.name()).contains(wanted) || member.isin().equalsIgnoreCase(text.strip()))
                .map(member -> new Found(member.isin(), member.name(), member.market(), null)).toList();
    }

    // ── Broker ──────────────────────────────────────────────────

    private Optional<Found> broker(String text) {
        List<Instrument> hits;
        try {
            hits = context.overview().findInstruments(text).instruments();
        } catch (RuntimeException unreachable) {
            throw new PythonData.Missing("„" + text + "“ gehört zu keinem gesammelten Index, und die Suche beim Broker geht gerade nicht. "
                    + "Mit einer ISIN oder dem genauen Namen eines Indexmitglieds klappt es auch ohne Verbindung.");
        }
        return SelectionDefaults.instrument(hits, text).map(LabNames::found);
    }

    static Found found(Instrument hit) {
        Instrument full = InstrumentMasterData.withIsinFromId(hit);
        String isin = full.isin().strip().toUpperCase(Locale.ROOT);
        if (!ISIN.matcher(isin).matches()) isin = "";
        return new Found(isin, full.name(), full.isIndex() ? INDEXES : home(isin), full);
    }

    /** The broker's instrument behind it; needed for everything but the daily prices of the shared store. */
    Instrument instrument(Found one) {
        if (one.instrument() != null) return one.instrument();
        return BrokerInstruments.byIsin(context.overview(), one.isin())
                .orElseThrow(() -> new PythonData.Missing("Der Broker kennt " + one.name() + " nicht."));
    }

    // ── Words ───────────────────────────────────────────────────

    static String plain(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    /** A company's name without its legal form: "SIEMENS AG NA O.N." and "Siemens" are the same. */
    static String company(String text) {
        String plain = plain(text);
        String bare = LEGAL.matcher(plain).replaceAll(" ").replaceAll(" +", " ").strip();
        return bare.isEmpty() ? plain : bare;
    }
}
