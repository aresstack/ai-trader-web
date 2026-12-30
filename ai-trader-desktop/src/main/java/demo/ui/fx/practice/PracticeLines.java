package demo.ui.fx.practice;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.PriceLines.Kind;
import com.aresstack.aitrader.application.chart.PriceLines.Line;
import com.aresstack.aitrader.application.chart.TradeLayers;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import demo.ui.fx.OrderFlow;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.OrderText;
import javafx.beans.value.ChangeListener;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The chosen practice account in the charts: what a position was bought at, and its open orders with stop and
 * target, each marked "Übung". An order's line can be dragged; that changes the order, confirmed in the same
 * way as every other practice order. The chart's own switches for orders and entry prices count here too.
 */
final class PracticeLines implements PriceLines.Source, AutoCloseable {
    private static final String LIMIT = ":limit";
    private static final String STOP = ":stop";

    private final PracticeDesk desk;
    private final AccountOverviewController accounts;
    private final Supplier<TradeLayers> layers;
    private final PriceLines lines;
    private final CurrencyRates rates;
    private final Supplier<OrderFlow> flows;
    private final Consumer<String> problem;
    /** Where a line was dragged to, by its id, until the change is confirmed or given up. */
    private final Map<String, BigDecimal> moving = new ConcurrentHashMap<>();
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final ChangeListener<AccountId> chosen;

    /**
     * @param layers  which of orders and entry prices the charts show
     * @param rates   for a chart in another currency than the one that was paid in
     * @param flows   a new order operation with the usual questions
     * @param problem told in German why an order could not be changed
     */
    PracticeLines(PracticeDesk desk, AccountOverviewController accounts, Supplier<TradeLayers> layers, PriceLines lines,
                  CurrencyRates rates, Supplier<OrderFlow> flows, Consumer<String> problem) {
        this.desk = desk;
        this.accounts = accounts;
        this.layers = layers;
        this.lines = lines;
        this.rates = rates;
        this.flows = flows;
        this.problem = problem;
        subscriptions.add(lines.register(this));
        subscriptions.add(desk.broker().onReport(account -> {
            if (account.equals(accounts.selectedProperty().get())) lines.changed();
        }));
        chosen = (observable, before, now) -> lines.changed();
        accounts.selectedProperty().addListener(chosen);
        subscriptions.add(() -> accounts.selectedProperty().removeListener(chosen));
    }

    @Override public List<Line> lines(Instrument instrument, Listing listing) {
        AccountId account = accounts.selectedProperty().get();
        PracticeBroker broker = desk.broker();
        if (listing == null || !accounts.practising() || !broker.accounts().contains(account)) return List.of();
        TradeLayers shown = layers.get();
        List<Line> found = new ArrayList<>();
        if (shown.positions()) {
            for (PracticePosition position : broker.positions(account)) {
                if (position.instrument().id().equals(instrument.id())) bought(position, listing, rates).ifPresent(found::add);
            }
        }
        if (shown.orders()) {
            boolean own = desk.own(account);
            for (PracticeOrder order : broker.practiceOrders(account)) {
                PracticeOrder.Terms terms = order.terms();
                if (order.open() && terms.listing().instrumentId().equals(instrument.id()) && terms.listing().currency().equals(listing.currency())) {
                    add(found, order, listing, own);
                }
            }
        }
        return found;
    }

    /** What was paid; on a chart in another currency at today's exchange rate, with the real price beside it. */
    static Optional<Line> bought(PracticePosition position, Listing chart, CurrencyRates rates) {
        if (position.entry() == null) return Optional.empty();
        String pieces = "Übung: " + OrderText.quantity(position.quantity()) + " Stück", currency = position.listing().currency();
        if (currency.equals(chart.currency())) return Optional.of(new Line("position", Kind.ENTRY, position.entry(), pieces, false));
        return rates.rate(currency, chart.currency()).map(rate -> rate.convert(position.entry()))
                .map(price -> new Line("position", Kind.ENTRY, price.setScale(price.compareTo(BigDecimal.ONE) < 0 ? 4 : 2, RoundingMode.HALF_UP),
                        pieces + " zu " + OrderText.price(position.entry()) + " " + currency, false));
    }

    private void add(List<Line> found, PracticeOrder order, Listing chart, boolean own) {
        PracticeOrder.Terms terms = order.terms();
        boolean buy = terms.side() == OrderDraft.Side.BUY;
        String rest = " " + OrderText.quantity(terms.quantity()) + (order.state() == PracticeOrder.State.DORMANT ? " nach Kauf" : "")
                + (terms.listing().exchangeId().equals(chart.exchangeId()) ? "" : " (" + terms.listing().venue() + ")");
        boolean trailing = terms.type() == OrderDraft.Type.TRAILING_STOP;
        // Once a stop-limit order has gone off, only its limit counts.
        boolean released = terms.type() == OrderDraft.Type.STOP_LIMIT && order.triggered();
        BigDecimal stop = trailing ? order.trailingStop() : released ? null : terms.stop();
        BigDecimal limit = terms.type() == OrderDraft.Type.STOP_LIMIT && !released ? null : terms.limit();
        if (limit != null) found.add(line(order.id() + LIMIT, buy ? Kind.ORDER : Kind.TARGET, limit, (buy ? "Übung: Kauf" : "Übung: Ziel") + rest, own));
        if (stop != null) {
            found.add(line(order.id() + STOP, buy ? Kind.ORDER : Kind.STOP, stop,
                    (buy ? "Übung: Stop-Kauf" : trailing ? "Übung: Trailing-Stopp" : "Übung: Stopp") + rest, own && !trailing));
        }
    }

    private Line line(String id, Kind kind, BigDecimal price, String label, boolean movable) {
        return new Line(id, kind, moving.getOrDefault(id, price), label, movable);
    }

    @Override public void moved(Line line, Instrument instrument, Listing listing, BigDecimal price) {
        AccountId account = accounts.selectedProperty().get();
        if (!desk.own(account)) return;
        boolean limit = line.id().endsWith(LIMIT);
        String id = line.id().substring(0, line.id().length() - (limit ? LIMIT : STOP).length());
        PracticeOrder order = desk.broker().practiceOrders(account).stream().filter(entry -> entry.id().equals(id) && entry.open()).findFirst().orElse(null);
        BrokerOrder reported = desk.broker().order(account, id).orElse(null);
        if (order == null || reported == null) return;
        moving.put(line.id(), price);
        flows.get().onAccepted(result -> settled(line.id())).onRefused(reason -> {
            settled(line.id());
            if (!reason.isBlank()) problem.accept(reason);
        }).change(reported, limit ? new OrderChange(null, price, null, null) : new OrderChange(null, followingLimit(order, price), price, null));
    }

    /** The limit of a stop-limit order keeps its distance to the stop. */
    private static BigDecimal followingLimit(PracticeOrder order, BigDecimal stop) {
        PracticeOrder.Terms terms = order.terms();
        if (terms.type() != OrderDraft.Type.STOP_LIMIT) return null;
        BigDecimal limit = terms.limit().add(stop.subtract(terms.stop()));
        return limit.signum() > 0 ? limit : null;
    }

    private void settled(String id) {
        moving.remove(id);
        lines.changed();
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
    }
}
