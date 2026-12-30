package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Query;
import com.aresstack.aitrader.application.chart.ChartEvents.Source;
import com.aresstack.aitrader.application.chart.TradeActivity.Execution;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * What the user bought and sold himself: the charted security, and in the chart of a share the warrants on it as well.
 * The fills of one order are one purchase.
 */
final class TradeEvents implements Source {
    private static final DecimalFormat PIECES = new DecimalFormat("#,##0.####", DecimalFormatSymbols.getInstance(Locale.GERMANY));

    private final Supplier<List<Execution>> executions;
    private final BooleanSupplier practising;
    private final Supplier<ProductLinks> links;
    private final Opening opening;
    private final Clock clock;

    /** @param practising whether the executions belong to the practice account */
    TradeEvents(Supplier<List<Execution>> executions, BooleanSupplier practising, Supplier<ProductLinks> links, Opening opening, Clock clock) {
        this.executions = executions;
        this.practising = practising;
        this.links = links;
        this.opening = opening;
        this.clock = clock;
    }

    @Override public Set<Kind> kinds() {
        return Set.of(Kind.TRADE);
    }

    @Override public List<Event> events(Query query) {
        Instrument charted = query.instrument();
        LocalDate today = LocalDate.now(clock.withZone(EventTime.ZONE));
        Map<List<Object>, List<Execution>> orders = new LinkedHashMap<>();
        for (Execution fill : executions.get()) {
            if (fill.time() == null || fill.side() == null || fill.quantity() == null || fill.instrumentId() == null) continue;
            if (!fill.instrumentId().equals(charted.id()) && product(fill, charted) == null) continue;
            // Fills without an order's number count as one purchase when they belong to the same minute and price.
            Object order = fill.orderId() != null ? fill.orderId() : fill.time().getEpochSecond() / 60 + " " + fill.price();
            orders.computeIfAbsent(List.of(fill.instrumentId(), fill.side(), order), key -> new ArrayList<>()).add(fill);
        }
        List<Event> events = new ArrayList<>();
        orders.values().forEach(fills -> events.add(event(fills, charted, query.listing(), today)));
        return events;
    }

    /** The warrant a fill is about, when it is one on the charted share. */
    private Instrument product(Execution fill, Instrument charted) {
        var link = links.get().find(new InstrumentRef(fill.instrumentId(), "", "", ""));
        Instrument behind = link.underlying().orElse(null);
        boolean same = behind != null && (behind.id().equals(charted.id()) || !behind.isin().isBlank() && behind.isin().equalsIgnoreCase(charted.isin()));
        return same ? link.instrument() : null;
    }

    private Event event(List<Execution> fills, Instrument charted, Listing listing, LocalDate today) {
        Execution first = fills.getFirst();
        boolean bought = first.side() == OrderDraft.Side.BUY;
        BigDecimal pieces = fills.stream().map(Execution::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        Instant at = fills.stream().map(Execution::time).min(Instant::compareTo).orElseThrow();
        String price = fills.stream().allMatch(fill -> fill.price() != null) && pieces.signum() != 0
                ? " zu " + BriefingText.price(fills.stream().map(fill -> fill.price().multiply(fill.quantity())).reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(pieces, MathContext.DECIMAL64), currency(first, listing)) : "";
        Instrument product = first.instrumentId().equals(charted.id()) ? null : product(first, charted);
        String title = (practising.getAsBoolean() ? "Übungskonto: " : "") + (bought ? "gekauft, " : "verkauft, ") + PIECES.format(pieces) + " Stück" + price;
        String id = "trade-" + first.instrumentId() + "-" + first.side() + "-" + (first.orderId() != null ? first.orderId() : at.getEpochSecond());
        return new Event(id, Kind.TRADE, bought ? "K" : "V", at, EventTime.when(at, today), Character.toUpperCase(title.charAt(0)) + title.substring(1),
                product == null ? "" : product.name(), true, "Orders öffnen");
    }

    /** The broker does not name the currency of a fill; at the venue on screen it is that of the chart. */
    private static String currency(Execution fill, Listing listing) {
        if (fill.currency() != null) return fill.currency();
        return listing != null && listing.instrumentId().equals(fill.instrumentId()) && listing.exchangeId().equals(fill.exchangeId()) ? listing.currency() : "";
    }

    @Override public void open(Event event, Instrument instrument, Listing listing) {
        opening.orders();
    }
}
