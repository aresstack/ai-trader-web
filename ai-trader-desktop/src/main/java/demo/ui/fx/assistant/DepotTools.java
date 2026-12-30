package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.today.cards.DepotSource;
import com.aresstack.aitrader.application.today.cards.TodayInstruments;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.PortfolioSummary;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import demo.ui.fx.account.OrderText;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The user's own depot and orders for an advisor, valued as the depot window values them. A warrant comes with what it
 * still needs. This class only reads; the account number stays out of every answer.
 */
final class DepotTools {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm");

    /**
     * The depot at the bank, never a practice account.
     *
     * @param connected whether what is missing may still arrive
     * @param status    where the reading stands, for a depot that is not there
     * @param portfolio null while none was read
     * @param cash      null while the windows show a practice account instead
     */
    record Depot(boolean connected, String status, AccountPortfolio portfolio, List<AccountCash> cash, OwnOrderFeed.State orders) {
        private boolean complete(boolean positions, boolean orders) {
            return !connected || (portfolio != null || !positions) && (!orders || this.orders == null || this.orders.status() != OwnOrderFeed.Status.LOADING);
        }
    }

    /** What the depot window adds to the bank's figures: the day, the risk and how the money is spread. */
    interface Outlook {
        /** @param situations of its products by instrument id @return empty when nothing is known */
        String of(DepotSource.Depot depot, Map<String, ProductSituation> situations, Duration patience);
    }

    private final Outlook outlook;
    private final Supplier<Depot> depot;
    private final MarketOverview market;
    private final ListingPreference preference;
    private final Function<Instrument, Optional<ProductSituation>> products;
    private final Executor worker;
    private final Clock clock;
    private final ZoneId zone;
    private final ValueAccountPositions valuation = new ValueAccountPositions();
    private Duration patience = Duration.ofSeconds(20);

    /** @param products how a warrant, knock-out or certificate stands now; may wait for its prices */
    DepotTools(Supplier<Depot> depot, MarketOverview market, ListingPreference preference, Function<Instrument, Optional<ProductSituation>> products,
               Outlook outlook, Executor worker, Clock clock, ZoneId zone) {
        this.depot = depot;
        this.market = market;
        this.preference = preference;
        this.products = products;
        this.outlook = outlook;
        this.worker = worker;
        this.clock = clock;
        this.zone = zone;
    }

    DepotTools waiting(Duration time) {
        patience = time;
        return this;
    }

    void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("depot", "the user's real depot at the bank, read only: positions, cash, open orders", ""));
        toolbox.register(new DeskTool("depot_read",
                "The user's real depot at the bank, read only: every position with pieces, purchase price, value, gain or loss, a warrant with its "
                        + "break-even and what a day costs; the cash; what the day did, its risks in plain words with the calculation, and how it is spread over underlyings, kinds, industries and currencies; "
                        + "open orders and what was executed today.",
                List.of(new DeskTool.Parameter("part", "positions or orders; both when left out.", DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(read(ToolArguments.of(arguments).text("part").toLowerCase(Locale.ROOT)))));
    }

    String read(String part) {
        boolean positions = !part.startsWith("order"), orders = !part.startsWith("pos");
        Depot now = arrived(positions, orders);
        List<String> texts = new ArrayList<>();
        if (positions) texts.add(positions(now));
        if (orders) texts.add(orders(now.orders()));
        return String.join("\n\n", texts);
    }

    /** Right after the login the bank is still answering; a moment later it has. */
    private Depot arrived(boolean positions, boolean orders) {
        Depot now = depot.get();
        long end = System.nanoTime() + patience.toNanos() / 2;
        while (!now.complete(positions, orders) && System.nanoTime() < end) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return now;
            }
            now = depot.get();
        }
        return now;
    }

    // ── Positions ──────────────────────────────────────────────

    private String positions(Depot now) {
        if (now.portfolio() == null) return "Depot bei der Bank: " + (now.status().isBlank() ? "Die Positionen sind gerade nicht zu lesen." : now.status());
        List<AccountPosition> held = now.portfolio().positions().stream().filter(position -> position.quantity() == null || position.quantity().signum() != 0).toList();
        String currency = now.portfolio().currency();
        List<CompletableFuture<PositionValuation>> values = held.stream().map(position -> CompletableFuture.supplyAsync(() -> value(position, currency), worker)).toList();
        List<CompletableFuture<Optional<ProductSituation>>> behind = values.stream().map(value -> value.thenApplyAsync(this::situation, worker)).toList();
        long end = System.nanoTime() + patience.toNanos();
        List<PositionValuation> valued = new ArrayList<>();
        List<TodayInstruments.Found> known = new ArrayList<>();
        Map<String, ProductSituation> situations = new HashMap<>();
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < held.size(); i++) {
            PositionValuation value = answer(values.get(i), end).orElse(null);
            if (value == null) value = valuation.value(held.get(i), currency, null, null, null, clock.instant());
            valued.add(value);
            lines.add("- " + line(value));
            if (value.instrument() != null && value.listing() != null) known.add(new TodayInstruments.Found(value.instrument(), value.listing()));
            ProductSituation situation = answer(behind.get(i), end).flatMap(Function.identity()).orElse(null);
            if (situation == null) continue;
            situations.put(held.get(i).instrumentId(), situation);
            lines.add("  " + (ProductText.describe(situation.link()) + ". " + ProductText.sentence(situation)).strip());
        }
        String more = outlook.of(new DepotSource.Depot("", currency == null || currency.isBlank() ? "EUR" : currency, now.portfolio().netValue(), held, List.of(), known, null), situations, patience.dividedBy(4));
        if (!more.isBlank()) lines.add(more);
        lines.add(0, summary(now, valuation.summarize(valued, currency), held.size()));
        return String.join("\n", lines);
    }

    /** What has arrived by then; a slow source must not hide what is known. */
    private static <T> Optional<T> answer(CompletableFuture<T> reading, long end) {
        try {
            return Optional.ofNullable(reading.get(Math.max(1, end - System.nanoTime()), TimeUnit.NANOSECONDS));
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception lateOrFailed) {
            return Optional.empty();
        }
    }

    private PositionValuation value(AccountPosition position, String currency) {
        Instrument instrument = market.instrument(position.instrumentId()).orElse(null);
        Listing listing = null;
        MarketDataSnapshot quote = null;
        try {
            if (instrument != null) listing = preference.choose(instrument, market.listings(instrument)).orElse(null);
            if (listing != null) quote = market.marketData(listing);
        } catch (RuntimeException unavailable) {
            // The broker's own figures stand without a price.
        }
        return valuation.value(position, currency, instrument, listing, quote, clock.instant());
    }

    private String summary(Depot now, PortfolioSummary sum, int count) {
        String currency = now.portfolio().currency();
        StringBuilder text = new StringBuilder("Depot bei der Bank: ").append(count == 0 ? "keine Position" : count == 1 ? "eine Position" : count + " Positionen");
        if (now.portfolio().netValue() != null) text.append(", Wert laut Broker ").append(money(now.portfolio().netValue(), currency));
        sum.costBasis().ifPresent(cost -> text.append(", gekauft für ").append(money(cost, currency)));
        sum.unrealisedProfit().ifPresent(profit -> text.append(", offen ").append(signed(profit, currency))
                .append(sum.unrealisedProfitPercent().map(percent -> " (" + BriefingText.signed(percent.doubleValue()) + ")").orElse("")));
        if (now.cash() == null) return text.append(". Das Guthaben zeigt das Programm nur, wenn dieses Depot gewählt ist statt des Übungskontos.").toString();
        List<String> cash = now.cash().stream().filter(one -> one.amount() != null).map(one -> money(one.amount(), one.currency())).toList();
        if (!cash.isEmpty()) text.append("; Guthaben ").append(String.join(" und ", cash));
        return text.append('.').toString();
    }

    private String line(PositionValuation value) {
        List<String> parts = new ArrayList<>();
        if (value.position().quantity() != null) parts.add(BriefingText.number(value.position().quantity(), 4) + " Stück");
        if (value.position().averageCost() != null) parts.add("gekauft zu " + BriefingText.price(value.position().averageCost(), value.currency()));
        if (value.lastPrice() != null && value.lastPrice().signum() > 0) {
            parts.add("Kurs " + BriefingText.price(value.lastPrice(), value.priceCurrency()) + " (" + value.listing().venue()
                    + (value.priceTime() == null ? "" : ", " + time(value.priceTime())) + ")");
        }
        if (value.marketValue() != null) parts.add("Wert " + money(value.marketValue(), value.currency()));
        if (value.unrealisedProfit() != null) {
            parts.add(signed(value.unrealisedProfit(), value.currency())
                    + (value.unrealisedProfitPercent() == null ? "" : " (" + BriefingText.signed(value.unrealisedProfitPercent().doubleValue()) + ")"));
        }
        return name(value.instrument(), value.position().instrumentId()) + ": " + String.join(", ", parts);
    }

    /** What a warrant or certificate still needs; empty for a share. */
    private Optional<ProductSituation> situation(PositionValuation value) {
        return value.instrument() == null ? Optional.empty() : products.apply(value.instrument()).filter(situation -> situation.link().product());
    }

    // ── Orders ─────────────────────────────────────────────────

    private String orders(OwnOrderFeed.State state) {
        if (state == null || !state.status().hasOrders()) return "Orders: keine Orderdaten" + (state != null && state.status() == OwnOrderFeed.Status.LOADING ? ", sie werden noch geladen." : ".");
        List<BrokerOrder> open = state.orders().stream().filter(order -> BrokerOrderState.of(order).working()).toList();
        List<BrokerOrder> executed = state.orders().stream().filter(order -> order.executions().stream().anyMatch(this::today)).toList();
        List<String> lines = new ArrayList<>();
        lines.add((open.isEmpty() ? "Keine offene Order." : open.size() == 1 ? "Eine offene Order:" : open.size() + " offene Orders:")
                + (state.status() == OwnOrderFeed.Status.LIVE ? "" : " Letzter bekannter Stand, er kann überholt sein."));
        open.forEach(order -> lines.add("- " + line(order)));
        if (!executed.isEmpty()) {
            lines.add("Heute ausgeführt:");
            executed.forEach(order -> lines.add("- " + done(order)));
        }
        return String.join("\n", lines);
    }

    private String line(BrokerOrder order) {
        List<String> parts = new ArrayList<>();
        parts.add(OrderText.side(order.side()) + " " + (order.quantity() == null ? "" : BriefingText.number(order.quantity(), 4) + " Stück ") + name(order));
        String currency = currency(order);
        if (order.limit() != null) parts.add("Limit " + BriefingText.price(order.limit(), currency));
        if (order.stop() != null) parts.add("Stopp " + BriefingText.price(order.stop(), currency));
        if (order.executedQuantity() != null && order.executedQuantity().signum() > 0) parts.add(BriefingText.number(order.executedQuantity(), 4) + " schon ausgeführt");
        if (order.validity() != null && !order.validity().isBlank()) parts.add("gültig " + order.validity());
        if (order.exchangeId() != null && !order.exchangeId().isBlank()) parts.add("Handelsplatz " + order.exchangeId());
        parts.add(OrderText.state(order));
        if (order.created() != null) parts.add("vom " + time(order.created()));
        return String.join(", ", parts);
    }

    private String done(BrokerOrder order) {
        List<OrderExecution> fills = order.executions().stream().filter(this::today).toList();
        String currency = currency(order);
        return OrderText.side(order.side()) + " " + name(order) + ": " + String.join(", ", fills.stream().map(fill -> BriefingText.number(fill.quantity(), 4) + " Stück zu "
                + BriefingText.price(fill.price(), currency) + " um " + DateTimeFormatter.ofPattern("HH:mm").format(fill.time().atZone(zone))).toList());
    }

    private boolean today(OrderExecution execution) {
        return execution.time() != null && LocalDate.ofInstant(execution.time(), zone).equals(LocalDate.now(clock.withZone(zone)));
    }

    private String name(BrokerOrder order) {
        return name(instrument(order).orElse(null), order.instrumentId());
    }

    private Optional<Instrument> instrument(BrokerOrder order) {
        try {
            return order.instrumentId() == null ? Optional.empty() : market.instrument(order.instrumentId());
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /** The currency of the venue the order went to; empty while nobody says. */
    private String currency(BrokerOrder order) {
        try {
            return instrument(order).stream().flatMap(instrument -> market.listings(instrument).stream())
                    .filter(listing -> listing.exchangeId().equalsIgnoreCase(order.exchangeId())).map(Listing::currency).findFirst().orElse("");
        } catch (RuntimeException unavailable) {
            return "";
        }
    }

    // ── Words ──────────────────────────────────────────────────

    private String name(Instrument instrument, String id) {
        if (instrument == null) return id == null ? "Unbekanntes Papier" : id;
        return market.commonName(instrument) + (instrument.wkn().isBlank() ? "" : " (WKN " + instrument.wkn() + ")");
    }

    private String time(Instant time) {
        LocalDate day = LocalDate.ofInstant(time, zone);
        return (day.equals(LocalDate.now(clock.withZone(zone))) ? DateTimeFormatter.ofPattern("HH:mm") : TIME).format(time.atZone(zone));
    }

    /** Amounts to the cent; the broker sends binary fractions. */
    private static String money(BigDecimal amount, String currency) {
        return BriefingText.price(amount.setScale(2, RoundingMode.HALF_UP), currency);
    }

    private static String signed(BigDecimal amount, String currency) {
        return (amount.signum() > 0 ? "+" : "") + money(amount, currency);
    }
}
