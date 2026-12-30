package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.Kept;
import com.aresstack.aitrader.application.today.MarketSentence;
import com.aresstack.aitrader.application.today.MarketSentence.Group;
import com.aresstack.aitrader.application.today.MarketSentence.Move;
import com.aresstack.aitrader.application.today.MarketSentence.State;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayLine.Course;
import com.aresstack.aitrader.application.today.TodayLine.Trend;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Indexes, the dollar, oil, gold and interest rates with their change and the course of the day. */
public final class MarketsCard implements TodayCard.Selectable {
    public static final String KEY = "markets";
    /** Yields are published once a day; the line shows about a month of them. */
    private static final int RATE_DAYS = 35;

    private final List<MarketEntry> entries;
    private final Supplier<List<String>> chosen;
    private final Consumer<List<String>> choose;
    private final TodayInstruments instruments;
    private final TodayQuotes quotes;
    private final DayCourses courses;
    private final Kept<List<RateQuote>> rates;

    /**
     * @param entries what can be shown
     * @param chosen  the keys the user chose; empty while the standard applies
     * @param choose  keeps a new choice; empty for the standard
     * @param context the publishers of interest rates; may answer null
     */
    public MarketsCard(List<MarketEntry> entries, Supplier<List<String>> chosen, Consumer<List<String>> choose, TodayInstruments instruments,
                       TodayQuotes quotes, DayCourses courses, Supplier<MarketContext> context, Executor worker, LongSupplier nanos) {
        this.entries = List.copyOf(entries);
        this.chosen = Objects.requireNonNull(chosen, "chosen");
        this.choose = Objects.requireNonNull(choose, "choose");
        this.instruments = Objects.requireNonNull(instruments, "instruments");
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.courses = Objects.requireNonNull(courses, "courses");
        rates = new Kept<>(worker, nanos, Duration.ofMinutes(30), Duration.ofMinutes(5), () -> read(context.get()));
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Märkte"; }
    @Override public String meaning() { return "Kurse und Veränderung zum Schlusskurs des Vortags; die kleine Linie ist der Handelstag."; }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.INDICES); }
    @Override public int rank(DayPhase phase) { return 0; }
    @Override public Duration every(DayPhase phase) { return Duration.ofSeconds(phase == DayPhase.WEEKEND ? 30 : 3); }
    @Override public boolean needsBroker() { return true; }
    @Override public boolean speaks() { return true; }
    @Override public void watched(boolean open) { quotes.watched(KEY, open); }

    // ── Choosing ───────────────────────────────────────────────

    private List<MarketEntry> shown(DayPhase phase) {
        List<String> keys = chosen.get();
        boolean own = !keys.isEmpty();
        List<MarketEntry> result = new ArrayList<>();
        for (String key : own ? keys : MarketEntry.STANDARD) entries.stream().filter(entry -> entry.key().equals(key)).findFirst().ifPresent(result::add);
        // In the evening the American exchanges are what is going on.
        if (!own && phase == DayPhase.EVENING) result.sort(Comparator.comparingInt(entry -> entry.group() == Group.USA ? 0 : 1));
        return result;
    }

    @Override public List<Option> options() {
        List<MarketEntry> shown = shown(DayPhase.TRADING);
        List<Option> result = new ArrayList<>(shown.stream().map(entry -> new Option(entry.key(), entry.name(), true, missing(entry))).toList());
        entries.stream().filter(entry -> !shown.contains(entry)).forEach(entry -> result.add(new Option(entry.key(), entry.name(), false, "")));
        return result;
    }

    /** Only what was looked for and not found is known to be missing. */
    private String missing(MarketEntry entry) {
        if (!entry.rate().isEmpty()) {
            boolean there = rates.pending() || rates.get().orElse(List.of()).stream().anyMatch(quote -> quote.id().equals(entry.rate()));
            return there ? "" : "Diesen Zinssatz liefert gerade keine Quelle.";
        }
        Kept<TodayInstruments.Found> found = look(entry.ids());
        return found.pending() || found.get().isPresent() ? "" : "Dafür liefert der Broker keinen Kurs.";
    }

    @Override public void choose(List<String> keys) {
        choose.accept(List.copyOf(new LinkedHashSet<>(keys)));
    }

    // ── Showing ────────────────────────────────────────────────

    /**
     * What a price belongs to and what is to be said about it.
     *
     * @param pending its course is still on its way
     */
    private record Priced(TodayLine line, Move move, boolean pending) {
    }

    @Override public TodayContent load(TodayMoment moment) {
        List<MarketEntry> shown = shown(moment.phase());
        // The first pass names every listing, so that all prices start together.
        List<Listing> listings = new ArrayList<>();
        boolean pending = false;
        for (MarketEntry entry : shown) {
            if (!entry.rate().isEmpty()) continue;
            Kept<TodayInstruments.Found> found = look(entry.ids());
            found.get().ifPresent(value -> listings.add(value.listing()));
            pending |= found.pending();
            if (entry.early().isEmpty() || !early(entry, moment)) continue;
            Kept<TodayInstruments.Found> indication = look(entry.early());
            indication.get().ifPresent(value -> listings.add(value.listing()));
            pending |= indication.pending();
        }
        Map<ListingId, MarketDataSnapshot> prices = quotes.want(KEY, listings);
        pending |= quotes.pending(listings);

        List<TodayLine> lines = new ArrayList<>();
        List<Move> moves = new ArrayList<>();
        for (MarketEntry entry : shown) {
            Optional<Priced> priced = entry.rate().isEmpty() ? priced(entry, moment, prices) : rate(entry, moment);
            if (!entry.rate().isEmpty()) pending |= rates.pending();
            if (priced.isEmpty()) continue;
            lines.add(priced.get().line());
            pending |= priced.get().pending();
            if (priced.get().move() != null) moves.add(priced.get().move());
        }
        return TodayContent.of(lines).titled(moment.weekend() && !lines.isEmpty() ? "Die Woche an den Märkten" : "")
                .sentence(MarketSentence.of(moves, moment.today(), moment.weekend())).pending(pending);
    }

    private Kept<TodayInstruments.Found> look(List<String> ids) {
        return ids.contains(MarketEntry.EUR_USD) ? instruments.pair("EUR", "USD") : instruments.byIds(ids);
    }

    private Optional<Priced> priced(MarketEntry entry, TodayMoment moment, Map<ListingId, MarketDataSnapshot> prices) {
        TodayInstruments.Found found = look(entry.ids()).get().orElse(null);
        if (early(entry, moment)) {
            // An indication is worth showing only while it is newer than the last close.
            TodayInstruments.Found indication = look(entry.early()).get().orElse(null);
            MarketDataSnapshot snapshot = indication == null ? null : prices.get(indication.listing().id());
            Instant made = TodayQuotes.time(snapshot).orElse(null);
            if (TodayQuotes.change(snapshot).isPresent() && (made == null || made.atZone(TodayMoment.ZONE).toLocalDate().equals(moment.today()))) {
                return Optional.of(line(entry, moment, indication, snapshot, State.EARLY, moment.today()));
            }
        }
        MarketDataSnapshot snapshot = found == null ? null : prices.get(found.listing().id());
        if (TodayQuotes.price(snapshot).isEmpty()) return Optional.empty();
        TradingCalendar calendar = calendar(entry.hours());
        LocalDate day = TodayQuotes.time(snapshot).map(at -> calendar == null ? at.atZone(TodayMoment.ZONE).toLocalDate() : calendar.dayOf(at))
                .orElseGet(() -> calendar == null ? moment.today() : begun(calendar, moment.now()));
        boolean live = day.equals(moment.today()) && (calendar == null || calendar.inSession(moment.now()));
        return Optional.of(line(entry, moment, found, moment.weekend() ? snapshot : courses.settled(found, snapshot), live ? State.LIVE : State.CLOSED, day));
    }

    private Priced line(MarketEntry entry, TodayMoment moment, TodayInstruments.Found found, MarketDataSnapshot snapshot, State state, LocalDate day) {
        BigDecimal price = TodayQuotes.price(snapshot).orElseThrow();
        Listing listing = found.listing();
        TodayLine line = TodayLine.of(entry.key(), entry.name()).value(TodayText.number(price.doubleValue(), entry.decimals()) + unit(entry))
                .to(TodayTarget.chart(found.instrument(), listing));
        StringBuilder detail = new StringBuilder(entry.meaning());
        if (moment.weekend()) {
            Optional<DayCourses.Week> week = courses.week(listing, snapshot);
            if (week.isEmpty()) return new Priced(line.detail(detail.toString()), null, courses.weekPending(listing));
            double change = week.get().change();
            detail.append("\nVeränderung seit dem Schluss vom ").append(TodayText.day(week.get().from())).append('.');
            return new Priced(line.change(TodayText.percent(change), Trend.of(change)).course(week.get().course()).detail(detail.toString()),
                    new Move(entry.group(), change, entry.tech(), State.CLOSED, week.get().to()), false);
        }
        String when = state == State.EARLY ? "vorbörslich" : state == State.LIVE || day.equals(moment.today()) ? "" : TodayText.ago(day, moment.today());
        Course course = courses.course(found, snapshot).orElse(null);
        boolean pending = courses.dayPending(listing) || courses.settling(List.of(found));
        OptionalDouble change = TodayQuotes.change(snapshot);
        if (change.isEmpty()) change = DayCourses.change(course);
        detail.append(details(entry, moment, snapshot, state));
        line = line.note(when).course(course).detail(detail.toString());
        if (change.isEmpty()) return new Priced(line, null, pending);
        return new Priced(line.change(TodayText.percent(change.getAsDouble()), Trend.of(change.getAsDouble())),
                new Move(entry.group(), change.getAsDouble(), entry.tech(), state, day), pending);
    }

    private static String details(MarketEntry entry, TodayMoment moment, MarketDataSnapshot snapshot, State state) {
        StringBuilder text = new StringBuilder();
        if (state == State.EARLY) text.append("\nVor der Eröffnung: so wird der Index gerade geschätzt.");
        TodayQuotes.time(snapshot).ifPresent(at -> text.append("\nStand ").append(TodayText.moment(at, moment.today())));
        snapshot.previousClose().ifPresent(close -> text.append(text.isEmpty() ? "\n" : ", ").append("Vortag ")
                .append(TodayText.number(close.doubleValue(), entry.decimals())).append(unit(entry)));
        if (snapshot.low().isPresent() && snapshot.high().isPresent()) {
            text.append("\nTagesspanne ").append(TodayText.number(snapshot.low().get().doubleValue(), entry.decimals())).append(" bis ")
                    .append(TodayText.number(snapshot.high().get().doubleValue(), entry.decimals())).append(unit(entry));
        }
        return text.toString();
    }

    /** Whether the market is closed now and opens later today, so that an indication says more than yesterday's close. */
    private static boolean early(MarketEntry entry, TodayMoment moment) {
        TradingCalendar calendar = calendar(entry.hours());
        if (calendar == null || entry.early().isEmpty() || moment.weekend()) return false;
        LocalDate today = calendar.dayOf(moment.now());
        return calendar.tradingDay(today) && moment.now().isBefore(today.atTime(calendar.sessionOpen(today)).atZone(calendar.zone()).toInstant());
    }

    private static TradingCalendar calendar(MarketEntry.Hours hours) {
        return switch (hours) {
            case XETRA -> TodayMoment.xetra();
            case NEW_YORK -> TodayMoment.newYork();
            // The hours of Tokyo and Hong Kong are over before the day begins here; their course is the last day of prices.
            case ASIA, AROUND_THE_CLOCK -> null;
        };
    }

    /** The latest trading day whose session has begun. */
    private static LocalDate begun(TradingCalendar calendar, Instant now) {
        LocalDate day = calendar.dayOf(now);
        while (!calendar.tradingDay(day) || now.isBefore(day.atTime(calendar.sessionOpen(day)).atZone(calendar.zone()).toInstant())) day = day.minusDays(1);
        return day;
    }

    private static String unit(MarketEntry entry) {
        return entry.unit().isEmpty() ? "" : " " + entry.unit();
    }

    // ── Interest rates ─────────────────────────────────────────

    private static List<RateQuote> read(MarketContext context) {
        if (context == null) return List.of();
        List<RateQuote> all = context.rates(RATE_DAYS).stream().flatMap(answer -> answer.items().stream()).toList();
        if (all.isEmpty()) throw new IllegalStateException("Keine Zinsen");
        return all;
    }

    private Optional<Priced> rate(MarketEntry entry, TodayMoment moment) {
        List<RateQuote> history = rates.get().orElse(List.of()).stream().filter(quote -> quote.id().equals(entry.rate()) && !quote.day().isAfter(moment.today()))
                .sorted(Comparator.comparing(RateQuote::day)).toList();
        if (history.isEmpty()) return Optional.empty();
        RateQuote newest = history.get(history.size() - 1);
        TodayLine line = TodayLine.of(entry.key(), entry.name()).value(TodayText.number(newest.percent(), entry.decimals()) + unit(entry))
                .detail(entry.meaning() + "\nStand " + TodayText.day(newest.day()) + ". Veröffentlicht wird sie einmal am Tag; die Linie zeigt den letzten Monat.")
                .to(TodayTarget.window(PanelKind.EVENT_CALENDAR));
        if (history.size() < 2) return Optional.of(new Priced(line, null, false));
        RateQuote before = moment.weekend() ? history.stream().filter(quote -> !quote.day().isAfter(newest.day().minusDays(7))).reduce((a, b) -> b).orElse(history.get(0))
                : history.get(history.size() - 2);
        double change = newest.percent() - before.percent();
        List<Double> places = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            places.add(i / (double) (history.size() - 1));
            values.add(history.get(i).percent());
        }
        // Published for days gone by: a yield older than the last sessions says nothing about today's markets.
        boolean recent = !newest.day().isBefore(moment.today().minusDays(4));
        return Optional.of(new Priced(line.change(TodayText.signed(change, 2), Trend.NONE).course(new Course(places, values, null)),
                recent ? new Move(entry.group(), change, false, State.CLOSED, newest.day()) : null, false));
    }
}
