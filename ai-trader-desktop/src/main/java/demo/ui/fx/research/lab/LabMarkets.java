package demo.ui.fx.research.lab;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.python.PythonData.Missing;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.research.screener.StockDesk;
import demo.ui.fx.research.screener.StockMarkets;

import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The shares of a whole market side by side, for comparisons across shares. The same state the screener, the sectors and
 * the market map look at, so a script cannot find other figures than those windows show.
 */
final class LabMarkets {
    /** What the depot is called among the lists, as in the window with the watchlists. */
    static final String DEPOT = "Mein Depot";
    private static final int FEWEST = 3, MOST = 60;
    private static final String OWNER = "forschungslabor";
    private static final Duration PATIENCE = Duration.ofSeconds(50);
    /** So much of a market says enough, a few shares are always unknown; those just being read get a moment more. */
    private static final double ENOUGH = 0.9;
    private static final Duration MOMENT = Duration.ofSeconds(4);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final ResearchServices services;

    LabMarkets(ResearchServices services) {
        this.services = services;
    }

    /**
     * One row for every share that has the market's newest trading day, one column for every {@link Measure}.
     *
     * @param name an index or a watchlist, by the name the user reads or its short name
     */
    PythonFrame market(String name) {
        StockDesk desk = services.find(StockDesk.class).orElseThrow(() -> new Missing("Ganze Märkte sind in diesem Programm nicht eingerichtet."));
        List<StockMarkets.Market> markets = desk.markets().all();
        String wanted = LabNames.plain(name);
        StockMarkets.Market market = markets.stream().filter(one -> LabNames.plain(one.id()).equals(wanted) || LabNames.plain(one.label()).equals(wanted))
                .findFirst().orElseThrow(() -> new Missing("Den Markt „" + name + "“ gibt es nicht. Es gibt: "
                        + markets.stream().map(StockMarkets.Market::label).collect(Collectors.joining(", ")) + "."));
        MarketFacts facts = facts(desk, market.id())
                .orElseThrow(() -> new Missing("Die Kurse zu " + market.label() + " sammelt das Programm noch. Versuch es später noch einmal."));
        List<StockFacts> shares = facts.stocks().stream().filter(facts::current).toList();
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("name", shares.stream().map(StockFacts::name).toList());
        columns.put("isin", shares.stream().map(StockFacts::isin).toList());
        columns.put("symbol", shares.stream().map(StockFacts::symbol).toList());
        columns.put("sector", LabPrices.listed(shares.stream().map(share -> share.sector().map(Sector::label).orElse(null))));
        columns.put("industry", shares.stream().map(StockFacts::industry).toList());
        columns.put("currency", shares.stream().map(StockFacts::currency).toList());
        Map<String, String> labels = new LinkedHashMap<>(Map.of("name", "Name", "symbol", "Symbol", "sector", "Sektor", "industry", "Branche", "currency", "Währung"));
        for (Measure measure : Measure.values()) {
            columns.put(measure.id(), LabPrices.listed(shares.stream().map(share -> {
                double value = facts.value(share, measure, 0);
                return Double.isFinite(value) ? value : null;
            })));
            labels.put(measure.id(), measure.label());
        }
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("market", market.label());
        about.put("day", facts.session().toString());
        about.put("members", facts.members());
        about.put("labels", labels);
        String count = shares.size() < facts.members() ? shares.size() + " von " + facts.members() + " Aktien" : shares.size() + " Aktien";
        return new PythonFrame(columns, about, "Kennzahlen " + market.label() + ", " + count + ", " + DAY.format(facts.session()));
    }

    /** One entry of a list, with an empty name where the list knows only the number. */
    record Entry(String isin, String name) {
    }

    /**
     * The shares in one of the user's watchlists or in the depot, behind a warrant the share it refers to; empty when no
     * list is called that. A watchlist the user calls "Mein Depot" is that watchlist.
     */
    Optional<List<Entry>> list(String name) {
        String wanted = LabNames.plain(name);
        Optional<List<Entry>> watchlist = services.find(StockDesk.class).map(StockDesk::markets).flatMap(markets -> markets.all().stream()
                .filter(one -> one.watchlist() && LabNames.plain(one.label()).equals(wanted)).findFirst().flatMap(one -> markets.group(one.id())))
                .map(group -> group.members().stream().map(member -> new Entry(member.isin(), member.name())).toList());
        return watchlist.isPresent() || !wanted.equals(LabNames.plain(DEPOT)) ? watchlist : Optional.of(depot());
    }

    /** The lists whose shares can be compared each with each: the user's own first, then the indexes small enough for one picture. */
    List<String> comparable() {
        List<String> lists = new ArrayList<>();
        if (fits(held().size())) lists.add(DEPOT);
        services.find(StockDesk.class).map(StockDesk::markets).ifPresent(markets -> markets.all().stream()
                .sorted(Comparator.comparing(StockMarkets.Market::watchlist).reversed())
                .filter(one -> fits(markets.group(one.id()).map(group -> group.members().size()).orElse(0)))
                .map(StockMarkets.Market::label).filter(label -> !lists.contains(label)).forEach(lists::add));
        return lists;
    }

    private static boolean fits(int shares) {
        return shares >= FEWEST && shares <= MOST;
    }

    /** Which values are in the depot and nothing else about it: no pieces, no purchase prices, no account. */
    private List<Entry> depot() {
        List<Entry> held = held();
        if (!held.isEmpty()) return held;
        boolean read = services.find(Holdings.class).flatMap(Holdings::account).isPresent();
        throw new Missing(read ? "In deinem Depot liegt gerade nichts, was einen Kurs hat." : "Dein Depot ist noch nicht gelesen. Das geschieht nach der Anmeldung.");
    }

    private List<Entry> held() {
        ProductLinks links = services.findOr(ProductLinks.class, ProductLinks.none());
        Map<String, Entry> values = new LinkedHashMap<>();
        for (Holdings.Held held : services.find(Holdings.class).map(Holdings::all).orElse(List.of())) {
            ProductLink link = links.find(held.security());
            Instrument value = link.subject();
            if (link.product() && !link.known() || !Isin.valid(value.isin())) continue;
            values.putIfAbsent(value.isin(), new Entry(value.isin(), value.name().equals(value.isin()) ? "" : value.name()));
        }
        return List.copyOf(values.values());
    }

    /** Waits only for a market nobody has looked at yet: its prices are collected before all others meanwhile. */
    private static Optional<MarketFacts> facts(StockDesk desk, String market) {
        long until = System.nanoTime() + PATIENCE.toNanos();
        boolean enough = false;
        desk.show(OWNER, market);
        try {
            while (true) {
                Optional<MarketFacts> known = desk.await(market, Duration.ofSeconds(2)).filter(facts -> facts.session() != null);
                int have = known.map(facts -> facts.stocks().size()).orElse(0);
                int members = known.map(MarketFacts::members).orElse(Integer.MAX_VALUE);
                boolean coming = desk.progress(market)
                        .map(progress -> progress.state() == HistoryKeeper.State.LOADING || have < progress.stored()).orElse(true);
                if (have >= ENOUGH * members && !enough) {
                    enough = true;
                    until = Math.min(until, System.nanoTime() + MOMENT.toNanos());
                }
                if (have >= members || !coming || System.nanoTime() > until) return known;
                Thread.sleep(100);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Missing("Abgebrochen.");
        } finally {
            desk.hide(OWNER);
        }
    }
}
