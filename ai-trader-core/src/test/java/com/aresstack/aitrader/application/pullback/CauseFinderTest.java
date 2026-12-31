package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.FallDay;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CauseFinderTest {
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalDate TUESDAY = LocalDate.of(2026, 3, 10), MONDAY = TUESDAY.minusDays(1);
    /** From the close of Monday to the close of Tuesday. */
    private static final FallDay FALL = new FallDay(TUESDAY, -8, Instant.parse("2026-03-09T20:00:00Z"), Instant.parse("2026-03-10T20:00:00Z"));
    private static final PullbackDrop DROP = new PullbackDrop(-8, 92, null, 100, MONDAY, TUESDAY, TUESDAY, -8);
    private static final PullbackParts ALONE = new PullbackParts(-8, -1, "S&P 500", -1.0, "Software", -6, 1.1);
    private static final Instant NOW = Instant.parse("2026-03-10T21:00:00Z");

    private final CauseFinder finder = new CauseFinder();

    private static CauseCandidate headline(String text, String at) {
        return CauseCandidate.headline(CauseReport.at(text, text, "Demo Wire", Instant.parse(at), NEW_YORK, "https://example.com/" + text.hashCode(), "en", true));
    }

    private CauseFinding find(PullbackParts parts, CauseCandidate... candidates) {
        return finder.find("Halden Micro Inc.", DROP, List.of(FALL), parts, null, List.of(candidates), List.of(), NEW_YORK, NOW);
    }

    @Test
    void theReportFromTheEveningBeforeExplainsTheFall() {
        CauseFinding finding = find(ALONE, headline("Halden Micro cuts full-year forecast", "2026-03-09T20:15:00Z"));

        assertEquals(CauseFinding.State.FOUND, finding.state());
        assertEquals(CauseKind.GUIDANCE, finding.causes().getFirst().kind());
        assertEquals("Halden Micro cuts full-year forecast", finding.brief());
    }

    @Test
    void newsFromAnotherDayIsNoReason() {
        CauseFinding finding = find(ALONE, headline("Halden Micro cuts full-year forecast", "2026-03-04T20:15:00Z"));

        assertEquals(CauseFinding.State.NONE, finding.state());
        assertEquals("kein Grund gefunden", finding.brief());
        assertTrue(finding.others().isEmpty());
    }

    @Test
    void withoutARecognisedReasonTheReportsOfTheDayAreShownButNotInterpreted() {
        CauseFinding finding = find(ALONE, headline("Halden Micro opens new office in Ohio", "2026-03-10T12:00:00Z"));

        assertEquals(CauseFinding.State.NONE, finding.state());
        assertEquals("kein Grund gefunden, 1 Meldung", finding.brief());
        assertEquals("Halden Micro opens new office in Ohio", finding.others().getFirst().headline());
    }

    @Test
    void figuresPublishedAfterTheCloseBelongToTheNextDay() {
        CauseCandidate sameEvening = new CauseCandidate(new CauseReport("e1", "Quartalszahlen", "Demo", TUESDAY, null, MarketPhase.AFTER_CLOSE, "", "de", true), CauseKind.EARNINGS, "");
        assertEquals(CauseFinding.State.NONE, find(ALONE, sameEvening).state());

        CauseCandidate eveningBefore = new CauseCandidate(new CauseReport("e2", "Quartalszahlen", "Demo", MONDAY, null, MarketPhase.AFTER_CLOSE, "", "de", true), CauseKind.EARNINGS, "");
        assertEquals(CauseKind.EARNINGS, find(ALONE, eveningBefore).causes().getFirst().kind());
    }

    @Test
    void aStockThatFellWithTheMarketHasTheMarketAsItsReason() {
        PullbackParts market = new PullbackParts(-3, -2.7, "S&P 500", -0.2, "Software", -0.1, 1.2);
        CauseFinding finding = finder.find("Halden Micro Inc.", new PullbackDrop(-3, 97, null, 100, MONDAY, TUESDAY, TUESDAY, -3), List.of(FALL), market, null,
                List.of(headline("Halden Micro price target lowered at Sample Securities", "2026-03-10T12:00:00Z")), List.of(), NEW_YORK, NOW);

        assertEquals(CauseKind.MARKET, finding.causes().getFirst().kind());
        assertEquals("mit dem Gesamtmarkt gefallen (S&P 500)", finding.brief());
        assertTrue(finding.causes().size() > 1, "the analyst is named too");
    }

    @Test
    void theSectorIsTheReasonWhenItTookTheStockAlong() {
        PullbackParts sector = new PullbackParts(-6, -1, "S&P 500", -4.2, "Halbleiter", -0.8, 1.2);
        CauseFinding finding = finder.find("Halden Micro Inc.", new PullbackDrop(-6, 94, null, 100, MONDAY, TUESDAY, TUESDAY, -6), List.of(FALL), sector, null,
                List.of(headline("Chip stocks tumble as demand worries spread", "2026-03-10T15:00:00Z")), List.of(), NEW_YORK, NOW);

        assertEquals(CauseKind.SECTOR, finding.causes().getFirst().kind());
        assertEquals("mit der Branche gefallen (Halbleiter)", finding.causes().getFirst().text());
        assertEquals(1, finding.causes().getFirst().reports().size(), "the headline is its evidence");
    }

    @Test
    void aSplitExplainsTheWholeFallAndIsNoLoss() {
        PriceAdjustment split = new PriceAdjustment(PriceAdjustment.Kind.SPLIT, TUESDAY, -75, "4 : 1", false);
        CauseFinding finding = finder.find("Halden Micro Inc.", new PullbackDrop(-75, 25, null, 100, MONDAY, TUESDAY, TUESDAY, -75), List.of(FALL), null, split,
                List.of(headline("Halden Micro shares fall", "2026-03-10T15:00:00Z")), List.of(), NEW_YORK, NOW);

        assertEquals(CauseKind.SPLIT, finding.causes().getFirst().kind());
    }

    @Test
    void aDividendExplainsWhatThePriceShowsOfItAndNothingMore() {
        CauseCandidate exDay = new CauseCandidate(new CauseReport("d", "Ex-Tag der Dividende: 2,00 $ je Aktie", "Demo", TUESDAY, null, MarketPhase.BEFORE_OPEN, "", "de", true), CauseKind.DIVIDEND, "Dividendenabschlag 2,00 $ je Aktie");
        CauseCandidate news = headline("Halden Micro sued over patents", "2026-03-10T12:00:00Z");
        PriceAdjustment dividend = new PriceAdjustment(PriceAdjustment.Kind.DIVIDEND, TUESDAY, -2, "2,00 $ je Aktie", true);

        PullbackDrop small = new PullbackDrop(-2.4, 97.6, null, 100, MONDAY, TUESDAY, TUESDAY, -2.4);
        CauseFinding whole = finder.find("Halden Micro Inc.", small, List.of(FALL), null, dividend, List.of(exDay, news), List.of(), NEW_YORK, NOW);
        assertEquals(CauseKind.DIVIDEND, whole.causes().getFirst().kind());
        assertEquals("Dividendenabschlag 2,00 $ je Aktie", whole.brief());

        CauseFinding part = finder.find("Halden Micro Inc.", DROP, List.of(FALL), ALONE, dividend, List.of(exDay, news), List.of(), NEW_YORK, NOW);
        assertEquals(List.of(CauseKind.LEGAL, CauseKind.DIVIDEND), part.causes().stream().map(PullbackCause::kind).toList());
        assertEquals("Dividendenabschlag 2,00 $ je Aktie, das ist nur ein Teil des Rückgangs", part.causes().getLast().sentence());

        // The price did not open lower on that day, so the dividend is a date and no reason.
        CauseFinding unseen = find(ALONE, exDay);
        assertEquals(CauseFinding.State.NONE, unseen.state());
        assertEquals("Ex-Tag der Dividende: 2,00 $ je Aktie", unseen.others().getFirst().headline());
    }

    @Test
    void theSameAgencyTextCountsOnceAndSeveralSourcesCountMore() {
        CauseFinding one = find(ALONE, headline("Halden Micro cuts full-year forecast", "2026-03-10T12:00:00Z"));
        CauseReport copy = CauseReport.at("x", "Halden Micro cuts full-year forecast!", "Other Wire", Instant.parse("2026-03-10T12:30:00Z"), NEW_YORK, "", "en", true);
        CauseReport own = CauseReport.at("y", "Halden Micro lowers outlook for the year", "Third Wire", Instant.parse("2026-03-10T12:40:00Z"), NEW_YORK, "", "en", true);
        CauseFinding several = find(ALONE, headline("Halden Micro cuts full-year forecast", "2026-03-10T12:00:00Z"), CauseCandidate.headline(copy), CauseCandidate.headline(own));

        assertEquals(2, several.causes().getFirst().reports().size());
        assertTrue(several.causes().getFirst().strength() > one.causes().getFirst().strength());
    }

    @Test
    void aNamesakeMayBeTheOneWhoIsBankrupt() {
        String text = "Halden Micro files for bankruptcy";
        assertEquals(CauseKind.INSOLVENCY, find(ALONE, headline(text, "2026-03-10T12:00:00Z")).causes().getFirst().kind());

        CauseReport unsure = CauseReport.at("u", text, "Demo Wire", Instant.parse("2026-03-10T12:00:00Z"), NEW_YORK, "", "en", false);
        CauseFinding finding = find(ALONE, CauseCandidate.headline(unsure));
        assertEquals(CauseKind.REPORT, finding.causes().getFirst().kind(), "found through the name only");
        assertEquals(text, finding.brief(), "but the headline is shown");
    }

    @Test
    void thatEverythingMayBeLostComesFirstWhateverElseWasReported() {
        CauseFinding finding = find(ALONE, headline("Halden Micro misses quarterly estimates", "2026-03-10T12:00:00Z"),
                CauseCandidate.headline(CauseReport.at("y", "Halden Micro reports wider loss, shares fall", "Third Wire", Instant.parse("2026-03-10T12:40:00Z"), NEW_YORK, "", "en", true)),
                headline("Halden Micro warns of possible bankruptcy", "2026-03-10T21:30:00Z"));

        assertEquals(List.of(CauseKind.INSOLVENCY, CauseKind.EARNINGS), finding.causes().stream().map(PullbackCause::kind).toList());
        assertTrue(finding.causes().getFirst().strength() < finding.causes().getLast().strength(), "although it explains the fall less well");
        assertEquals(CauseKind.INSOLVENCY, finding.write(finding.causes().getLast(), "Der Verlust ist größer").grave().orElseThrow().kind(), "also when a sentence was written about something else");
    }

    @Test
    void aReportFoundThroughTheNameOnlyCountsLess() {
        CauseReport unsure = CauseReport.at("u", "Halden Micro cuts full-year forecast", "Demo Wire", Instant.parse("2026-03-10T12:00:00Z"), NEW_YORK, "", "en", false);
        double certain = find(ALONE, headline("Halden Micro cuts full-year forecast", "2026-03-10T12:00:00Z")).causes().getFirst().strength();

        assertTrue(find(ALONE, CauseCandidate.headline(unsure)).causes().getFirst().strength() < certain);
    }
}
