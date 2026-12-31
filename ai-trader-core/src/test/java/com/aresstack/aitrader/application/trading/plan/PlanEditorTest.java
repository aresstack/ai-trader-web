package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.desk.TypicalCosts;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Working on a plan: what is proposed, what the user's word changes, and what is kept. */
class PlanEditorTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    static final TraderProfile USER = TraderProfile.standard().withPreferred(TraderProfile.Product.SHARE);
    private static final PlanOutlook.Fees FREE = (side, pieces, volume) -> new TypicalCosts.Fee(Money.eur("0"), false);

    private final TradePlans plans = PlanModule.plans(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(TradingFixtures.NOW, TradingFixtures.ZONE)),
            TradePlanStore.inMemory(), TradingData.unavailable(TradingMode.DEMO, "Test"));
    private final PlanEditor editor = new PlanEditor(plans, Clock.fixed(TradingFixtures.NOW, TradingFixtures.ZONE));

    /** Quiet days around 100, each two up and two down. */
    static PlanBasis basis(String price) {
        List<Candle> days = new ArrayList<>();
        Instant first = TODAY.minusDays(80).atStartOfDay(TradingFixtures.ZONE).toInstant();
        for (int i = 0; i < 80; i++) {
            days.add(new Candle(first.plus(i, ChronoUnit.DAYS), of("100"), of("102"), of("98"), of("100"), 1000));
        }
        return new PlanBasis(DemoMarket.UNDERLYING, TradingFixtures.UNDERLYING_LISTING, days, days, TradingFixtures.ZONE, TODAY, TradingFixtures.calendar(),
                price == null ? null : of(price), 1.0);
    }

    private static BigDecimal of(String price) {
        return new BigDecimal(price);
    }

    static PlanProduct share() {
        return new PlanProduct(PlanProduct.Source.SHARE, TraderProfile.Product.SHARE, InstrumentRef.of(DemoMarket.UNDERLYING), "Demo Industrie AG", null, of("100"), "EUR", 1,
                List.of(), PlanOutlook.Piece.share(1), FREE);
    }

    /** Costs 90 euros less than the share and moves with it. */
    static PlanProduct turbo(PlanProduct.Source source, InstrumentRef product) {
        return new PlanProduct(source, TraderProfile.Product.KNOCK_OUT, product, "Turbo Long 90", null, of("10"), "EUR", 10, List.of(), new PlanOutlook.Piece() {
            @Override public double buy(double share) { return Math.max(0, share - 90); }
            @Override public double sale(double share, int day) { return Math.max(0, share - 90); }
        }, FREE);
    }

    static PlanProducts.Offer offer(PlanProduct... products) {
        return new PlanProducts.Offer(List.of(products), share(), false, "");
    }

    @Test void aNewPlanIsCompleteButForTheIdea() {
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        PlanLevels prices = editor.prices().orElseThrow();
        assertEquals(of("100"), prices.entry());
        assertEquals(of("92.00"), prices.stop());
        assertEquals(of("120.00"), prices.target());
        assertEquals(20, editor.holdingDays());
        // 100 euros at risk, eight for each share.
        assertEquals(of("12"), editor.outlook().orElseThrow().quantity());
        assertFalse(editor.touched());
        assertTrue(editor.missing().orElseThrow().contains("Satz"));
        assertThrows(IllegalStateException.class, () -> editor.save(TradePlan.OpenedFrom.CHART));
        assertTrue(plans.plans().isEmpty());
        editor.idea("Erholt sich nach guten Zahlen");
        assertTrue(editor.missing().isEmpty());
        TradePlan plan = editor.save(TradePlan.OpenedFrom.CHART);
        PlanLevels kept = plan.current().levels().orElseThrow();
        assertEquals(1, plan.versions().size());
        assertEquals(of("12"), kept.quantity());
        assertEquals(Money.eur("100"), kept.maxLoss());
        assertEquals(LocalDate.of(2026, 3, 30), plan.current().thesis().deadline());
        assertFalse(editor.changed(), "it is kept");
    }

    @Test void whatTheUserHasNotDecidedMovesAlong() {
        editor.begin(basis("100"), USER);
        editor.holdingDays(5);
        assertEquals(of("96.00"), editor.stop(), "held for days only the stop may be closer");
        editor.entry(of("90"));
        assertTrue(editor.stop().compareTo(of("90")) < 0);
        assertTrue(editor.target().compareTo(of("90")) > 0);
        editor.stop(of("85"));
        BigDecimal target = editor.target();
        editor.holdingDays(90);
        assertEquals(of("85"), editor.stop(), "the user's own stop stays");
        assertEquals(target, editor.target());
        editor.entry(of("84"));
        assertFalse(editor.ownStop(), "a stop above the entry makes no sense any more");
        assertTrue(editor.stop().compareTo(of("84")) < 0);
        editor.entry(null);
        assertEquals(of("100"), editor.entry());
    }

    @Test void whatCannotBeIsRefusedWithAReason() {
        editor.begin(basis("100"), USER);
        assertEquals("Der Stopp muss unter dem Einstieg liegen.", editor.stop(of("101")).orElseThrow());
        assertEquals("Das Ziel muss über dem Einstieg liegen.", editor.target(of("99")).orElseThrow());
        assertEquals("Der Einstieg muss über null liegen.", editor.entry(of("-1")).orElseThrow());
        assertEquals(of("92.00"), editor.stop(), "nothing has changed");
        assertFalse(editor.touched());
    }

    @Test void theNumberFollowsFromTheRiskUntilItIsTyped() {
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        editor.risk(Money.eur("60"));
        assertEquals(of("7"), editor.outlook().orElseThrow().quantity());
        editor.pieces(of("25"));
        assertEquals(of("25"), editor.outlook().orElseThrow().quantity());
        assertEquals(Money.eur("60"), editor.risk());
        editor.idea("Test");
        PlanLevels kept = editor.save(TradePlan.OpenedFrom.CHART).current().levels().orElseThrow();
        assertEquals(of("25"), kept.quantity());
        assertEquals(null, kept.maxLoss(), "a typed number does not follow from a risk");
        editor.risk(Money.eur("60"));
        assertEquals(of("7"), editor.outlook().orElseThrow().quantity(), "naming the risk again lets it follow");
        assertFalse(editor.ownPieces());
    }

    @Test void aKeptNumberStaysUntilSomethingItRestsOnChanges() {
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        editor.idea("Test");
        TradePlan plan = editor.save(TradePlan.OpenedFrom.CHART);
        // The next day the share stands elsewhere: the plan is still the one that was kept.
        editor.open(basis("103"), USER, plan);
        editor.offer(offer());
        assertEquals(of("100"), editor.entry());
        assertEquals(of("12"), editor.outlook().orElseThrow().quantity());
        assertFalse(editor.changed());
        editor.idea("Test, zweiter Versuch");
        assertEquals(of("12"), editor.outlook().orElseThrow().quantity());
        editor.stop(of("95"));
        assertEquals(of("20"), editor.outlook().orElseThrow().quantity());
        assertTrue(editor.changed());
        PlanVersion second = editor.save(TradePlan.OpenedFrom.CHART).current();
        assertEquals("Idee neu formuliert, Stopp 92 → 95, Stückzahl 12 → 20", second.reason());
        editor.stop(of("94.5"));
        editor.stop(of("95.0"));
        assertFalse(editor.changed(), "back where it was");
    }

    @Test void theFirstFindIsTakenUntilTheUserChooses() {
        editor.begin(basis("100"), USER.withPreferred(TraderProfile.Product.KNOCK_OUT));
        assertEquals(TraderProfile.Product.KNOCK_OUT, editor.kind());
        PlanProduct typical = turbo(PlanProduct.Source.CALCULATED, null);
        PlanProduct first = turbo(PlanProduct.Source.FOUND, new InstrumentRef("T1", "", "", "Turbo 1"));
        PlanProduct second = turbo(PlanProduct.Source.FOUND, new InstrumentRef("T2", "", "", "Turbo 2"));
        editor.offer(new PlanProducts.Offer(List.of(typical), share(), true, ""));
        assertSame(typical, editor.product().orElseThrow());
        assertEquals(null, editor.draft().levels().quantity(), "nobody can buy a typical product");
        editor.offer(offer(first, second));
        assertSame(first, editor.product().orElseThrow());
        editor.offer(new PlanProducts.Offer(List.of(typical), share(), true, ""));
        assertSame(first, editor.product().orElseThrow(), "while a new search runs the real one stays");
        editor.choose(second);
        editor.offer(offer(first, second));
        assertSame(second, editor.product().orElseThrow());
        assertEquals(second.product(), editor.wish().orElseThrow().kept());
        editor.idea("Test");
        TradePlan plan = editor.save(TradePlan.OpenedFrom.CHART);
        assertEquals(second.product(), plan.current().product().orElseThrow());
        assertSame(second, editor.product().orElseThrow());
        editor.kind(TraderProfile.Product.WARRANT);
        assertTrue(editor.product().isEmpty());
        assertFalse(editor.ownProduct());
        editor.choose(share());
        assertEquals("Risiko", editor.outlook().map(outlook -> "Risiko").orElse(""));
        assertTrue(editor.changed());
    }

    @Test void aStrategyBringsStopTargetAndHoldingTimeAndItsWayOut() {
        StrategySpec buys = new StrategySpec("k09-macd", 1, Map.of(), AggregationPeriod.ONE_DAY, null), sells = new StrategySpec("e-k09-macd", 1, Map.of(), AggregationPeriod.ONE_DAY, null);
        PlanIdea idea = new PlanIdea(PlanIdea.Kind.STRATEGY, "Schwung dreht nach oben", "Strategie", null, null, buys, List.of(sells), new TypicalTrade(9, 14, 0.11, 0.07));
        editor.begin(basis("100"), USER);
        editor.take(idea);
        assertEquals(List.of(of("92.00"), of("111.00")), List.of(editor.stop(), editor.target()));
        assertFalse(editor.ownStop() || editor.ownTarget(), "they are proposals and move with the price");
        assertEquals(20, editor.holdingDays(), "fourteen days are closest to some weeks");
        assertEquals(buys, editor.entryRule().orElseThrow());
        assertEquals(List.of(sells), editor.exitRules());

        // Another day it is still a plan after this strategy.
        PlanEditor.Entries kept = editor.entries().orElseThrow();
        PlanEditor later = new PlanEditor(plans, Clock.fixed(TradingFixtures.NOW, TradingFixtures.ZONE));
        later.begin(basis("100"), USER);
        assertTrue(later.enter(kept));
        assertEquals(of("92.00"), later.stop());

        // The user's own words and prices stay when a strategy joins them.
        editor.begin(basis("100"), USER);
        editor.idea("Erholt sich nach dem Rutsch");
        editor.stop(of("95"));
        editor.holdingDays(5);
        editor.follow(idea);
        assertEquals("Erholt sich nach dem Rutsch", editor.idea());
        assertEquals(of("95"), editor.stop());
        assertEquals(5, editor.holdingDays() );
        assertEquals(of("111.00"), editor.target());
        // Without the strategy its habits have no say any more.
        editor.entryRule(null);
        assertNotEquals(of("111.00"), editor.target());
    }

    @Test void rulesTriedOutOnThePastBecomeStopTargetAndHoldingTime() {
        StrategySpec buys = new StrategySpec("k09-macd", 1, Map.of(), AggregationPeriod.ONE_DAY, null);
        TypicalTrade usual = new TypicalTrade(9, 14, 0.11, 0.07);
        editor.begin(basis("100"), USER);
        editor.take(new PlanIdea(PlanIdea.Kind.STRATEGY, "Schwung dreht nach oben", "Strategie", null, null, buys, List.of(), usual, 0, new SellRules(false, 6.5, 0, 45)));
        assertEquals(of("93.50"), editor.stop());
        assertTrue(editor.ownStop());
        assertEquals(of("111.00"), editor.target(), "without a target of the user it is what the strategy usually brought");
        assertFalse(editor.ownTarget());
        assertEquals(45, editor.holdingDays());

        editor.begin(basis("100"), USER);
        editor.take(new PlanIdea(PlanIdea.Kind.STRATEGY, "Schwung dreht nach oben", "Strategie", null, null, buys, List.of(), usual, 0, new SellRules(true, 0, 25, 0)));
        assertEquals(of("125.00"), editor.target());
        assertFalse(editor.ownStop());
        assertEquals(20, editor.holdingDays());
    }

    @Test void aTradeIdeaBringsItsPrices() {
        editor.begin(basis("100"), USER);
        editor.take(new PlanIdea(PlanIdea.Kind.TRADE_IDEA, "Dreht am Jahrestief", "Handelsidee", TradingFixtures.NOW,
                new PlanIdea.Prices(of("101"), of("97"), of("111"), "EUR")));
        assertEquals("Dreht am Jahrestief", editor.idea());
        assertEquals(List.of(of("101"), of("97"), of("111")), List.of(editor.entry(), editor.stop(), editor.target()));
        editor.begin(basis("100"), USER);
        editor.take(new PlanIdea(PlanIdea.Kind.TRADE_IDEA, "Dreht am Jahrestief", "", null, new PlanIdea.Prices(of("101"), of("97"), of("111"), "USD")));
        assertFalse(editor.ownEntry(), "prices in another currency say nothing here");
    }

    @Test void drawnPricesCountTogetherOrNotAtAll() {
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        assertTrue(editor.prices(new PlanIdea.Prices(of("101"), of("81"), of("131"), "EUR")));
        assertEquals(List.of(of("101"), of("81"), of("131")), List.of(editor.entry(), editor.stop(), editor.target()));
        assertTrue(editor.ownEntry());
        BigDecimal pieces = editor.outlook().orElseThrow().quantity();
        assertTrue(pieces.signum() > 0);

        // A closer stop lets one buy more for the same loss.
        assertTrue(editor.prices(new PlanIdea.Prices(of("101"), of("97"), of("111"), "EUR")));
        assertTrue(editor.outlook().orElseThrow().quantity().compareTo(pieces) > 0);

        for (PlanIdea.Prices wrong : List.of(new PlanIdea.Prices(of("101"), of("96"), of("111"), "USD"), new PlanIdea.Prices(of("101"), of("102"), of("111"), "EUR"),
                new PlanIdea.Prices(of("101"), of("97"), of("100"), "EUR"), new PlanIdea.Prices(of("1"), of("-1"), of("3"), "EUR"))) {
            assertFalse(editor.prices(wrong), wrong.toString());
            assertEquals(List.of(of("101"), of("97"), of("111")), List.of(editor.entry(), editor.stop(), editor.target()), "nothing changes for " + wrong);
        }
    }

    @Test void anIdeaMaySayHowLongItTakes() {
        PlanIdea.Prices drawn = new PlanIdea.Prices(of("101"), of("97"), of("111"), "EUR");
        editor.begin(basis("100"), USER);
        int usual = editor.holdingDays();
        editor.take(new PlanIdea(PlanIdea.Kind.COURSE, "Im Chart gezeichnet", "", null, drawn));
        assertEquals(usual, editor.holdingDays());
        editor.begin(basis("100"), USER);
        editor.take(new PlanIdea(PlanIdea.Kind.COURSE, "Im Chart gezeichnet", "", null, drawn, null, List.of(), null, 9));
        assertEquals(9, editor.holdingDays());
        assertNotEquals(usual, 9);
    }

    @Test void anOldVersionAndAFinishedPlanCanOnlyBeRead() {
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        editor.idea("Test");
        editor.save(TradePlan.OpenedFrom.CHART);
        editor.target(of("125"));
        TradePlan plan = editor.save(TradePlan.OpenedFrom.CHART);
        editor.show(basis("100"), USER, plan, plan.versions().get(0));
        assertTrue(editor.readOnly());
        assertEquals(of("120.00"), editor.target());
        TradePlan closed = plans.revise(plan.id(), PlanChange.state(ThesisState.CLOSED), "Verkauft");
        editor.open(basis("100"), USER, closed);
        assertTrue(editor.readOnly());
        assertFalse(editor.changed());
    }

    @Test void aPlanFromBeforeThePricesGetsThemProposed() {
        TradePlan old = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.NEWS);
        editor.open(basis("100"), USER, old);
        editor.offer(offer());
        assertEquals(old.current().thesis().event(), editor.idea());
        assertTrue(editor.prices().isPresent());
        assertFalse(editor.changed(), "opening it changes nothing");
        assertEquals(old.current().thesis().deadline(), editor.until());
    }

    @Test void aPlanOnFallingPricesIsOnlyShown() {
        Thesis thesis = TradingFixtures.thesis();
        TradePlan old = plans.open(TradingFixtures.UNDERLYING, new Thesis(thesis.event(), thesis.publishedAt(), thesis.noticedAt(), thesis.source(), thesis.overreaction(),
                thesis.persistingAssumption(), thesis.invalidation(), thesis.counterArguments(), com.aresstack.aitrader.domain.trading.plan.Direction.SHORT, of("-8"), of("90"),
                thesis.deadline(), thesis.marketRegime(), thesis.maxHoldingDays(), thesis.origin()), TradePlan.OpenedFrom.NEWS);
        editor.open(basis("100"), USER, old);
        assertTrue(editor.falling());
        assertTrue(editor.prices().isEmpty());
        assertTrue(editor.outlook().isEmpty());
        editor.idea("Doch anders gemeint");
        assertTrue(editor.changed());
        assertEquals("Doch anders gemeint", editor.save(TradePlan.OpenedFrom.CHART).current().thesis().event());
    }

    @Test void whatWasEnteredIsThereAgain() {
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        assertTrue(editor.entries().isEmpty(), "nobody has decided anything");
        editor.idea("Halb fertig");
        editor.stop(of("95"));
        editor.holdingDays(5);
        editor.kind(TraderProfile.Product.KNOCK_OUT);
        InstrumentRef name = new InstrumentRef("T1", "", "", "Turbo 1");
        editor.choose(turbo(PlanProduct.Source.FOUND, name));
        PlanEditor.Entries entries = editor.entries().orElseThrow();
        PlanEditor other = new PlanEditor(plans, Clock.fixed(TradingFixtures.NOW, TradingFixtures.ZONE));
        other.begin(basis("101"), USER);
        other.enter(entries);
        assertEquals("Halb fertig", other.idea());
        assertEquals(of("95"), other.stop());
        assertEquals(of("101"), other.entry(), "what was only proposed follows the price");
        assertEquals(5, other.holdingDays());
        assertEquals(TraderProfile.Product.KNOCK_OUT, other.kind());
        assertEquals(name, other.wish().orElseThrow().kept());
        assertTrue(other.product().isEmpty());
        other.offer(offer(turbo(PlanProduct.Source.FOUND, new InstrumentRef("T2", "", "", "Turbo 2")), turbo(PlanProduct.Source.KNOWN, name)));
        assertEquals(name, other.product().orElseThrow().product());
        TradePlan plan = other.save(TradePlan.OpenedFrom.CHART);
        assertTrue(other.entries().isEmpty());
        other.enter(entries);
        assertFalse(other.changed(), "entries for a new plan say nothing about a kept one");
        assertEquals(name, plan.current().product().orElseThrow());
    }

    @Test void anotherWindowNamesTheProduct() {
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        InstrumentRef name = new InstrumentRef("T1", "", "", "Turbo 1");
        PlanProduct turbo = turbo(PlanProduct.Source.KNOWN, name);
        editor.buy(name, TradingFixtures.turboLong());
        assertEquals(TraderProfile.Product.KNOCK_OUT, editor.kind());
        assertEquals(name, editor.named().orElseThrow());
        assertTrue(editor.product().isEmpty(), "its price is not known yet");
        assertEquals(name, editor.wish().orElseThrow().kept());
        editor.offer(offer(turbo(PlanProduct.Source.FOUND, new InstrumentRef("T2", "", "", "Turbo 2"))));
        assertTrue(editor.product().isEmpty(), "another one does not take its place");
        editor.offer(offer(turbo));
        assertEquals(name, editor.product().orElseThrow().product());
        editor.idea("Aus der Suche");
        assertEquals(name, editor.save(TradePlan.OpenedFrom.FINDER).current().product().orElseThrow());
    }

    @Test void aChangeFromElsewhereKeepsWhatTheUserIsDoing() {
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        editor.idea("Erste Fassung");
        editor.stop(of("95"));
        TradePlan first = editor.save(TradePlan.OpenedFrom.CHART);
        editor.target(of("120"));
        InstrumentRef name = new InstrumentRef("T1", "", "", "Turbo 1");
        TradePlan second = plans.revise(first.id(), new PlanChange(null, null, null, name, TradingFixtures.turboLong(), null, null, null, null), "Produkt gewählt");
        editor.follow(second);
        assertEquals(2, editor.version().orElseThrow().number());
        assertEquals(of("120"), editor.target(), "typed here and not kept yet");
        assertEquals(of("95"), editor.stop());
        assertEquals(name, editor.named().orElseThrow(), "chosen in the other window");
        assertTrue(editor.changed());
        TradePlan third = editor.save(TradePlan.OpenedFrom.CHART);
        assertEquals(of("120"), third.current().levels().orElseThrow().target());
        assertEquals(name, third.current().product().orElseThrow());
        TradePlan fourth = plans.revise(third.id(), PlanChange.state(ThesisState.REFUTED), "Prognose gesenkt");
        editor.follow(fourth);
        assertFalse(editor.changed());
        assertEquals(ThesisState.REFUTED, editor.version().orElseThrow().state());
    }

    @Test void whatSpeaksAgainstAPlanIsSaid() {
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        assertEquals(List.of(), hints());
        editor.entry(of("10"));
        assertEquals("Der Einstieg liegt weit weg vom Kurs. Stimmt das Komma?", hints().get(0));
        editor.entry(null);
        editor.stop(of("99"));
        editor.target(of("101"));
        assertEquals(List.of("Je Euro Risiko winken nur 1,00 €.", "Der Stopp liegt sehr nah am Einstieg."), hints());
        editor.stop(null);
        editor.target(null);
        editor.risk(Money.eur("5"));
        assertEquals(List.of("Schon ein Stück verliert bis zum Stopp mehr als 5 €."), hints());
        editor.risk(null);
        editor.kind(TraderProfile.Product.KNOCK_OUT);
        editor.stop(of("89"));
        editor.offer(offer(turbo(PlanProduct.Source.FOUND, new InstrumentRef("T1", "", "", "Turbo 1"))));
        assertTrue(hints().get(0).contains("fast nichts mehr wert"), hints().toString());
        editor.begin(basis("100"), USER);
        editor.offer(offer());
        UpcomingEvent report = new UpcomingEvent(UpcomingEvent.Type.REPORT, LocalDate.of(2026, 3, 12), null, false, "Quartalszahlen", "", null, null);
        assertEquals("Am 12. März kommen Quartalszahlen.", PlanHints.of(editor, List.of(report)).get(0).text());
        editor.holdingDays(1);
        assertEquals(List.of(), PlanHints.of(editor, List.of(report)).stream().filter(hint -> hint.text().contains("Quartal")).toList(), "it is sold by then");
    }

    private List<String> hints() {
        return PlanHints.of(editor, List.of()).stream().map(PlanHints.Hint::text).toList();
    }

    @Test void withoutAPriceTheUserSaysWhereItStands() {
        editor.begin(basis(null), USER);
        assertTrue(editor.prices().isEmpty());
        assertTrue(editor.wish().isEmpty());
        editor.entry(of("50"));
        assertEquals(of("50"), editor.prices().orElseThrow().entry());
    }
}
