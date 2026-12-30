package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.research.screener.CompanyPageFigures;
import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Shares, profit, revenue and dividend of every company as far as anyone the application knows can say: first the source
 * that answers for a whole market, shipped with the application and asked every day who has reported since, then the
 * company pages the application has stored anyway. Looking something up never waits for a request.
 */
final class FigureBook {
    /** A little less than a day, so that it is asked again when the program starts at the usual time. */
    private static final Duration FRESH = Duration.ofHours(20);
    /** After a failure the next start may try again, but not every minute of this one. */
    private static final Duration AGAIN = Duration.ofHours(6);
    /** In the weeks when everybody reports, reading takes minutes; so many companies are shown and kept at a time. */
    private static final int AT_A_TIME = 20;

    private final StockFiguresPort port;
    private final VersionedJsonFile file;
    private final SecurityInformation pages;
    private final CurrencyRates rates;
    private final Clock clock;
    private final List<Consumer<Set<String>>> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, Optional<StockFigures>> ofPages = new ConcurrentHashMap<>();
    /** Companies with an amount that waits for its exchange rate. */
    private final Set<String> waiting = ConcurrentHashMap.newKeySet();
    /** What the application has read itself since it was shipped. */
    private final Map<String, StockFigures> read = new ConcurrentHashMap<>();
    private volatile Map<String, StockFigures> market = Map.of();
    private volatile Instant loadedAt = Instant.EPOCH;
    private volatile Instant triedAt = Instant.EPOCH;
    private volatile String failure = "";
    private final AtomicBoolean reading = new AtomicBoolean();

    /**
     * @param file  where the figures the application has read are kept; null keeps none
     * @param pages the stored company pages; null without any
     * @param rates bring the amounts of a page into one currency
     */
    FigureBook(StockFiguresPort port, Path file, SecurityInformation pages, CurrencyRates rates, Clock clock) {
        this.port = port;
        // Files of the first version hold figures that were read in another way; without a migration they do not count.
        this.file = file == null ? null : new VersionedJsonFile(file, 2, "stock-figures/2", null);
        this.pages = pages;
        this.rates = rates;
        this.clock = clock;
        if (pages != null) pages.observe(event -> {
            if (event instanceof SecurityInformation.Event.FundamentalsUpdated updated) {
                String isin = updated.snapshot().isin();
                ofPages.remove(isin);
                // Where the market's source answers, a page changes nothing.
                if (!market.containsKey(isin)) tell(Set.of(isin));
            }
        });
        rates.onChange(() -> {
            Set<String> again = Set.copyOf(waiting);
            if (again.isEmpty()) return;
            waiting.removeAll(again);
            again.forEach(ofPages::remove);
            tell(again);
        });
    }

    /** Reads what is shipped and what was read before; call once from a worker thread. */
    void open() {
        Map<String, StockFigures> figures = new HashMap<>(port.shipped());
        if (file != null) {
            try {
                file.read().ifPresent(stored -> {
                    for (JsonNode row : stored.path("figures")) {
                        StockFigures one = read(row);
                        read.put(one.isin(), one);
                        figures.merge(one.isin(), one, (shipped, own) -> newer(own, shipped) ? own : shipped);
                    }
                    loadedAt = Instant.parse(stored.path("loadedAt").asText());
                });
            } catch (RuntimeException unreadable) {
                // The shipped ones are there; the next load writes the file anew.
                loadedAt = Instant.EPOCH;
            }
        }
        market = Map.copyOf(figures);
    }

    private static boolean newer(StockFigures one, StockFigures than) {
        return one.asOf() != null && (than.asOf() == null || one.asOf().isAfter(than.asOf()));
    }

    Optional<StockFigures> of(String isin) {
        StockFigures known = market.get(isin);
        if (known != null) return Optional.of(known);
        return pages == null ? Optional.empty() : ofPages.computeIfAbsent(isin, this::ofPage);
    }

    private Optional<StockFigures> ofPage(String isin) {
        // Noted before the page is read: a rate that arrives meanwhile would never reach this company otherwise.
        waiting.add(isin);
        AtomicBoolean complete = new AtomicBoolean(true);
        Optional<StockFigures> figures = pages.fundamentals(isin).flatMap(page -> CompanyPageFigures.of(page, rates, () -> complete.set(false)));
        if (complete.get()) waiting.remove(isin);
        return figures;
    }

    /** Whether the market-wide source should be asked again. */
    boolean old() {
        Instant now = clock.instant();
        return Duration.between(loadedAt, now).compareTo(FRESH) > 0 && Duration.between(triedAt, now).compareTo(AGAIN) > 0;
    }

    /** Asks the market-wide source who has reported since; takes minutes and belongs on a worker thread. What it does not state stays as it was. */
    void refresh(Collection<String> isins) {
        if (!reading.compareAndSet(false, true)) return;
        try {
            readMarket(isins);
        } finally {
            reading.set(false);
        }
    }

    private void readMarket(Collection<String> isins) {
        triedAt = clock.instant();
        Map<String, StockFigures> found = new HashMap<>();
        try {
            port.load(isins, market, one -> {
                found.put(one.isin(), one);
                if (found.size() < AT_A_TIME) return;
                take(found);
                found.clear();
            });
            failure = "";
            loadedAt = clock.instant();
        } catch (RuntimeException unreachable) {
            failure = unreachable.getMessage() == null ? "Die Geschäftszahlen sind nicht erreichbar." : unreachable.getMessage();
        }
        if (failure.isEmpty() || !found.isEmpty()) take(found);
    }

    private void take(Map<String, StockFigures> found) {
        read.putAll(found);
        if (!found.isEmpty()) {
            Map<String, StockFigures> merged = new HashMap<>(market);
            merged.putAll(found);
            market = Map.copyOf(merged);
        }
        if (file != null) file.write(write(read));
        if (!found.isEmpty()) tell(Set.copyOf(found.keySet()));
    }

    /** Why the last refresh failed; empty when it did not. */
    String failure() {
        return failure;
    }

    /** Called with the ISINs whose figures changed, on the thread that brought them. */
    void onChange(Consumer<Set<String>> listener) {
        listeners.add(listener);
    }

    private void tell(Set<String> isins) {
        listeners.forEach(listener -> listener.accept(isins));
    }

    private JsonNode write(Map<String, StockFigures> figures) {
        ObjectNode root = VersionedJsonFile.mapper().createObjectNode();
        root.put("loadedAt", loadedAt.toString());
        ArrayNode rows = root.putArray("figures");
        for (StockFigures one : figures.values()) {
            ObjectNode row = rows.addObject().put("isin", one.isin()).put("currency", one.currency()).put("source", one.source());
            if (one.asOf() != null) row.put("asOf", one.asOf().toString());
            number(row, "shares", one.shares());
            number(row, "marketCap", one.marketCap());
            number(row, "netIncome", one.netIncome());
            number(row, "revenue", one.revenue());
            number(row, "netIncomeGrowth", one.netIncomeGrowth());
            number(row, "revenueGrowth", one.revenueGrowth());
            number(row, "dividend", one.dividend());
            number(row, "equity", one.equity());
        }
        return root;
    }

    private static void number(ObjectNode row, String name, double value) {
        if (!Double.isNaN(value)) row.put(name, value);
    }

    private static StockFigures read(JsonNode row) {
        return new StockFigures(row.path("isin").asText(), row.path("currency").asText(), row.has("asOf") ? LocalDate.parse(row.path("asOf").asText()) : null,
                number(row, "shares"), number(row, "marketCap"), number(row, "netIncome"), number(row, "revenue"), number(row, "netIncomeGrowth"),
                number(row, "revenueGrowth"), number(row, "dividend"), number(row, "equity"), row.path("source").asText());
    }

    private static double number(JsonNode row, String name) {
        return row.has(name) ? row.path(name).asDouble() : Double.NaN;
    }
}
