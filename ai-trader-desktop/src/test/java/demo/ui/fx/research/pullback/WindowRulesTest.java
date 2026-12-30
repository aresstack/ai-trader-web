package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDay;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import demo.ui.fx.research.sources.SourceCatalog;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.research.pullback.Falls.FRIDAY;
import static demo.ui.fx.research.pullback.Falls.MONDAY;
import static demo.ui.fx.research.pullback.Falls.report;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The small rules of the detail and the review: where a report stands in the chart, what is counted, how a price reads. */
class WindowRulesTest {
    private static final List<PullbackDay> DAYS = List.of(day(MONDAY.minusDays(4)), day(FRIDAY), day(MONDAY));

    private static PullbackDay day(LocalDate day) {
        return new PullbackDay(day, 100, 101, 99, 100, 1_000, Double.NaN);
    }

    private static CauseReport told(LocalDate day, MarketPhase phase) {
        return new CauseReport("told", "Zahlen", "Demo Wire", day, null, phase, "", "de", true);
    }

    @Test void aReportStandsAtTheDayWhosePriceCouldReact() {
        assertEquals(1, FallChart.reacting(DAYS, report("in New York vor der Eröffnung", "2026-03-13T12:00:00Z"), "us"));
        assertEquals(2, FallChart.reacting(DAYS, report("in New York nach dem Schluss", "2026-03-13T21:00:00Z"), "us"), "Friday evening moves Monday's price");
        assertEquals(1, FallChart.reacting(DAYS, report("in Frankfurt noch während des Handels", "2026-03-13T15:00:00Z"), "de"));
        assertEquals(2, FallChart.reacting(DAYS, report("in Frankfurt nach dem Schluss", "2026-03-13T17:00:00Z"), "de"));
        assertEquals(2, FallChart.reacting(DAYS, report("am Wochenende", "2026-03-14T10:00:00Z"), "us"));
        assertEquals(2, FallChart.reacting(DAYS, report("heute nach dem Schluss", "2026-03-16T21:30:00Z"), "us"), "there is no later candle yet");
        assertEquals(-1, FallChart.reacting(DAYS, report("vor dem Bild", "2026-03-02T10:00:00Z"), "us"));
        assertEquals(2, FallChart.reacting(DAYS, told(FRIDAY, MarketPhase.AFTER_CLOSE), "us"));
        assertEquals(1, FallChart.reacting(DAYS, told(FRIDAY, MarketPhase.BEFORE_OPEN), "us"));
        assertEquals(-1, FallChart.reacting(List.of(), told(FRIDAY, MarketPhase.BEFORE_OPEN), "us"));
    }

    @Test void reportsOfTheSameDayStandOnTopOfEachOtherWithTheNumberOfTheList() {
        PullbackCase found = new PullbackCase(Falls.fall("Halden Micro", -8), DAYS, null, null, List.of(), List.of(), Map.of(), Falls.EVENING);
        var placed = FallChart.place(found, List.of(report("eins", "2026-03-16T12:00:00Z"), report("zu alt", "2026-03-02T10:00:00Z"), report("drei", "2026-03-16T13:00:00Z")));
        assertEquals(List.of(1, 3), placed.stream().map(FallChart.Placed::number).toList());
        assertEquals(List.of(2, 2), placed.stream().map(FallChart.Placed::candle).toList());
        assertEquals(List.of(0, 1), placed.stream().map(FallChart.Placed::level).toList());
    }

    @Test void theChartNumbersTheReportsTheReasonShows() {
        CauseReport[] five = {report("a", "2026-03-16T08:00:00Z"), report("b", "2026-03-16T08:01:00Z"), report("c", "2026-03-16T08:02:00Z"), report("d", "2026-03-16T08:03:00Z"), report("e", "2026-03-16T08:04:00Z")};
        CauseFinding finding = CauseFinding.of(List.of(new PullbackCause(CauseKind.GUIDANCE, "", List.of(five[0], five[1], five[2]), 0.9), new PullbackCause(CauseKind.SECTOR, "", List.of(), 0.7),
                new PullbackCause(CauseKind.DOWNGRADE, "", List.of(five[3]), 0.6), new PullbackCause(CauseKind.LEGAL, "", List.of(five[4]), 0.5)), List.of(), List.of(), Falls.EVENING);
        assertEquals(List.of("a", "b", "d"), CauseBox.numbered(finding).stream().map(CauseReport::headline).toList());
    }

    @Test void aSilentSourceTheUserCanSetUpIsNamed() {
        assertEquals(Optional.of(SourceCatalog.FINNHUB), CauseBox.lacking(List.of("Demo Wire: nicht erreichbar", "Marketaux: KeePass ist noch nicht mit dem Programm gekoppelt",
                "Finnhub: in KeePass fehlt der Eintrag „Finnhub“ mit dem Schlüssel")));
        assertEquals(Optional.of(SourceCatalog.MARKETAUX), CauseBox.lacking(List.of("Marketaux: das Tageskontingent ist verbraucht")), "whether there is anything to do, its access says");
        assertEquals(Optional.empty(), CauseBox.lacking(List.of("Demo Wire: nicht erreichbar", "SEC: nicht lesbar")));
    }

    private static PullbackReview review(PullbackMark.Kind kind, int sessions, double percent, LocalDate day) {
        return new PullbackReview(Falls.mark("Halden Micro", kind), sessions, day, percent, 0.5);
    }

    @Test void theReviewCountsWhatWasDecidedAndIsOldEnough() {
        LocalDate april = LocalDate.of(2026, 4, 14);
        List<PullbackReview> reviews = List.of(review(PullbackMark.Kind.WATCHED, 20, 6, april), review(PullbackMark.Kind.WATCHED, 24, 2, april), review(PullbackMark.Kind.WATCHED, 5, -30, april),
                review(PullbackMark.Kind.DISMISSED, 20, -1.2, april), review(PullbackMark.Kind.SEEN, 20, 50, april));
        assertEquals("Nach 20 Tagen 2 beobachtet: im Mittel +4,0 % · 1 verworfen: −1,2 %", ReviewTable.summary(reviews));
        assertEquals("", ReviewTable.summary(List.of(review(PullbackMark.Kind.WATCHED, 5, -30, april))));
        assertEquals(4, ReviewTable.decided(reviews).size(), "having looked at a fall is no decision");
        assertEquals(3, ReviewTable.fresh(reviews, null));
        assertEquals(3, ReviewTable.fresh(reviews, april.minusDays(1)));
        assertEquals(0, ReviewTable.fresh(reviews, april));
    }

    @Test void productsReadTheWayOneSaysThem() {
        assertEquals("1,58 €", ProductBox.price(new BigDecimal("1.580"), "EUR"));
        assertEquals("0,796 €", ProductBox.price(new BigDecimal("0.7960"), "EUR"));
        assertEquals("0,80 €", ProductBox.price(new BigDecimal("0.8"), "EUR"));
        assertEquals("1 Tag", ProductBox.left(FRIDAY, FRIDAY.plusDays(1)));
        assertEquals("45 Tage", ProductBox.left(FRIDAY, FRIDAY.plusDays(45)));
        assertEquals("8 Monate", ProductBox.left(FRIDAY, FRIDAY.plusMonths(8)));
        assertArrayEquals(new ProductFamily[] {ProductFamily.WARRANT, ProductFamily.DISCOUNT_WARRANT}, ProductBox.families(TraderProfile.Product.WARRANT));
        assertArrayEquals(new ProductFamily[] {ProductFamily.KNOCK_OUT}, ProductBox.families(TraderProfile.Product.KNOCK_OUT));
        assertArrayEquals(new ProductFamily[] {ProductFamily.DISCOUNT, ProductFamily.BONUS}, ProductBox.families(TraderProfile.Product.CERTIFICATE));
    }
}
