package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.briefing.MoveReasons;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.briefing.SessionMove;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Why a share moved: the same search the page about a single share makes, so both name the same reason. News, results, the
 * day after a dividend and analysts count; without any of them nothing is said rather than guessed.
 */
final class CauseReader {
    private static final int MOST = 3;
    /** Back over a long weekend to the close before. */
    private static final Duration DAYS_BACK = Duration.ofDays(5), WEEK_BACK = Duration.ofDays(9);

    private final DailyDesk desk;
    private final DailyKind kind;
    private final Instant now;
    private List<NewsHeadline> broker;

    CauseReader(DailyDesk desk, DailyKind kind, Instant now) {
        this.desk = desk;
        this.kind = kind;
        this.now = now;
    }

    /** @param symbol its ticker in New York; empty when unknown */
    List<DailyInputs.Cause> of(Instrument share, String symbol, HomeMarket home, DayMove move) {
        boolean week = kind == DailyKind.WEEK;
        Double percent = week ? move.week() : move.percent();
        LocalDate from = week ? move.weekDay() : move.previous();
        if (percent == null || from == null) return List.of();
        MarketSession hours = MarketSession.of(home.zone()).orElse(MarketSession.XETRA);
        MoveReasons.Window window = MoveReasons.Window.of(new SessionMove(move.session(), from, percent), hours, now);
        LocalDate today = now.atZone(home.zone()).toLocalDate();
        List<CalendarEntry> entries = entries(share, symbol, from, move.session());
        List<NewsRanking.Ranked> news = news(share);
        List<AnalystRating> ratings = share.isin().isBlank() ? List.of() : desk.ratings().apply(share.isin());
        return MoveReasons.find(percent, window, hours, entries, ReportReactions.releases(List.of(), entries, hours, today), ratings, news, week ? move.weekFrom() : move.before())
                .stream().limit(MOST).map(reason -> cause(reason, news)).toList();
    }

    private List<CalendarEntry> entries(Instrument share, String symbol, LocalDate from, LocalDate to) {
        EventCalendar calendar = desk.services().find(EventCalendar.class).orElse(null);
        Set<String> names = new HashSet<>();
        if (!share.isin().isBlank()) names.add(share.isin());
        if (!symbol.isBlank()) names.add(symbol);
        return calendar == null || names.isEmpty() ? List.of() : calendar.entries(EventQuery.between(from, to).forSubjects(names));
    }

    private List<NewsRanking.Ranked> news(Instrument share) {
        CombinedNews combined = desk.services().find(CombinedNews.class).orElse(null);
        if (combined == null) return List.of();
        List<NewsHeadline> headlines = broker();
        return NewsRanking.of(combined.combine(headlines, headlines.isEmpty() ? NewsSourceState.off("") : NewsSourceState.ok(now), share).entries(), share.id(),
                desk.overview().commonName(share), now);
    }

    /** One list of the broker's headlines serves every share. */
    private synchronized List<NewsHeadline> broker() {
        if (broker == null) {
            try {
                broker = desk.headlines().apply(now.minus(kind == DailyKind.WEEK ? WEEK_BACK : DAYS_BACK));
            } catch (RuntimeException unavailable) {
                broker = List.of();
            }
        }
        return broker;
    }

    private DailyInputs.Cause cause(MoveReasons.Reason reason, List<NewsRanking.Ranked> news) {
        if (reason.kind() != MoveReasons.Kind.NEWS) return new DailyInputs.Cause(reason.text(), false, "eigene Auswertung", reason.url(), reason.at());
        String source = news.stream().filter(item -> item.id().equals(reason.newsId())).map(NewsRanking.Ranked::source).findFirst().orElse("");
        String german = desk.services().find(NewsInGerman.class).flatMap(known -> known.headline(reason.text())).orElse(reason.text());
        return new DailyInputs.Cause(german, true, source, reason.url(), reason.at());
    }
}
