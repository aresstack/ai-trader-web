package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Turns own orders, positions and executions into chart markers for one listing.
 *
 * <p>Only what can be assigned without doubt is drawn: same instrument, same venue for orders
 * and executions, same currency where one is known, positive prices and quantities, and a fill
 * time inside the loaded candles. Prices far outside the loaded price range (for example a
 * missing price factor) are left out as implausible.
 *
 * <p>What a position cost is known in the currency of the depot. On a chart in another one its line
 * stands where the price has to be today for the position to be worth what it cost, at today's exchange rate.
 *
 * <p>Following the original Pro-Trader ("Open Orders", "Open Position", "Trade Circles"),
 * orders of one kind and side at one price form one line with their summed open quantity,
 * all positions of the instrument form one line at their weighted average entry price, and
 * executions of one side at one price within one candle form one marker.
 *
 * <p>An order whose type is not confirmed by the broker ({@code type == null}) still shows the
 * prices it reports: its limit as a limit line, its stop as a stop line. Nothing is guessed
 * beyond those prices. When the order data is {@linkplain TradeActivity#ordersStale() stale},
 * order lines and executions are marked {@linkplain TradeMarker#stale() stale}.
 */
public final class ChartTradeMarkers {
    /** Order states that still wait in the market and therefore have a meaningful price line. */
    public static final Set<OrderLifecycleStatus> OPEN = EnumSet.of(
            OrderLifecycleStatus.ACTIVE, OrderLifecycleStatus.ACCEPTED, OrderLifecycleStatus.UNTRIGGERED);
    /** A marker price must lie within this factor of the loaded candle range. */
    static final double PLAUSIBLE_FACTOR = 5;

    private final CurrencyRates rates;

    /** Positions are drawn on charts in the currency of the depot only. */
    public ChartTradeMarkers() {
        this(CurrencyRates.none());
    }

    public ChartTradeMarkers(CurrencyRates rates) {
        this.rates = Objects.requireNonNull(rates, "rates");
    }

    public List<TradeMarker> markers(Listing listing, TradeActivity activity, TradeLayers layers,
                                     List<Candle> candles, AggregationPeriod period) {
        Objects.requireNonNull(layers, "layers");
        if (listing == null || activity == null || candles == null || candles.isEmpty() || !layers.any()) {
            return List.of();
        }
        double[] range = priceRange(candles);
        List<TradeMarker> result = new ArrayList<>();
        if (layers.positions()) position(listing, activity.positions(), range).ifPresent(result::add);
        boolean stale = activity.ordersStale();
        if (layers.orders()) result.addAll(orders(listing, activity.orders(), range, stale));
        if (layers.executions()) {
            result.addAll(executions(listing, activity.executions(), range, candles, period, stale));
        }
        return List.copyOf(result);
    }

    /** One line at the size-weighted average entry of all positions, in the listing's currency. */
    private java.util.Optional<TradeMarker> position(Listing listing, List<TradeActivity.Position> positions,
                                                     double[] range) {
        BigDecimal size = BigDecimal.ZERO;
        BigDecimal cost = BigDecimal.ZERO;
        List<Object> sources = new ArrayList<>();
        for (TradeActivity.Position position : positions) {
            java.util.Optional<BigDecimal> entry = entry(listing, position);
            if (entry.isEmpty()) continue;
            size = size.add(position.quantity());
            cost = cost.add(entry.get().multiply(position.quantity()));
            sources.add(position);
        }
        if (size.signum() == 0) return java.util.Optional.empty();
        BigDecimal average = cost.divide(size, java.math.MathContext.DECIMAL64);
        if (!plausible(average, range)) return java.util.Optional.empty();
        OrderDraft.Side side = size.signum() > 0 ? OrderDraft.Side.BUY : OrderDraft.Side.SELL;
        return java.util.Optional.of(new TradeMarker(TradeMarker.Kind.POSITION_ENTRY, side, average, size.abs(), -1, sources));
    }

    /** What a piece cost, in the listing's currency; empty for another security, without a price or without an exchange rate. */
    private java.util.Optional<BigDecimal> entry(Listing listing, TradeActivity.Position position) {
        if (position == null || !listing.instrumentId().equals(position.instrumentId())) return java.util.Optional.empty();
        if (position.quantity() == null || position.quantity().signum() == 0) return java.util.Optional.empty();
        if (position.averageCost() == null || position.averageCost().signum() <= 0) return java.util.Optional.empty();
        // Average cost is not venue-bound, but only comparable in the listing's own currency.
        if (blank(position.currency()) || blank(listing.currency())) return java.util.Optional.empty();
        if (listing.currency().equalsIgnoreCase(position.currency())) return java.util.Optional.of(position.averageCost());
        return rates.rate(position.currency(), listing.currency()).map(rate -> rate.convert(position.averageCost()))
                .map(price -> price.setScale(price.compareTo(BigDecimal.ONE) < 0 ? 4 : 2, java.math.RoundingMode.HALF_UP));
    }

    private List<TradeMarker> orders(Listing listing, List<TradeActivity.Order> orders, double[] range,
                                     boolean stale) {
        Map<List<Object>, Group> groups = new LinkedHashMap<>();
        for (TradeActivity.Order order : orders) {
            if (order == null || order.status() == null || !OPEN.contains(order.status())) continue;
            if (!sameVenue(listing, order.instrumentId(), order.exchangeId(), order.currency())) continue;
            if (order.side() == null || !positiveOrMissing(order.quantity())) continue;
            if (order.type() == null) {
                // Type unknown: show only the prices the broker reported.
                if (order.stop() != null) addLine(groups, TradeMarker.Kind.STOP_ORDER, order, order.stop(), range);
                if (order.limit() != null) addLine(groups, TradeMarker.Kind.LIMIT_ORDER, order, order.limit(), range);
                continue;
            }
            switch (order.type()) {
                case LIMIT -> addLine(groups, TradeMarker.Kind.LIMIT_ORDER, order, order.limit(), range);
                case STOP -> addLine(groups, TradeMarker.Kind.STOP_ORDER, order, order.stop(), range);
                case STOP_LIMIT -> {
                    addLine(groups, TradeMarker.Kind.STOP_ORDER, order, order.stop(), range);
                    addLine(groups, TradeMarker.Kind.LIMIT_ORDER, order, order.limit(), range);
                }
                case MARKET -> { }
            }
        }
        return groups.values().stream().map(group -> group.marker(-1, stale)).toList();
    }

    private static void addLine(Map<List<Object>, Group> groups, TradeMarker.Kind kind, TradeActivity.Order order,
                                BigDecimal price, double[] range) {
        if (!plausible(price, range)) return;
        groups.computeIfAbsent(List.of(kind, order.side(), price.stripTrailingZeros()),
                key -> new Group(kind, order.side(), price)).add(order.quantity(), order);
    }

    private List<TradeMarker> executions(Listing listing, List<TradeActivity.Execution> executions, double[] range,
                                         List<Candle> candles, AggregationPeriod period, boolean stale) {
        Map<List<Object>, Group> groups = new LinkedHashMap<>();
        Map<List<Object>, Integer> indices = new LinkedHashMap<>();
        for (TradeActivity.Execution execution : executions) {
            if (execution == null || execution.side() == null || execution.time() == null) continue;
            if (!sameVenue(listing, execution.instrumentId(), execution.exchangeId(), execution.currency())) continue;
            if (execution.quantity() == null || execution.quantity().signum() <= 0) continue;
            if (!plausible(execution.price(), range)) continue;
            int index = candleIndex(candles, execution.time(), period);
            if (index < 0) continue;
            List<Object> key = List.of(index, execution.side(), execution.price().stripTrailingZeros());
            groups.computeIfAbsent(key, ignored -> new Group(TradeMarker.Kind.EXECUTION, execution.side(),
                    execution.price())).add(execution.quantity(), execution);
            indices.put(key, index);
        }
        List<TradeMarker> result = new ArrayList<>();
        groups.forEach((key, group) -> result.add(group.marker(indices.get(key), stale)));
        return result;
    }

    /** Items merged into one marker; a missing quantity makes the total unknown. */
    private static final class Group {
        private final TradeMarker.Kind kind;
        private final OrderDraft.Side side;
        private final BigDecimal price;
        private final List<Object> sources = new ArrayList<>();
        private BigDecimal quantity = BigDecimal.ZERO;

        Group(TradeMarker.Kind kind, OrderDraft.Side side, BigDecimal price) {
            this.kind = kind;
            this.side = side;
            this.price = price;
        }

        void add(BigDecimal amount, Object source) {
            quantity = quantity == null || amount == null ? null : quantity.add(amount);
            sources.add(source);
        }

        TradeMarker marker(int candleIndex, boolean stale) {
            return new TradeMarker(kind, side, price, quantity, candleIndex, sources, stale);
        }
    }

    /**
     * The candle whose interval contains {@code time}: the last candle starting at or before it.
     * Times before the first candle or after the end of the last interval are outside the chart.
     */
    public static int candleIndex(List<Candle> candles, Instant time, AggregationPeriod period) {
        if (candles == null || candles.isEmpty() || time == null) return -1;
        if (time.isBefore(candles.get(0).time())) return -1;
        int low = 0;
        int high = candles.size() - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (candles.get(middle).time().isAfter(time)) high = middle - 1;
            else low = middle;
        }
        if (low == candles.size() - 1) {
            Instant end = candles.get(low).time().plus(length(period));
            if (!time.isBefore(end)) return -1;
        }
        return low;
    }

    private static Duration length(AggregationPeriod period) {
        if (period == null) return Duration.ofMinutes(5);
        return switch (period) {
            case ONE_SECOND -> Duration.ofSeconds(1);
            case ONE_MINUTE -> Duration.ofMinutes(1);
            case FIVE_MINUTES -> Duration.ofMinutes(5);
            case FIFTEEN_MINUTES -> Duration.ofMinutes(15);
            case THIRTY_MINUTES -> Duration.ofMinutes(30);
            case ONE_HOUR -> Duration.ofHours(1);
            case ONE_DAY -> Duration.ofDays(1);
        };
    }

    private static boolean sameVenue(Listing listing, String instrumentId, String exchangeId, String currency) {
        if (!listing.instrumentId().equals(instrumentId)) return false;
        if (blank(exchangeId) || !listing.exchangeId().equals(exchangeId)) return false;
        return blank(currency) || blank(listing.currency()) || listing.currency().equalsIgnoreCase(currency);
    }

    private static boolean positiveOrMissing(BigDecimal value) {
        return value == null || value.signum() > 0;
    }

    private static boolean plausible(BigDecimal price, double[] range) {
        if (price == null || price.signum() <= 0) return false;
        double value = price.doubleValue();
        return value >= range[0] / PLAUSIBLE_FACTOR && value <= range[1] * PLAUSIBLE_FACTOR;
    }

    private static double[] priceRange(List<Candle> candles) {
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (Candle candle : candles) {
            low = Math.min(low, candle.low().doubleValue());
            high = Math.max(high, candle.high().doubleValue());
        }
        return new double[] {low, high};
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
