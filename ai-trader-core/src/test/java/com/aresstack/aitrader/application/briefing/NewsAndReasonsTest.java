package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.MoveReasons.Kind;
import com.aresstack.aitrader.application.briefing.NewsRanking.Topic;
import com.aresstack.aitrader.application.briefing.ReportReactions.Release;
import com.aresstack.aitrader.application.briefing.ReportReactions.Surprise;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsLink;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.aresstack.aitrader.application.briefing.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

class NewsAndReasonsTest {
    private static final Instant NOW = Instant.parse("2026-03-04T21:30:00Z");
    private static final MarketSession US = MarketSession.US_EQUITIES;
    private static final SessionMove FALL = new SessionMove(TODAY, TODAY.minusDays(1), -7.2);
    private static final MoveReasons.Window WINDOW = MoveReasons.Window.of(FALL, US, NOW);

    @Test void importantHeadlinesComeBeforeLists() {
        List<NewsRanking.Ranked> ranked = NewsRanking.of(List.of(
                news("1", "2026-03-04T15:00:00Z", "3 Stocks to watch today: Demo US Corp, Beispiel AG"),
                news("2", "2026-03-04T10:00:00Z", "Demo US Corp cuts full-year outlook as demand slows"),
                news("3", "2026-03-04T14:00:00Z", "Demo US Corp opens a new office"),
                news("4", "2026-02-10T14:00:00Z", "Demo US Corp appoints new CEO")), "DEMO-US", "Demo US Corp", NOW);
        assertEquals(List.of("2", "3", "4", "1"), ranked.stream().map(NewsRanking.Ranked::id).toList());
        assertEquals(Topic.FORECAST, ranked.getFirst().topic());
    }

    @Test void theSameStoryIsSaidOnceAndOtherSecuritiesNever() {
        NewsEntry other = new NewsEntry(new NewsHeadline("x", NOW.minusSeconds(60), "Beispiel AG senkt Prognose", "Demo", List.of("DEMO-B")),
                List.of(), List.of(), null, null, List.of(), "de", null, null);
        List<NewsRanking.Ranked> ranked = NewsRanking.of(List.of(news("1", "2026-03-04T15:00:00Z", "ROUNDUP: Demo US Corp senkt die Prognose"),
                news("2", "2026-03-04T14:00:00Z", "Demo US Corp senkt die Prognose"), other), "DEMO-US", "Demo US Corp", NOW);
        assertEquals(1, ranked.size());
        assertTrue(ranked.getFirst().german());
    }

    @Test void aGermanReportOfTheSameStoryIsShown() {
        NewsEntry german = news("de", "2026-03-04T15:10:00Z", "Demo US Corp übernimmt Beispiel AG");
        NewsEntry english = new NewsEntry(headline("en", "2026-03-04T15:00:00Z", "Demo US Corp to buy Beispiel AG"), List.of(), List.of(german), null, null,
                List.of(NewsLink.company("DMU", true)), "en", null, null);
        NewsRanking.Ranked shown = NewsRanking.of(List.of(english), "DEMO-US", "Demo US Corp", NOW).getFirst();
        assertEquals("de", shown.id());
        assertEquals(Topic.TAKEOVER, shown.topic());
        assertEquals(1, shown.reports());
    }

    @Test void topicsAreReadFromTheWords() {
        assertEquals(Topic.RESULTS, NewsRanking.topic("Demo US Corp beats estimates in Q4"));
        assertEquals(Topic.LEGAL, NewsRanking.topic("US-Kartellwächter ermitteln gegen Demo US Corp"));
        assertEquals(Topic.CAPITAL, NewsRanking.topic("Demo AG erhöht Dividende"));
        assertEquals(Topic.ADVICE, NewsRanking.topic("Demo Bank hebt Kursziel für Demo AG"));
        assertNull(NewsRanking.topic("Demo AG lädt zum Tag der offenen Tür"));
        assertFalse(NewsRanking.german("Demo US Corp reports results for the quarter"));
        assertTrue(NewsRanking.german("Demo US Corp legt Zahlen vor"));
    }

    private static NewsEntry news(String id, String time, String text) {
        return new NewsEntry(headline(id, time, text), List.of(), List.of(), null, null, List.of(NewsLink.company("DMU", true)), "", null, null);
    }

    private static NewsHeadline headline(String id, String time, String text) {
        return new NewsHeadline(id, Instant.parse(time), text, "Demo", List.of("DEMO-US"));
    }

    @Test void figuresOfTheEveningBeforeExplainTheMove() {
        Release report = new Release(TODAY.minusDays(1), MarketPhase.AFTER_CLOSE, "Q4 2025", Surprise.WORSE, "https://example.org/8k");
        var entry = entry(EventKind.EARNINGS_RELEASE, TODAY.minusDays(1), MarketPhase.AFTER_CLOSE, EventStatus.CONFIRMED, earnings("1.00", "0.80"));
        var reasons = MoveReasons.find(-7.2, WINDOW, US, List.of(entry), List.of(report), List.of(), List.of(), null);
        assertEquals(1, reasons.size());
        assertEquals(Kind.REPORT, reasons.getFirst().kind());
        assertEquals("Neue Quartalszahlen, schlechter als erwartet: Gewinn je Aktie 0,80 $ statt 1,00 $", reasons.getFirst().text());
        assertEquals("https://example.org/8k", reasons.getFirst().url());
        Release tonight = new Release(TODAY, MarketPhase.AFTER_CLOSE, "", Surprise.UNKNOWN, "");
        assertTrue(MoveReasons.find(-7.2, WINDOW, US, List.of(), List.of(tonight), List.of(), List.of(), null).isEmpty(),
                "a report after the close cannot have moved the session before it");
    }

    @Test void figuresAsExpectedAreNotSaidTwice() {
        Release report = new Release(TODAY, MarketPhase.BEFORE_OPEN, "Q4 2025", Surprise.AS_EXPECTED, "");
        var entry = entry(EventKind.EARNINGS_RELEASE, TODAY, MarketPhase.BEFORE_OPEN, EventStatus.CONFIRMED, earnings("0.461", "0.46"));
        assertEquals("Neue Quartalszahlen, wie erwartet: Gewinn je Aktie 0,46 $",
                MoveReasons.find(0.4, WINDOW, US, List.of(entry), List.of(report), List.of(), List.of(), null).getFirst().text());
    }

    @Test void anIndexIsExplainedByItsMembers() {
        var before = entry(EventKind.EARNINGS_RELEASE, TODAY.minusDays(1), MarketPhase.AFTER_CLOSE, EventStatus.CONFIRMED, earnings("1.00", "0.80"));
        var tonight = entry(EventKind.EARNINGS_RELEASE, TODAY, MarketPhase.AFTER_CLOSE, EventStatus.CONFIRMED, earnings("1.00", "0.80"));
        IndexPulse pulse = new IndexPulse("DEMO-IX", "Demo-Index", TODAY, 3, List.of(new IndexPulse.MemberMove("A", "A", -1, null, ""), new IndexPulse.MemberMove("B", "B", -3, null, "")),
                List.of(new IndexPulse.Section("Banken", 2, -2.0)));
        var reasons = MoveReasons.ofIndex(-1.1, WINDOW, List.of(before, tonight), pulse, List.of());
        assertEquals(List.of("Banken (−2 %) fallen am stärksten", "Zahlen von " + before.subject().name()), reasons.stream().map(MoveReasons.Reason::text).toList());
        assertTrue(MoveReasons.ofIndex(-1.1, new MoveReasons.Window(TODAY, TODAY.plusDays(1), NOW, NOW), List.of(), pulse, List.of()).isEmpty(),
                "die Bewegungen der Werte von gestern erklären den Index von heute nicht");
    }

    @Test void onlyNewsOfTheSessionCount() {
        List<NewsRanking.Ranked> ranked = NewsRanking.of(List.of(news("old", "2026-03-03T15:00:00Z", "Demo US Corp senkt Prognose"),
                news("new", "2026-03-04T12:00:00Z", "Demo US Corp: Behörde verbietet Übernahme"),
                news("small", "2026-03-04T13:00:00Z", "Demo US Corp eröffnet Büro")), "DEMO-US", "Demo US Corp", NOW);
        var reasons = MoveReasons.find(-7.2, WINDOW, US, List.of(), List.of(), List.of(), ranked, null);
        assertEquals(List.of("new"), reasons.stream().map(MoveReasons.Reason::newsId).toList());
    }

    @Test void theExDayExplainsAFallOfItsSize() {
        var ex = entry(EventKind.EX_DIVIDEND, TODAY, MarketPhase.UNKNOWN, EventStatus.CONFIRMED, new EventDetails.Dividend(number("3"), "EUR"));
        var strong = MoveReasons.find(-3.1, WINDOW, US, List.of(ex), List.of(), List.of(), List.of(), number("100")).getFirst();
        assertEquals("Erster Tag ohne die Dividende von 3,00 €", strong.text());
        assertEquals(95, strong.strength());
        assertEquals(35, MoveReasons.find(-15, WINDOW, US, List.of(ex), List.of(), List.of(), List.of(), number("100")).getFirst().strength(),
                "three euros do not explain fifteen percent");
    }

    @Test void aDowngradeOutweighsAnUnchangedCall() {
        var down = new AnalystRating("Demo Bank", TODAY, Recommendation.HOLD, "Halten", Recommendation.BUY, number("110"), "USD", "");
        var same = new AnalystRating("Demo Research", TODAY, Recommendation.BUY, "Kaufen", null, null, "", "");
        var old = new AnalystRating("Demo Haus", TODAY.minusDays(9), Recommendation.SELL, "Verkaufen", Recommendation.BUY, null, "", "");
        var reasons = MoveReasons.find(-7.2, WINDOW, US, List.of(), List.of(), List.of(same, down, old), List.of(), null);
        assertEquals(List.of("Demo Bank stuft auf Halten herab, Kursziel 110,00 $", "Demo Research: Kaufen"), reasons.stream().map(MoveReasons.Reason::text).toList());
    }

    @Test void theWindowEndsNowWhileTheSessionRuns() {
        Instant noon = Instant.parse("2026-03-04T17:00:00Z");
        assertEquals(noon, MoveReasons.Window.of(FALL, US, noon).to());
        assertEquals(Instant.parse("2026-03-04T21:00:00Z"), WINDOW.to());
        assertEquals(Instant.parse("2026-03-03T21:00:00Z"), WINDOW.from());
        assertEquals("Geprüft: Quartalszahlen und Dividende, Analysten, 12 Nachrichten.", MoveReasons.searched(12, true, true));
        assertEquals("Geprüft: Nachrichten (keine zu diesem Wert).", MoveReasons.searched(0, false, false));
        assertEquals(LocalDate.of(2026, 3, 3), WINDOW.previous());
    }
}
