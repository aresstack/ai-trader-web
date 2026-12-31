package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.briefing.MoveReasons;
import com.aresstack.aitrader.application.briefing.MoveReasons.Reason;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.briefing.SessionMove;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayLine.Course;
import com.aresstack.aitrader.application.today.TodayLine.Trend;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayStore;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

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
import java.util.Set;

/**
 * The user's values that move the most, each with the reason in half a sentence when a report, a dividend or a headline
 * gives one. A warrant moves because the share behind it does, so that share is named first. Whoever has no values of
 * his own yet sees those of the first index list. Without a login the last closes kept on this computer are compared, for
 * a warrant those of its share.
 */
public final class MoversCard implements TodayCard {
    public static final String KEY = "movers";
    /** Less than this, in percent, is no movement. */
    private static final double MOVES = 0.3;

    private final OwnValues values;
    private final TodayQuotes quotes;
    private final DayCourses courses;
    private final LastCloses closes;
    private final Headlines headlines;
    private final EventCalendar calendar;

    /** @param calendar the reports and dividends that explain a move */
    public MoversCard(OwnValues values, TodayQuotes quotes, DayCourses courses, LastCloses closes, Headlines headlines, EventCalendar calendar) {
        this.values = Objects.requireNonNull(values, "values");
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.courses = Objects.requireNonNull(courses, "courses");
        this.closes = Objects.requireNonNull(closes, "closes");
        this.headlines = Objects.requireNonNull(headlines, "headlines");
        this.calendar = Objects.requireNonNull(calendar, "calendar");
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Meine Werte in Bewegung"; }
    @Override public String meaning() { return "Aus deinem Depot und deinen Watchlisten die Werte mit der größten Veränderung, mit dem Grund, wenn es eine Nachricht oder Zahlen dazu gibt."; }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.WATCHLIST); }
    @Override public boolean needsBroker() { return true; }
    @Override public Duration every(DayPhase phase) { return Duration.ofSeconds(phase == DayPhase.WEEKEND ? 30 : 5); }
    @Override public void watched(boolean open) { quotes.watched(KEY, open); }

    @Override public int rank(DayPhase phase) {
        return switch (phase) {
            case MORNING -> 40;
            case TRADING -> 20;
            case EVENING -> 10;
            case WEEKEND -> 10;
        };
    }

    /**
     * @param currency of the price
     * @param day      the trading day the change belongs to
     */
    private record Moved(OwnValues.Own own, double change, BigDecimal price, String currency, LocalDate day, Course course) {
        Moved with(Course course) {
            return new Moved(own, change, price, currency, day, course);
        }
    }

    /**
     * The values to look at.
     *
     * @param index the index whose shares stand in; empty for the user's own values
     */
    private record Looked(List<OwnValues.Own> own, String index) {
    }

    /** The user's own values, or while there are none those of the first index list; empty when there is no such list either. */
    private Optional<Looked> looked(List<OwnValues.Own> own) {
        return own.isEmpty() ? values.standIn().map(list -> new Looked(list.shares(), list.index())) : Optional.of(new Looked(own, ""));
    }

    @Override public TodayContent load(TodayMoment moment) {
        OwnValues.Values mine = values.values();
        if (mine.own().isEmpty() && mine.pending()) return TodayContent.PENDING;
        Looked looked = looked(mine.own()).orElse(null);
        if (looked == null) return TodayContent.NOTHING;
        List<OwnValues.Own> own = looked.own();
        List<TodayInstruments.Found> papers = new ArrayList<>();
        for (OwnValues.Own value : own) {
            if (value.listing() != null) papers.add(value.paper());
            if (value.subject() != value && value.subject().listing() != null) papers.add(value.subject().paper());
        }
        List<Listing> listings = papers.stream().map(TodayInstruments.Found::listing).toList();
        Map<ListingId, MarketDataSnapshot> asked = quotes.want(KEY, listings);
        Map<ListingId, MarketDataSnapshot> prices = moment.weekend() ? asked : courses.settled(papers, asked);
        boolean pending = mine.pending() || quotes.pending(listings) || !moment.weekend() && courses.settling(papers);

        List<Moved> moves = new ArrayList<>();
        for (OwnValues.Own value : own) {
            if (value.listing() == null) continue;
            MarketDataSnapshot quote = prices.get(value.listing().id());
            BigDecimal price = TodayQuotes.price(quote).orElse(null);
            if (moment.weekend()) {
                courses.week(value.listing(), quote).ifPresent(week -> moves.add(new Moved(value, week.change(), price, value.listing().currency(), week.to(), week.course())));
                pending |= courses.weekPending(value.listing());
                continue;
            }
            OptionalDouble change = TodayQuotes.change(quote);
            if (change.isEmpty()) continue;
            moves.add(new Moved(value, change.getAsDouble(), price, value.listing().currency(), DayCourses.day(value.paper(), quote).orElse(moment.lastTradingDay()), null));
        }
        LocalDate newest = newest(moves, moment);
        List<Moved> shown = largest(moves, newest, moment);
        String title = title(looked.index(), moment, newest);
        if (shown.isEmpty()) {
            if (pending) return TodayContent.PENDING.titled(title);
            return moves.isEmpty() ? TodayContent.NOTHING : quiet(moment, newest).titled(title);
        }
        // Only what is shown needs its course through the day.
        if (!moment.weekend()) {
            shown = shown.stream().map(move -> move.with(courses.course(move.own().paper(), prices.get(move.own().listing().id())).orElse(null))).toList();
            pending |= shown.stream().anyMatch(move -> courses.dayPending(move.own().listing()));
        }
        List<NewsEntry> news = moment.weekend() ? List.of() : headlines.recent();
        List<TodayLine> lines = shown.stream().map(move -> line(move, moment, prices, news)).toList();
        return TodayContent.of(lines).titled(title).pending(pending || !moment.weekend() && headlines.pending());
    }

    /** Once there is something of today, yesterday's moves are over. */
    private static LocalDate newest(List<Moved> moves, TodayMoment moment) {
        return moves.stream().map(Moved::day).max(Comparator.naturalOrder()).orElse(moment.today());
    }

    private static List<Moved> largest(List<Moved> moves, LocalDate newest, TodayMoment moment) {
        return moves.stream().filter(move -> moment.weekend() || move.day().equals(newest)).filter(move -> Math.abs(move.change()) >= MOVES)
                .sorted(Comparator.comparingDouble((Moved move) -> Math.abs(move.change())).reversed()).limit(moment.lines()).toList();
    }

    private static TodayContent quiet(TodayMoment moment, LocalDate newest) {
        return TodayContent.nothing(moment.weekend() ? "Kaum Bewegung in dieser Woche." : newest.equals(moment.today()) ? "Bisher kaum Bewegung." : "Kaum Bewegung.");
    }

    @Override public Optional<TodayStore.Stored> offline(TodayMoment moment) {
        // No daily prices are kept of a warrant: the share behind it tells what happened.
        Looked looked = looked(values.values().subjects()).orElse(null);
        if (looked == null) return Optional.empty();
        List<Moved> moves = new ArrayList<>();
        Instant made = null;
        for (OwnValues.Own value : looked.own()) {
            LastCloses.Close close = closes.share(value.instrument().isin(), moment.now()).orElse(null);
            Double change = close == null ? null : close.change(moment.weekend());
            if (change == null) continue;
            moves.add(new Moved(value, change, close.price(), close.listing().currency(), close.day(), null));
            if (made == null || close.at().isAfter(made)) made = close.at();
        }
        if (moves.isEmpty()) return Optional.empty();
        LocalDate newest = newest(moves, moment);
        List<NewsEntry> news = moment.weekend() ? List.of() : headlines.recent();
        List<TodayLine> lines = largest(moves, newest, moment).stream().map(move -> line(move, moment, Map.of(), news)).toList();
        TodayContent content = lines.isEmpty() ? quiet(moment, newest) : TodayContent.of(lines);
        return Optional.of(new TodayStore.Stored(content.titled(title(looked.index(), moment, newest)), made));
    }

    private static String title(String index, TodayMoment moment, LocalDate newest) {
        String who = index.isEmpty() ? "Meine Werte" : "Werte im " + index;
        if (moment.weekend()) return who + " in dieser Woche";
        return newest.equals(moment.today()) ? who + " in Bewegung" : who + " " + TodayText.ago(newest, moment.today());
    }

    private TodayLine line(Moved move, TodayMoment moment, Map<ListingId, MarketDataSnapshot> prices, List<NewsEntry> news) {
        OwnValues.Own value = move.own();
        OwnValues.Own subject = value.subject();
        List<String> note = new ArrayList<>();
        List<String> detail = new ArrayList<>();
        detail.add(value.instrument().name() + (value.held() ? ", in deinem Depot" : ""));
        double change = move.change();
        BigDecimal close = null;
        if (subject != value) {
            MarketDataSnapshot quote = subject.listing() == null ? null : prices.get(subject.listing().id());
            // What the share did on another day does not explain this one.
            boolean same = quote != null && DayCourses.day(subject.paper(), quote).map(move.day()::equals).orElse(true);
            OptionalDouble behind = same ? TodayQuotes.change(quote) : OptionalDouble.empty();
            String name = TodayText.name(subject.instrument().name());
            note.add(name + (behind.isPresent() && !moment.weekend() ? " " + TodayText.percent(behind.getAsDouble()) : ""));
            detail.add("Der Schein folgt dem Kurs von " + name + ".");
            // The reason is one for the share: it is weighed against the move of the share.
            if (behind.isPresent()) change = behind.getAsDouble();
            if (quote != null) close = quote.previousClose().orElse(null);
        } else if (value.listing() != null && prices.get(value.listing().id()) != null) {
            close = prices.get(value.listing().id()).previousClose().orElse(null);
        }
        if (!moment.weekend()) {
            Reason reason = reason(subject, change, move.day(), moment, news, close);
            if (reason != null) {
                String text = Headlines.clean(reason.text());
                note.add(text);
                detail.add(text + (reason.at() == null ? "" : ", " + TodayText.moment(reason.at(), moment.today())));
            }
        }
        return TodayLine.of(value.instrument().id(), TodayText.name(value.instrument().name())).note(String.join(": ", note)).own(true)
                .value(TodayText.price(move.price(), move.currency())).change(TodayText.percent(move.change()), Trend.of(move.change()))
                .course(move.course()).detail(String.join("\n", detail)).to(TodayTarget.chart(value.instrument(), value.listing()));
    }

    /** What most likely moved it that day; null when nothing is known. No reason is made up. */
    private Reason reason(OwnValues.Own subject, double change, LocalDate day, TodayMoment moment, List<NewsEntry> news, BigDecimal close) {
        boolean american = american(subject);
        MarketSession market = american ? MarketSession.US_EQUITIES : MarketSession.XETRA;
        TradingCalendar days = american ? TodayMoment.newYork() : TodayMoment.xetra();
        LocalDate session = day;
        while (!days.tradingDay(session)) session = session.minusDays(1);
        LocalDate previous = session.minusDays(1);
        while (!days.tradingDay(previous)) previous = previous.minusDays(1);
        List<CalendarEntry> entries = calendar.entries(EventQuery.between(previous, session)
                .ofKinds(Set.of(EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND)).forSubjects(subject.keys()));
        Instant now = moment.now();
        return MoveReasons.find(change, MoveReasons.Window.of(new SessionMove(session, previous, change), market, now), market, entries,
                ReportReactions.releases(List.of(), entries, market, moment.today()), List.of(),
                NewsRanking.of(Headlines.about(news, subject), subject.instrument().id(), subject.instrument().name(), now), close).stream().findFirst().orElse(null);
    }

    private static boolean american(OwnValues.Own subject) {
        String isin = subject.instrument().isin();
        return isin != null && isin.startsWith("US") || subject.listing() != null && "USD".equalsIgnoreCase(subject.listing().currency());
    }
}
