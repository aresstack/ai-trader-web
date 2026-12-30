package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.OrderFilter;
import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.Kept;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayLine.Trend;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.PortfolioSummary;
import com.aresstack.aitrader.domain.PositionValuation;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * A depot at a glance: its value, what today and all in all brought, the strongest and the weakest holding, what is
 * close to its stop or knock-out, which warrant ends soon, and the open orders. The user's own depot and the practice
 * account are two cards of this class, so that nobody takes one for the other.
 */
public final class DepotCard implements TodayCard {
    public static final String KEY = "depot";
    /** A stop this close, in percent of the price, is worth a word. */
    private static final double NEAR = 5;
    /** A knock-out ends the holding for good, so the warning comes earlier. */
    private static final double NEAR_KNOCK_OUT = 10;
    /** A product that ends within so many days loses its time value fast. */
    private static final int ENDS_SOON = 30;

    private final String key;
    private final String title;
    private final String meaning;
    private final int behind;
    private final boolean broker;
    private final PanelKind window;
    private final DepotSource source;
    private final TodayInstruments instruments;
    private final TodayQuotes quotes;
    private final Underlyings underlyings;
    private final ValueAccountPositions valuation = new ValueAccountPositions();

    /** The user's own depot at the broker. */
    public DepotCard(DepotSource source, TodayInstruments instruments, TodayQuotes quotes, Underlyings underlyings) {
        this(KEY, "Mein Depot", "Dein echtes Depot beim Broker: Wert der Wertpapiere ohne das Guthaben auf dem Konto.", 0, true, PanelKind.PORTFOLIO,
                source, instruments, quotes, underlyings);
    }

    /**
     * @param behind so many places behind the own depot
     * @param broker the depot itself comes from the broker; the prices always do
     * @param window where its heading leads
     */
    public DepotCard(String key, String title, String meaning, int behind, boolean broker, PanelKind window, DepotSource source,
                     TodayInstruments instruments, TodayQuotes quotes, Underlyings underlyings) {
        this.key = Objects.requireNonNull(key, "key");
        this.title = Objects.requireNonNull(title, "title");
        this.meaning = meaning;
        this.behind = behind;
        this.broker = broker;
        this.window = window;
        this.source = Objects.requireNonNull(source, "source");
        this.instruments = Objects.requireNonNull(instruments, "instruments");
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.underlyings = Objects.requireNonNull(underlyings, "underlyings");
    }

    @Override public String key() { return key; }
    @Override public String title() { return title; }
    @Override public String meaning() { return meaning; }
    @Override public TodayTarget target() { return TodayTarget.window(window); }
    @Override public boolean needsBroker() { return broker; }
    @Override public Duration every(DayPhase phase) { return Duration.ofSeconds(phase == DayPhase.WEEKEND ? 20 : 3); }
    @Override public void watched(boolean open) { quotes.watched(key, open); }

    @Override public int rank(DayPhase phase) {
        return behind + switch (phase) {
            case TRADING -> 10;
            case EVENING -> 30;
            case MORNING -> 50;
            case WEEKEND -> 40;
        };
    }

    /**
     * One holding with everything known about it.
     *
     * @param change its own change of the day in percent
     * @param gained the same in money of the depot
     * @param behind what a derivative follows; null for a share
     */
    private record Holding(PositionValuation value, Double change, Double gained, Instant at, Underlyings.Behind behind) {
        String name() {
            return TodayText.name(value.displayName());
        }

        /** The name of the share behind a warrant; empty for a share. */
        String follows() {
            return behind == null || behind.instrument() == null ? "" : TodayText.name(behind.instrument().name());
        }
    }

    @Override public TodayContent load(TodayMoment moment) {
        DepotSource.Depot depot = source.read().orElse(null);
        if (depot == null) return TodayContent.PENDING;
        List<AccountPosition> held = depot.positions().stream().filter(position -> position.quantity() != null && position.quantity().signum() != 0).toList();
        List<Listing> listings = new ArrayList<>();
        boolean pending = false;
        for (AccountPosition position : held) {
            Kept<TodayInstruments.Found> found = instruments.byIds(List.of(position.instrumentId()));
            found.get().ifPresent(value -> {
                listings.add(value.listing());
                underlyings.of(value.instrument()).map(Underlyings.Behind::listing).ifPresent(listings::add);
            });
            pending |= found.pending();
        }
        depot.levels().stream().map(DepotSource.Level::measured).filter(Objects::nonNull).forEach(listings::add);
        Map<ListingId, MarketDataSnapshot> prices = quotes.want(key, listings);
        pending |= quotes.pending(listings);

        List<Holding> holdings = new ArrayList<>();
        for (AccountPosition position : held) {
            TodayInstruments.Found found = instruments.byIds(List.of(position.instrumentId())).get().orElse(null);
            holdings.add(holding(position, depot.currency(), found, found == null ? null : prices.get(found.listing().id()), moment.now()));
        }
        List<TodayLine> lines = new ArrayList<>();
        extremes(holdings, prices, lines);
        near(depot, holdings, prices).ifPresent(lines::add);
        ending(holdings, moment.today()).ifPresent(lines::add);
        orders(depot).ifPresent(lines::add);
        if (holdings.isEmpty() && lines.isEmpty() && (depot.value() == null || depot.value().signum() == 0)) {
            return TodayContent.nothing("Noch keine Werte im Depot.").pending(pending);
        }
        return TodayContent.of(lines).head(head(depot, holdings, moment)).pending(pending);
    }

    private Holding holding(AccountPosition position, String currency, TodayInstruments.Found found, MarketDataSnapshot quote, Instant now) {
        PositionValuation value = valuation.value(position, currency, found == null ? null : found.instrument(), found == null ? null : found.listing(), quote, now);
        OptionalDouble change = TodayQuotes.change(quote);
        Double gained = null;
        BigDecimal price = TodayQuotes.price(quote).orElse(null);
        BigDecimal factor = found == null ? null : found.listing().priceFactor() == null ? found.instrument().priceFactor() : found.listing().priceFactor();
        // Money of another currency is not converted here; the head says how many holdings are left out.
        if (change.isPresent() && price != null && factor != null && currency.equalsIgnoreCase(found.listing().currency())) {
            gained = price.subtract(quote.previousClose().orElseThrow()).multiply(position.quantity()).multiply(factor).doubleValue();
        }
        return new Holding(value, change.isPresent() ? change.getAsDouble() : null, gained, TodayQuotes.time(quote).orElse(null),
                found == null ? null : underlyings.of(found.instrument()).orElse(null));
    }

    private TodayLine head(DepotSource.Depot depot, List<Holding> holdings, TodayMoment moment) {
        Double value = depot.value() == null ? null : depot.value().doubleValue();
        if (value == null && !holdings.isEmpty() && holdings.stream().allMatch(holding -> holding.value().marketValue() != null)) {
            value = holdings.stream().mapToDouble(holding -> holding.value().marketValue().doubleValue()).sum();
        }
        TodayLine head = TodayLine.of("value", depot.name()).value(value == null ? "" : TodayText.money(value, depot.currency())).to(TodayTarget.window(window));
        List<String> detail = new ArrayList<>();
        List<Holding> moved = holdings.stream().filter(holding -> holding.gained() != null).toList();
        if (!moved.isEmpty()) {
            double gained = moved.stream().mapToDouble(Holding::gained).sum();
            String day = day(moved, moment);
            double before = value == null ? 0 : value - gained;
            String percent = before > 0 ? " (" + TodayText.percent(gained / before * 100) + ")" : "";
            head = head.change(TodayText.gain(gained, depot.currency()) + percent, Trend.of(before > 0 ? gained / before * 100 : gained)).lead(day);
            if (moved.size() < holdings.size()) {
                int without = holdings.size() - moved.size();
                detail.add(TodayText.capital(day) + ": ohne " + (without == 1 ? "einen Wert, für den" : without + " Werte, für die") + " kein Kurs in " + depot.currency() + " vorliegt.");
            }
        }
        PortfolioSummary all = valuation.summarize(holdings.stream().map(Holding::value).toList(), depot.currency());
        if (!holdings.isEmpty() && all.unrealisedProfit().isPresent()) {
            head = head.note("Gesamt " + TodayText.gain(all.unrealisedProfit().get().doubleValue(), depot.currency())
                    + all.unrealisedProfitPercent().map(percent -> " (" + TodayText.percent(percent.doubleValue()) + ")").orElse(""));
            detail.add("Gesamt: Gewinn oder Verlust seit dem Kauf der Werte, die noch im Depot sind.");
        }
        return head.detail(String.join("\n", detail));
    }

    /** "heute", or the day the prices are from. */
    private static String day(List<Holding> holdings, TodayMoment moment) {
        LocalDate day = holdings.stream().map(Holding::at).filter(Objects::nonNull).max(Comparator.naturalOrder())
                .map(at -> at.atZone(TodayMoment.ZONE).toLocalDate()).orElse(moment.lastTradingDay());
        return TodayText.ago(day, moment.today());
    }

    private void extremes(List<Holding> holdings, Map<ListingId, MarketDataSnapshot> prices, List<TodayLine> lines) {
        List<Holding> moved = holdings.stream().filter(holding -> holding.change() != null).sorted(Comparator.comparingDouble(Holding::change).reversed()).toList();
        if (moved.isEmpty()) return;
        if (moved.size() == 1) {
            lines.add(line("best", "", moved.get(0), prices));
            return;
        }
        lines.add(line("best", "Stärkster", moved.get(0), prices));
        lines.add(line("worst", "Schwächster", moved.get(moved.size() - 1), prices));
    }

    private TodayLine line(String key, String lead, Holding holding, Map<ListingId, MarketDataSnapshot> prices) {
        PositionValuation value = holding.value();
        TodayLine line = TodayLine.of(key, holding.name()).lead(lead).own(true)
                .value(TodayText.price(value.lastPrice(), value.listing() == null ? "" : value.listing().currency()))
                .change(TodayText.percent(holding.change()), Trend.of(holding.change()));
        List<String> detail = new ArrayList<>(List.of(value.displayName()));
        if (value.unrealisedProfitPercent() != null) {
            detail.add("Seit dem Kauf " + TodayText.percent(value.unrealisedProfitPercent().doubleValue()) + ", das sind "
                    + TodayText.gain(value.unrealisedProfit().doubleValue(), value.currency()) + ".");
        }
        if (!holding.follows().isEmpty()) {
            // A warrant moves because the share behind it does.
            OptionalDouble change = holding.behind().listing() == null ? OptionalDouble.empty() : TodayQuotes.change(prices.get(holding.behind().listing().id()));
            line = line.note(holding.follows() + (change.isPresent() ? " " + TodayText.percent(change.getAsDouble()) : ""));
            detail.add(situation(holding).orElse("Der Schein folgt dem Kurs von " + holding.follows() + "."));
        }
        line = line.detail(String.join("\n", detail));
        return value.instrument() == null ? line : line.to(TodayTarget.chart(value.instrument(), value.listing()));
    }

    private Optional<String> situation(Holding holding) {
        return holding.value().instrument() == null ? Optional.empty() : underlyings.situation(holding.value().instrument());
    }

    /** The product whose last day comes next, as long as it is soon. */
    private Optional<TodayLine> ending(List<Holding> holdings, LocalDate today) {
        List<Holding> soon = holdings.stream().filter(holding -> holding.behind() != null && holding.behind().expiry() != null
                        && !holding.behind().expiry().isBefore(today) && !holding.behind().expiry().isAfter(today.plusDays(ENDS_SOON)))
                .sorted(Comparator.comparing(holding -> holding.behind().expiry())).toList();
        if (soon.isEmpty()) return Optional.empty();
        Holding first = soon.get(0);
        LocalDate day = first.behind().expiry();
        long days = java.time.temporal.ChronoUnit.DAYS.between(today, day);
        List<String> detail = new ArrayList<>();
        for (Holding holding : soon) detail.add(holding.name() + ": letzter Tag " + TodayText.day(holding.behind().expiry()));
        detail.add(situation(first).orElse("Je näher das Ende, desto schneller verliert ein Optionsschein an Wert, auch wenn sich die Aktie nicht bewegt."));
        TodayLine line = TodayLine.of("ending", first.name()).lead("Läuft aus").own(true).value(days == 0 ? "heute" : days == 1 ? "morgen" : "in " + days + " Tagen")
                .note(soon.size() == 1 ? "" : soon.size() == 2 ? "und ein weiterer" : "und " + (soon.size() - 1) + " weitere").detail(String.join("\n", detail));
        return Optional.of(first.value().instrument() == null ? line : line.to(TodayTarget.chart(first.value().instrument(), first.value().listing())));
    }

    /** The holding whose stop or knock-out is closest, as long as it is close. */
    private Optional<TodayLine> near(DepotSource.Depot depot, List<Holding> holdings, Map<ListingId, MarketDataSnapshot> prices) {
        record Close(Holding holding, String word, double left, String detail, double limit) {
        }
        List<Close> all = new ArrayList<>();
        for (Holding holding : holdings) {
            String id = holding.value().position().instrumentId();
            Double price = holding.value().lastPrice() == null ? null : holding.value().lastPrice().doubleValue();
            String currency = holding.value().listing() == null ? "" : holding.value().listing().currency();
            for (BrokerOrder order : depot.orders()) {
                if (price == null || !id.equals(order.instrumentId()) || order.side() != OrderDraft.Side.SELL || order.stop() == null
                        || !OrderFilter.OPEN.matches(order)) continue;
                all.add(new Close(holding, "Stopp", (price - order.stop().doubleValue()) / price * 100,
                        "Dein Verkauf wird bei " + TodayText.price(order.stop(), currency) + " ausgelöst, der Kurs steht bei "
                                + TodayText.price(holding.value().lastPrice(), currency) + ".", NEAR));
            }
            List<DepotSource.Level> levels = new ArrayList<>(depot.levels());
            Underlyings.Behind behind = holding.behind();
            if (behind != null && behind.barrier() != null && behind.listing() != null) levels.add(new DepotSource.Level(id, "Knock-out", behind.barrier(), behind.listing()));
            for (DepotSource.Level level : levels) {
                if (!id.equals(level.instrumentId()) || level.price() == null) continue;
                Double measured = level.measured() == null ? price : TodayQuotes.price(prices.get(level.measured().id())).map(BigDecimal::doubleValue).orElse(null);
                if (measured == null || measured <= 0) continue;
                String unit = level.measured() == null ? currency : level.measured().currency();
                all.add(new Close(holding, level.word(), Math.abs(measured - level.price().doubleValue()) / measured * 100,
                        level.word() + " bei " + TodayText.price(level.price(), unit) + ", " + (level.measured() == null ? "der Kurs" : "der Basiswert") + " steht bei "
                                + TodayText.price(BigDecimal.valueOf(measured), unit) + ".", NEAR_KNOCK_OUT));
            }
        }
        return all.stream().filter(close -> close.left() <= close.limit()).min(Comparator.comparingDouble(close -> close.left() / close.limit())).map(close -> {
            PositionValuation value = close.holding().value();
            TodayLine line = TodayLine.of("near", close.holding().name()).lead("Nah am " + close.word()).own(true)
                    .value(close.left() <= 0 ? "erreicht" : "noch " + TodayText.number(close.left(), 1) + " %").detail(close.detail());
            return value.instrument() == null ? line : line.to(TodayTarget.chart(value.instrument(), value.listing()));
        });
    }

    private Optional<TodayLine> orders(DepotSource.Depot depot) {
        List<BrokerOrder> open = depot.orders().stream().filter(OrderFilter.OPEN::matches).toList();
        if (open.isEmpty()) return Optional.empty();
        List<String> words = new ArrayList<>();
        for (BrokerOrder order : open) {
            if (order.instrumentId() == null) continue;
            String name = instruments.byIds(List.of(order.instrumentId())).get().map(found -> TodayText.name(found.instrument().name())).orElse(order.instrumentId());
            words.add((order.side() == OrderDraft.Side.SELL ? "Verkauf " : order.side() == OrderDraft.Side.BUY ? "Kauf " : "") + name);
        }
        return Optional.of(TodayLine.of("orders", open.size() == 1 ? "Eine offene Order" : open.size() + " offene Orders").own(true)
                .note(words.isEmpty() ? "" : words.get(0) + (words.size() > 1 ? " und " + (words.size() - 1) + " weitere" : "")).detail(String.join("\n", words))
                .to(TodayTarget.window(window == PanelKind.PORTFOLIO ? PanelKind.ORDERS : window)));
    }
}
