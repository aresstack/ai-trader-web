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
import java.util.OptionalDouble;
import java.util.Set;

/**
 * The user's values that move the most, each with the reason in half a sentence when a report, a dividend or a headline
 * gives one. A warrant moves because the share behind it does, so that share is named first. Whoever has no values of
 * his own yet sees those of the first index list.
 */
public final class MoversCard implements TodayCard {
    public static final String KEY = "movers";
    private static final int MOST = 5;
    /** Less than this, in percent, is no movement. */
    private static final double MOVES = 0.3;

    private final OwnValues values;
    private final TodayQuotes quotes;
    private final DayCourses courses;
    private final Headlines headlines;
    private final EventCalendar calendar;

    /** @param calendar the reports and dividends that explain a move */
    public MoversCard(OwnValues values, TodayQuotes quotes, DayCourses courses, Headlines headlines, EventCalendar calendar) {
        this.values = Objects.requireNonNull(values, "values");
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.courses = Objects.requireNonNull(courses, "courses");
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
     * @param day the trading day the change belongs to
     */
    private record Moved(OwnValues.Own own, double change, BigDecimal price, LocalDate day, Course course) {
        Moved with(Course course) {
            return new Moved(own, change, price, day, course);
        }
    }

    @Override public TodayContent load(TodayMoment moment) {
        OwnValues.Values mine = values.values();
        List<OwnValues.Own> own = mine.own();
        String index = "";
        if (own.isEmpty()) {
            if (mine.pending()) return TodayContent.PENDING;
            OwnValues.StandIn standIn = values.standIn().orElse(null);
            if (standIn == null) return TodayContent.NOTHING;
            own = standIn.shares();
            index = standIn.index();
        }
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
                courses.week(value.listing(), quote).ifPresent(week -> moves.add(new Moved(value, week.change(), price, week.to(), week.course())));
                pending |= courses.weekPending(value.listing());
                continue;
            }
            OptionalDouble change = TodayQuotes.change(quote);
            if (change.isEmpty()) continue;
            moves.add(new Moved(value, change.getAsDouble(), price, DayCourses.day(value.paper(), quote).orElse(moment.lastTradingDay()), null));
        }
        // Once there is something of today, yesterday's moves are over.
        LocalDate newest = moves.stream().map(Moved::day).max(Comparator.naturalOrder()).orElse(moment.today());
        List<Moved> shown = moves.stream().filter(move -> moment.weekend() || move.day().equals(newest)).filter(move -> Math.abs(move.change()) >= MOVES)
                .sorted(Comparator.comparingDouble((Moved move) -> Math.abs(move.change())).reversed()).limit(MOST).toList();
        String title = title(index, moment, newest);
        if (shown.isEmpty()) {
            if (pending) return TodayContent.PENDING.titled(title);
            return moves.isEmpty() ? TodayContent.NOTHING : TodayContent.nothing(moment.weekend() ? "Kaum Bewegung in dieser Woche." : "Bisher kaum Bewegung.").titled(title);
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
                .value(TodayText.price(move.price(), value.listing().currency())).change(TodayText.percent(move.change()), Trend.of(move.change()))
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
