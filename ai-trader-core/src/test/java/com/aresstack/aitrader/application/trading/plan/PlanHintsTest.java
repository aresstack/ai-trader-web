package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.events.GuessedReport;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.desk.TypicalCosts;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is said about a plan: only what matters, the worst first, in words that need no dictionary. */
class PlanHintsTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final TraderProfile USER = TraderProfile.standard().withPreferred(TraderProfile.Product.SHARE);

    private final TradePlans plans = PlanModule.plans(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(TradingFixtures.NOW, TradingFixtures.ZONE)),
            TradePlanStore.inMemory(), TradingData.unavailable(TradingMode.DEMO, "Test"));

    private PlanEditor editor(Instant now) {
        return new PlanEditor(plans, Clock.fixed(now, TradingFixtures.ZONE));
    }

    /** Quiet days around 100, each two up and two down. */
    private static PlanBasis basis(LocalDate today, String price) {
        List<Candle> days = new ArrayList<>();
        Instant first = today.minusDays(80).atStartOfDay(TradingFixtures.ZONE).toInstant();
        for (int i = 0; i < 80; i++) days.add(new Candle(first.plus(i, ChronoUnit.DAYS), of("100"), of("102"), of("98"), of("100"), 1000));
        return new PlanBasis(DemoMarket.UNDERLYING, TradingFixtures.UNDERLYING_LISTING, days, days, TradingFixtures.ZONE, today, TradingFixtures.calendar(), of(price), 1.0);
    }

    private static BigDecimal of(String price) {
        return new BigDecimal(price);
    }

    private static PlanProducts.Offer share(String fee) {
        PlanProduct share = new PlanProduct(PlanProduct.Source.SHARE, TraderProfile.Product.SHARE, InstrumentRef.of(DemoMarket.UNDERLYING), "Demo Industrie AG", null, of("100"), "EUR", 1,
                List.of(), PlanOutlook.Piece.share(1), (side, pieces, volume) -> new TypicalCosts.Fee(Money.eur(fee), false));
        return new PlanProducts.Offer(List.of(), share, false, "");
    }

    private static List<String> said(PlanEditor editor) {
        return PlanHints.of(editor, List.of()).stream().map(PlanHints.Hint::text).toList();
    }

    @Test void aSoundPlanIsLeftAlone() {
        PlanEditor editor = editor(TradingFixtures.NOW);
        editor.begin(basis(TODAY, "100"), USER);
        editor.offer(share("1"));
        assertEquals(List.of(), said(editor));
    }

    @Test void aSplitInsideTheHoldingTimeIsWorthAWord() {
        PlanEditor editor = editor(TradingFixtures.NOW);
        editor.begin(basis(TODAY, "100"), USER);
        editor.offer(share("1"));
        UpcomingEvent split = new UpcomingEvent(UpcomingEvent.Type.CAPITAL, TODAY.plusDays(4), Optional.empty(), false, "Aktiensplit 5:1",
                "Aktiensplit 5:1 am Freitag, 6. März.", OptionalDouble.empty(), Optional.empty());
        PlanHints.Hint hint = PlanHints.of(editor, List.of(split)).getFirst();
        assertEquals("Am 6. März: Aktiensplit 5:1.", hint.text());
        assertEquals("Aktiensplit 5:1 am Freitag, 6. März. Plane Einstieg, Stopp und Ziel danach neu.", hint.why());
        UpcomingEvent later = new UpcomingEvent(UpcomingEvent.Type.CAPITAL, editor.until().plusDays(1), Optional.empty(), false, "Aktiensplit 5:1", "", OptionalDouble.empty(), Optional.empty());
        assertEquals(List.of(), PlanHints.of(editor, List.of(later)));
    }

    @Test void aReportThatMayComeInTheHoldingTimeIsSaidAsAGuess() {
        PlanEditor editor = editor(TradingFixtures.NOW);
        editor.begin(basis(TODAY, "100"), USER);
        editor.offer(share("1"));
        LocalDate after = editor.until().plusDays(3);
        PlanHints.Hint hint = PlanHints.of(editor, List.of(GuessedReport.of(after, after, 0))).getFirst();
        assertEquals("Voraussichtlich um den " + after.getDayOfMonth() + ". April kommen Quartalszahlen.", hint.text(), "a guessed day right after the end may as well be one before it");
        UpcomingEvent announced = new UpcomingEvent(UpcomingEvent.Type.REPORT, after, Optional.empty(), false, "Quartalszahlen", "", OptionalDouble.empty(), Optional.empty());
        assertEquals(List.of(), PlanHints.of(editor, List.of(announced)));
    }

    @Test void aPlanWhoseTimeIsUpSaysSoFirst() {
        PlanEditor editor = editor(TradingFixtures.NOW);
        editor.begin(basis(TODAY, "100"), USER);
        editor.offer(share("1"));
        editor.idea("Erholt sich");
        TradePlan kept = editor.save(TradePlan.OpenedFrom.CHART);
        LocalDate later = LocalDate.of(2026, 4, 8);
        PlanEditor again = editor(TradingFixtures.NOW.plus(Duration.ofDays(37)));
        again.open(basis(later, "101"), USER, kept);
        again.offer(share("1"));
        assertEquals("Die Haltedauer ist seit dem 30. März vorbei.", said(again).getFirst());
        assertTrue(PlanHints.of(again, List.of()).getFirst().grave());
    }

    /** Buying strength: entry and stop both lie above the price, and that is as it should be until the entry was reached. */
    @Test void aPlanThatWaitsForItsBreakoutHasNotFailed() {
        PlanEditor editor = editor(TradingFixtures.NOW);
        editor.begin(basis(TODAY, "100"), USER);
        editor.offer(share("1"));
        editor.idea("Bricht aus");
        editor.entry(of("120"));
        editor.stop(of("105"));
        editor.target(of("150"));
        PlanHints.Hint waiting = PlanHints.of(editor, List.of()).getFirst();
        assertEquals("Gekauft wird erst, wenn die Aktie auf 120,00 steigt.", waiting.text());
        assertFalse(waiting.grave());
        TradePlan kept = editor.save(TradePlan.OpenedFrom.CHART);

        PlanBasis quiet = basis(TODAY.plusDays(5), "100");
        PlanEditor again = editor(TradingFixtures.NOW.plus(Duration.ofDays(5)));
        again.open(quiet, USER, kept);
        again.offer(share("1"));
        assertEquals(waiting.text(), said(again).getFirst(), "nothing has happened since");

        List<Candle> days = new ArrayList<>(quiet.days());
        Candle last = days.removeLast();
        days.add(new Candle(last.time(), last.open(), of("121"), last.low(), last.close(), 1000));
        again.open(new PlanBasis(quiet.share(), quiet.listing(), days, days, quiet.zone(), quiet.today(), quiet.calendar(), quiet.price(), 1.0), USER, kept);
        again.offer(share("1"));
        assertEquals("Der Kurs steht schon unter dem Stopp.", said(again).getFirst(), "it was bought at 120 and has fallen since");
        assertTrue(PlanHints.of(again, List.of()).getFirst().grave());
    }

    @Test void aSlipOfTheCommaAndAReachedTargetAreNoticed() {
        PlanEditor editor = editor(TradingFixtures.NOW);
        editor.begin(basis(TODAY, "100"), USER);
        editor.offer(share("1"));
        editor.entry(of("1000"));
        assertEquals("Der Einstieg liegt weit weg vom Kurs. Stimmt das Komma?", said(editor).getFirst());
        editor.entry(of("90"));
        editor.stop(of("85"));
        editor.target(of("99"));
        assertEquals("Der Kurs hat das Ziel schon erreicht.", said(editor).getFirst());
    }

    @Test void aPoorDealATightStopAndDearFeesAreSaidInPlainWords() {
        PlanEditor editor = editor(TradingFixtures.NOW);
        editor.begin(basis(TODAY, "100"), USER);
        editor.offer(share("15"));
        editor.stop(of("99"));
        editor.target(of("102"));
        List<String> said = said(editor);
        assertTrue(said.stream().anyMatch(text -> text.startsWith("Je Euro Risiko winken nur ")), said.toString());
        assertTrue(said.contains("Der Stopp liegt sehr nah am Einstieg."), said.toString());
        assertTrue(said.stream().anyMatch(text -> text.contains(" Risiko sind 30 € Gebühren.")), said.toString());
    }
}
