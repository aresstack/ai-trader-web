package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.OrderFilter;
import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.depot.DepotDays;
import com.aresstack.aitrader.application.depot.DepotDays.Held;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayLine.Trend;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayStore;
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
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.practice.PracticeDay;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.stream.Collectors;

/**
 * A depot at a glance: its value, what today and all in all brought, the strongest and the weakest holding, what is
 * close to its stop or knock-out, which warrant ends soon, and the open orders. The user's own depot and the practice
 * account are two cards of this class, so that nobody takes one for the other.
 */
public final class DepotCard implements TodayCard {
    public static final String KEY = "depot";
    /** The key of the practice account's card. Both keys also name the depot in the targets of their lines. */
    public static final String PRACTICE = "practice";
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
    private final DepotSource source;
    private final TodayQuotes quotes;
    private final Underlyings underlyings;
    private final DepotDays days;
    private final ValueAccountPositions valuation;

    /** The user's own depot at the broker. */
    public DepotCard(DepotSource source, TodayInstruments instruments, TodayQuotes quotes, DayCourses courses, Underlyings underlyings, CurrencyRates rates) {
        this(KEY, "Mein Depot", "Dein echtes Depot beim Broker: Wert der Wertpapiere ohne das Guthaben auf dem Konto.", 0, source, instruments, quotes, courses, underlyings, rates);
    }

    /** The practice account, behind what the real money needs. */
    public static DepotCard practice(DepotSource source, TodayInstruments instruments, TodayQuotes quotes, DayCourses courses, Underlyings underlyings,
                                     CurrencyRates rates) {
        return new DepotCard(PRACTICE, "Übungskonto", "Handeln mit Spielgeld: Guthaben und Werte des Übungskontos zusammen. Nichts davon ist echtes Geld.", 22,
                source, instruments, quotes, courses, underlyings, rates);
    }

    private DepotCard(String key, String title, String meaning, int behind, DepotSource source, TodayInstruments instruments, TodayQuotes quotes,
                      DayCourses courses, Underlyings underlyings, CurrencyRates rates) {
        this.key = key;
        this.title = title;
        this.meaning = meaning;
        this.behind = behind;
        this.source = Objects.requireNonNull(source, "source");
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.underlyings = Objects.requireNonNull(underlyings, "underlyings");
        this.days = new DepotDays(instruments, quotes, courses, underlyings, rates);
        this.valuation = new ValueAccountPositions(rates);
    }

    @Override public String key() { return key; }
    @Override public String title() { return title; }
    @Override public String meaning() { return meaning; }
    /** The depot window shows one depot at a time; the reference says which. */
    @Override public TodayTarget target() { return TodayTarget.in(PanelKind.PORTFOLIO, key); }
    @Override public boolean needsBroker() { return true; }
    @Override public Duration every(DayPhase phase) { return Duration.ofSeconds(phase == DayPhase.WEEKEND ? 20 : 3); }
    @Override public void watched(boolean open) { quotes.watched(key, open); }

    @Override public int rank(DayPhase phase) {
        return behind + switch (phase) {
            case TRADING -> 10;
            // The American exchanges are open: what the user holds moves on.
            case EVENING -> 15;
            case MORNING -> 50;
            case WEEKEND -> 40;
        };
    }

    @Override public TodayContent load(TodayMoment moment) {
        return load(moment, true);
    }

    private TodayContent load(TodayMoment moment, boolean online) {
        DepotSource.Depot depot = source.read().orElse(null);
        if (depot == null) return TodayContent.PENDING;
        if (depot == DepotSource.Depot.UNUSED) return TodayContent.NOTHING;
        DepotDays.Reading reading = days.read(depot, key, moment);
        List<Held> holdings = reading.holdings();
        Map<ListingId, MarketDataSnapshot> prices = reading.prices();
        boolean pending = reading.pending();
        List<TodayLine> lines = new ArrayList<>();
        extremes(holdings, prices, lines);
        near(depot, holdings, prices).ifPresent(lines::add);
        ending(holdings, moment.today()).ifPresent(lines::add);
        orders(depot).ifPresent(lines::add);
        if (holdings.isEmpty() && lines.isEmpty() && (depot.value() == null || depot.value().signum() == 0)) {
            return TodayContent.nothing("Noch keine Werte im Depot.").pending(pending);
        }
        return TodayContent.of(lines).head(head(depot, holdings, moment, online)).pending(pending);
    }

    /** The practice account keeps its books on this computer; the depot of the broker can only be read there. */
    @Override public Optional<TodayStore.Stored> offline(TodayMoment moment) {
        return source.read().filter(depot -> depot.course() != null || depot == DepotSource.Depot.UNUSED).map(depot -> new TodayStore.Stored(load(moment, false).pending(false), null));
    }

    private static String name(Held holding) {
        return TodayText.name(holding.value().displayName());
    }

    /** The name of the share behind a warrant; empty for a share. */
    private static String follows(Held holding) {
        return holding.behind() == null || holding.behind().instrument() == null ? "" : TodayText.name(holding.behind().instrument().name());
    }

    private TodayLine head(DepotSource.Depot depot, List<Held> holdings, TodayMoment moment, boolean online) {
        Double value = depot.value() == null ? null : depot.value().doubleValue();
        if (value == null && !holdings.isEmpty() && holdings.stream().allMatch(holding -> holding.value().marketValue() != null)) {
            value = holdings.stream().mapToDouble(holding -> holding.value().marketValue().doubleValue()).sum();
        }
        TodayLine head = TodayLine.of("value", depot.name()).value(value == null ? "" : TodayText.money(value, depot.currency())).to(target());
        if (depot.course() != null) return told(head, depot, moment, online);
        List<String> detail = new ArrayList<>();
        List<Held> moved = holdings.stream().filter(holding -> holding.gained() != null).toList();
        if (!moved.isEmpty()) {
            double gained = moved.stream().mapToDouble(Held::gained).sum();
            String day = day(moved, moment);
            double before = value == null ? 0 : value - gained;
            String percent = before > 0 ? " (" + TodayText.percent(gained / before * 100) + ")" : "";
            head = head.change(TodayText.gain(gained, depot.currency()) + percent, Trend.of(before > 0 ? gained / before * 100 : gained)).lead(day);
            String foreign = moved.stream().map(holding -> holding.value().listing().currency()).filter(unit -> !CurrencyUnit.same(unit, depot.currency()))
                    .map(CurrencyNotes::name).distinct().collect(Collectors.joining(", "));
            if (!foreign.isEmpty()) detail.add("Kurse in " + foreign + " sind umgerechnet, auch die Bewegung der Währung zählt mit.");
            if (moved.size() < holdings.size()) {
                int without = holdings.size() - moved.size();
                detail.add(TodayText.capital(day) + ": ohne " + (without == 1 ? "einen Wert, für den" : without + " Werte, für die") + " kein Kurs in " + depot.currency() + " vorliegt.");
            }
        }
        PortfolioSummary all = valuation.summarize(holdings.stream().map(Held::value).toList(), depot.currency());
        if (!holdings.isEmpty() && all.unrealisedProfit().isPresent()) {
            head = head.note("Gesamt " + TodayText.gain(all.unrealisedProfit().get().doubleValue(), depot.currency())
                    + all.unrealisedProfitPercent().map(percent -> " (" + TodayText.percent(percent.doubleValue()) + ")").orElse(""));
            detail.add("Gesamt: Gewinn oder Verlust seit dem Kauf der Werte, die noch im Depot sind.");
        }
        return head.detail(String.join("\n", detail));
    }

    /** The head of a depot that keeps its own record: what the last trading day and the whole time have brought, costs included. */
    private static TodayLine told(TodayLine head, DepotSource.Depot depot, TodayMoment moment, boolean online) {
        List<String> detail = new ArrayList<>(List.of("Guthaben und Werte zusammen. Die Werte zählen so viel, wie ein Verkauf jetzt brächte."));
        LocalDate day = moment.lastTradingDay();
        Optional<BigDecimal> change = change(depot.course(), day);
        // Before the exchanges open nothing has moved yet, and what the day before has brought is the news.
        // Without a connection nobody knows yet whether something has moved today.
        if ((moment.phase() == DayPhase.MORNING || !online && day.equals(moment.today())) && (change.isEmpty() || change.get().signum() == 0)) {
            day = TodayMoment.previousTradingDay(moment.today());
            change = change(depot.course(), day);
        }
        if (change.isPresent()) {
            String word = TodayText.ago(day, moment.today());
            BigDecimal end = value(depot.course(), day).orElseThrow();
            head = head.change(gain(change.get(), end.subtract(change.get()), depot.currency()), Trend.of(change.get().doubleValue())).lead(word);
            detail.add(TodayText.capital(word) + ": gegenüber dem Tag davor, nach Gebühren.");
        }
        BigDecimal start = depot.course().start();
        if (start != null && start.signum() > 0 && depot.value() != null) {
            head = head.note("Seit Beginn " + gain(depot.value().subtract(start), start, depot.currency()));
            detail.add("Seit Beginn: gegenüber dem Startguthaben von " + TodayText.money(start.doubleValue(), depot.currency()) + ".");
        }
        return head.detail(String.join("\n", detail));
    }

    private static Optional<BigDecimal> value(DepotSource.Course course, LocalDate day) {
        return course.days().stream().filter(value -> value.day().equals(day)).map(PracticeDay::value).findFirst();
    }

    /** What a day has brought; empty when its end or the one before it is not known. */
    private static Optional<BigDecimal> change(DepotSource.Course course, LocalDate day) {
        Optional<BigDecimal> before = course.days().stream().filter(value -> value.day().isBefore(day)).map(PracticeDay::value).reduce((first, second) -> second);
        return value(course, day).flatMap(end -> before.map(end::subtract));
    }

    private static String gain(BigDecimal amount, BigDecimal of, String currency) {
        return TodayText.gain(amount.doubleValue(), currency)
                + (of.signum() > 0 ? " (" + TodayText.percent(amount.doubleValue() / of.doubleValue() * 100) + ")" : "");
    }

    /** "heute", or the day the prices are from. */
    private static String day(List<Held> holdings, TodayMoment moment) {
        LocalDate day = holdings.stream().map(Held::day).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(moment.lastTradingDay());
        return TodayText.ago(day, moment.today());
    }

    private void extremes(List<Held> holdings, Map<ListingId, MarketDataSnapshot> prices, List<TodayLine> lines) {
        List<Held> moved = holdings.stream().filter(holding -> holding.change() != null).sorted(Comparator.comparingDouble(Held::change).reversed()).toList();
        if (moved.isEmpty()) return;
        if (moved.size() == 1) {
            lines.add(line("best", "", moved.get(0), prices));
            return;
        }
        lines.add(line("best", "Stärkster", moved.get(0), prices));
        lines.add(line("worst", "Schwächster", moved.get(moved.size() - 1), prices));
    }

    private TodayLine line(String key, String lead, Held holding, Map<ListingId, MarketDataSnapshot> prices) {
        PositionValuation value = holding.value();
        TodayLine line = TodayLine.of(key, name(holding)).lead(lead).own(true)
                .value(TodayText.price(value.lastPrice(), value.listing() == null ? "" : value.listing().currency()))
                .change(TodayText.percent(holding.change()), Trend.of(holding.change()));
        List<String> detail = new ArrayList<>(List.of(value.displayName()));
        if (value.unrealisedProfitPercent() != null) {
            detail.add("Seit dem Kauf " + TodayText.percent(value.unrealisedProfitPercent().doubleValue()) + ", das sind "
                    + TodayText.gain(value.unrealisedProfit().doubleValue(), value.currency()) + ".");
        }
        if (!follows(holding).isEmpty()) {
            // A warrant moves because the share behind it does; what that one did on another day does not explain it.
            OptionalDouble change = OptionalDouble.empty();
            if (holding.behind().listing() != null) {
                MarketDataSnapshot quote = prices.get(holding.behind().listing().id());
                Optional<LocalDate> day = DayCourses.day(new TodayInstruments.Found(holding.behind().instrument(), holding.behind().listing()), quote);
                if (holding.day() == null || day.isEmpty() || day.get().equals(holding.day())) change = TodayQuotes.change(quote);
            }
            line = line.note(follows(holding) + (change.isPresent() ? " " + TodayText.percent(change.getAsDouble()) : ""));
            detail.add(situation(holding).orElse("Der Schein folgt dem Kurs von " + follows(holding) + "."));
        }
        line = line.detail(String.join("\n", detail));
        return value.instrument() == null ? line : line.to(TodayTarget.chart(value.instrument(), value.listing()));
    }

    private Optional<String> situation(Held holding) {
        return holding.value().instrument() == null ? Optional.empty() : underlyings.situation(holding.value().instrument());
    }

    /** The product whose last day comes next, as long as it is soon. */
    private Optional<TodayLine> ending(List<Held> holdings, LocalDate today) {
        List<Held> soon = holdings.stream().filter(holding -> holding.behind() != null && holding.behind().expiry() != null
                        && !holding.behind().expiry().isBefore(today) && !holding.behind().expiry().isAfter(today.plusDays(ENDS_SOON)))
                .sorted(Comparator.comparing(holding -> holding.behind().expiry())).toList();
        if (soon.isEmpty()) return Optional.empty();
        Held first = soon.get(0);
        LocalDate day = first.behind().expiry();
        long days = java.time.temporal.ChronoUnit.DAYS.between(today, day);
        List<String> detail = new ArrayList<>();
        for (Held holding : soon) detail.add(name(holding) + ": letzter Tag " + TodayText.day(holding.behind().expiry()));
        detail.add(situation(first).orElse("Je näher das Ende, desto schneller verliert ein Optionsschein an Wert, auch wenn sich die Aktie nicht bewegt."));
        TodayLine line = TodayLine.of("ending", name(first)).lead("Läuft aus").own(true).value(days == 0 ? "heute" : days == 1 ? "morgen" : "in " + days + " Tagen")
                .note(soon.size() == 1 ? "" : soon.size() == 2 ? "und ein weiterer" : "und " + (soon.size() - 1) + " weitere").detail(String.join("\n", detail));
        return Optional.of(first.value().instrument() == null ? line : line.to(TodayTarget.chart(first.value().instrument(), first.value().listing())));
    }

    /** The holding whose stop or knock-out is closest, as long as it is close. */
    private Optional<TodayLine> near(DepotSource.Depot depot, List<Held> holdings, Map<ListingId, MarketDataSnapshot> prices) {
        record Close(Held holding, String word, double left, String detail, double limit) {
        }
        List<Close> all = new ArrayList<>();
        for (Held holding : holdings) {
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
            Underlyings.Behind behind = holding.behind();
            if (behind == null || behind.barrier() == null || behind.listing() == null) continue;
            Double measured = TodayQuotes.price(prices.get(behind.listing().id())).map(BigDecimal::doubleValue).orElse(null);
            if (measured == null || measured <= 0) continue;
            String unit = behind.listing().currency();
            all.add(new Close(holding, "Knock-out", Math.abs(measured - behind.barrier().doubleValue()) / measured * 100,
                    "Knock-out bei " + TodayText.price(behind.barrier(), unit) + ", der Basiswert steht bei " + TodayText.price(BigDecimal.valueOf(measured), unit) + ".",
                    NEAR_KNOCK_OUT));
        }
        return all.stream().filter(close -> close.left() <= close.limit()).min(Comparator.comparingDouble(close -> close.left() / close.limit())).map(close -> {
            PositionValuation value = close.holding().value();
            TodayLine line = TodayLine.of("near", name(close.holding())).lead("Nah am " + close.word()).own(true)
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
            String name = days.find(depot, order.instrumentId()).map(found -> TodayText.name(found.instrument().name())).orElse(order.instrumentId());
            words.add((order.side() == OrderDraft.Side.SELL ? "Verkauf " : order.side() == OrderDraft.Side.BUY ? "Kauf " : "") + name);
        }
        return Optional.of(TodayLine.of("orders", open.size() == 1 ? "Eine offene Order" : open.size() + " offene Orders").own(true)
                .note(words.isEmpty() ? "" : words.get(0) + (words.size() == 1 ? "" : words.size() == 2 ? " und eine weitere" : " und " + (words.size() - 1) + " weitere")).detail(String.join("\n", words))
                .to(TodayTarget.in(PanelKind.ORDERS, key)));
    }
}
