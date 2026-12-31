package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayStore;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.practice.PracticeDay;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DepotCardTest {
    private static final String ALPHA = "XX000000DE01", BETA = "XX000000DE02", CALL = "XX000000DE03", SHARE = "XX000000US01";
    private final TodayMarket market = new TodayMarket("2026-03-04T13:30:00");
    private Map<String, Underlyings.Behind> behind = Map.of();
    private CurrencyRates rates = CurrencyRates.none();

    DepotCardTest() {
        market.add(ALPHA, "Demo Alpha AG Namens-Aktien o.N.", "EUR");
        market.add(BETA, "Demo Beta AG", "EUR");
        market.add(CALL, "Demo Call 120 auf Demo Chip", "EUR");
        market.add(SHARE, "Demo Chip Corp.", "USD");
        market.price(ALPHA, 102, 100, "2026-03-04T13:29:00");
        market.price(BETA, 48.5, 50, "2026-03-04T13:29:00");
        market.price(CALL, 1.5, 1.25, "2026-03-04T13:29:00");
        market.price(SHARE, 121, 118, "2026-03-04T13:29:00");
    }

    private DepotCard card(DepotSource.Depot depot) {
        return new DepotCard(() -> Optional.ofNullable(depot), market.instruments(), market.quotes(), market.courses(), (Instrument security) -> Optional.ofNullable(behind.get(security.isin())),
                rates);
    }

    private static DepotSource.Depot depot(List<AccountPosition> positions, BrokerOrder... orders) {
        return new DepotSource.Depot("Depot", "EUR", null, positions, List.of(orders), List.of(), null);
    }

    private static BrokerOrder order(String isin, OrderDraft.Side side, Double limit, Double stop) {
        return new BrokerOrder("O-" + isin + side, "I-" + isin, "ETR", side, "LIMIT", BigDecimal.TEN, limit == null ? null : BigDecimal.valueOf(limit),
                stop == null ? null : BigDecimal.valueOf(stop), "", OrderLifecycleStatus.ACTIVE, OrderActionState.NONE, null, List.of(), null, null);
    }

    private static TodayLine line(TodayContent content, String key) {
        return content.lines().stream().filter(line -> line.key().equals(key)).findFirst().orElseThrow(() -> new AssertionError(key + " fehlt: " + content.lines()));
    }

    @Test
    void theHeadSaysWhatItIsWorthAndWhatTodayBrought() {
        TodayContent content = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90), TodayMarket.position(BETA, 20, 55)))).load(market.moment());
        TodayLine head = content.head();
        // 10 × 102 + 20 × 48.50, yesterday 1,000 + 1,000.
        assertEquals("1.990,00 €", head.value());
        assertEquals("heute", head.lead());
        assertEquals("−10,00 € (−0,50 %)", head.change());
        assertEquals(TodayLine.Trend.DOWN, head.trend());
        assertEquals("Gesamt −10,00 € (−0,50 %)", head.note());
        assertEquals(TodayTarget.in(PanelKind.PORTFOLIO, DepotCard.KEY), head.target());
        TodayLine best = line(content, "best");
        assertEquals("Stärkster", best.lead());
        assertEquals("Demo Alpha AG", best.text());
        assertEquals("+2,00 %", best.change());
        assertTrue(best.detail().contains("Seit dem Kauf +13,33 %"), best.detail());
        assertEquals("Demo Beta AG", line(content, "worst").text());
        assertFalse(content.pending());
    }

    @Test
    void aWarrantIsToldWithTheShareBehindItAndItsEnd() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 3, 20), null));
        TodayContent content = card(depot(List.of(TodayMarket.position(CALL, 1000, 1)))).load(market.moment());
        TodayLine best = line(content, "best");
        assertEquals("Demo Chip Corp. +2,54 %", best.note());
        assertEquals("+20,00 %", best.change());
        TodayLine ending = line(content, "ending");
        assertEquals("Läuft aus", ending.lead());
        assertEquals("in 16 Tagen", ending.value());
        assertTrue(ending.detail().contains("letzter Tag Freitag, 20. März"), ending.detail());
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 9, 18), null));
        assertTrue(card(depot(List.of(TodayMarket.position(CALL, 1000, 1)))).load(market.moment()).lines().stream().noneMatch(line -> line.key().equals("ending")));
    }

    @Test
    void theClosestStopOrKnockOutIsNamedOnlyWhileItIsClose() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), null, new BigDecimal("115")));
        List<AccountPosition> held = List.of(TodayMarket.position(ALPHA, 10, 90), TodayMarket.position(CALL, 100, 1));
        TodayLine near = line(card(depot(held, order(ALPHA, OrderDraft.Side.SELL, null, 90.0))).load(market.moment()), "near");
        assertEquals("Nah am Knock-out", near.lead());
        assertEquals("noch 5,0 %", near.value());
        assertTrue(near.detail().contains("der Basiswert steht bei 121,00 $"), near.detail());
        near = line(card(depot(held, order(ALPHA, OrderDraft.Side.SELL, null, 101.0))).load(market.moment()), "near");
        assertEquals("Nah am Stopp", near.lead());
        assertEquals("noch 1,0 %", near.value());
        behind = Map.of();
        assertTrue(card(depot(held, order(ALPHA, OrderDraft.Side.SELL, null, 80.0))).load(market.moment()).lines().stream().noneMatch(line -> line.key().equals("near")));
    }

    @Test
    void openOrdersAreCountedAndNamed() {
        TodayContent content = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90)), order(BETA, OrderDraft.Side.BUY, 45.0, null), order(ALPHA, OrderDraft.Side.SELL, 120.0, null)))
                .load(market.moment());
        TodayLine orders = line(content, "orders");
        assertEquals("2 offene Orders", orders.text());
        assertEquals("Kauf Demo Beta AG und eine weitere", orders.note());
        assertEquals(PanelKind.ORDERS, orders.target().window());
        assertTrue(content.lines().size() <= 5);
    }

    /** Dollars for one euro on consecutive days up to the fourth of March. */
    private static CurrencyRates dollars(double... perEuro) {
        LocalDate last = LocalDate.of(2026, 3, 4);
        List<LocalDate> days = IntStream.range(0, perEuro.length).mapToObj(day -> last.minusDays(perEuro.length - 1 - day)).toList();
        return new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", days, Map.of("USD", perEuro))),
                Clock.fixed(TodayMarket.berlin("2026-03-04T13:30:00"), TodayMoment.ZONE), Runnable::run);
    }

    @Test
    void theDayOfAShareInDollarsAlsoHoldsWhatTheDollarDid() {
        rates = dollars(1.25, 1.21);
        TodayLine head = card(depot(List.of(TodayMarket.position(SHARE, 5, 90)))).load(market.moment()).head();
        // 121 $ are 100 € now, 118 $ were 94.40 € the evening before.
        assertEquals("500,00 €", head.value());
        assertEquals("+28,00 € (+5,93 %)", head.change());
        assertEquals("Gesamt +50,00 € (+11,11 %)", head.note());
        assertTrue(head.detail().contains("Kurse in US-Dollar sind umgerechnet, auch die Bewegung der Währung zählt mit."), head.detail());
        assertFalse(head.detail().contains("ohne"), head.detail());
        // The next morning the day before is told, at the rates of that day and of the one before it.
        market.now = TodayMarket.berlin("2026-03-05T07:30:00");
        head = card(depot(List.of(TodayMarket.position(SHARE, 5, 90)))).load(market.moment()).head();
        assertEquals("gestern", head.lead());
        assertEquals("+28,00 € (+5,93 %)", head.change());
    }

    @Test
    void withTheRateOfOneDayOnlyTheShareAloneMakesTheDay() {
        rates = dollars(1.25);
        TodayLine head = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90), TodayMarket.position(SHARE, 5, 90)))).load(market.moment()).head();
        // 20 € from the one, 5 × 3 $ from the other.
        assertEquals("+32,00 € (+2,17 %)", head.change());
    }

    @Test
    void whatIsQuotedInAnotherCurrencyIsLeftOutOfTodayWithoutARateAndThatIsSaid() {
        TodayContent content = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90), TodayMarket.position(SHARE, 5, 100)))).load(market.moment());
        assertEquals("+20,00 €", content.head().change().substring(0, 8));
        assertTrue(content.head().detail().contains("ohne einen Wert, für den kein Kurs in EUR vorliegt"), content.head().detail());
    }

    @Test
    void whatHasNoPriceOfTodayYetBringsNothingToToday() {
        // Beta fell yesterday and the American share rose; neither has traded today.
        market.price(BETA, 48.5, 50, "2026-03-03T17:35:00");
        market.price(SHARE, 121, 118, "2026-03-03T21:59:00");
        List<AccountPosition> held = List.of(TodayMarket.position(ALPHA, 10, 90), TodayMarket.position(BETA, 20, 55), TodayMarket.position(SHARE, 5, 100));
        TodayContent content = card(depot(held)).load(market.moment());
        assertEquals("heute", content.head().lead());
        assertEquals("+20,00 €", content.head().change().substring(0, 8));
        assertFalse(content.head().detail().contains("ohne"), content.head().detail());
        assertEquals("Demo Alpha AG", line(content, "best").text());
        assertEquals("", line(content, "best").lead());
        assertTrue(content.lines().stream().noneMatch(line -> line.key().equals("worst")), content.lines().toString());
        // As soon as it trades, it counts.
        market.price(BETA, 48, 48.5, "2026-03-04T13:29:00");
        content = card(depot(held)).load(market.moment());
        assertEquals("+10,00 €", content.head().change().substring(0, 8));
        assertEquals("Demo Beta AG", line(content, "worst").text());
    }

    @Test
    void onTheMorningAfterTheDayIsCalledYesterday() {
        market.now = TodayMarket.berlin("2026-03-05T07:30:00");
        TodayContent content = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90)))).load(market.moment());
        assertEquals("gestern", content.head().lead());
        assertEquals("", line(content, "best").lead());
        // The broker measures the new day already: "gestern" stays what yesterday brought.
        market.price(ALPHA, 102, 102, "2026-03-04T17:35:00");
        market.closes(ALPHA, LocalDate.of(2026, 3, 4), 99, 100, 102);
        content = card(depot(List.of(TodayMarket.position(ALPHA, 10, 90)))).load(market.moment());
        assertEquals("gestern", content.head().lead());
        assertEquals("+20,00 € (+2,00 %)", content.head().change());
        assertEquals("+2,00 %", line(content, "best").change());
    }

    /** A practice account that began with 10,000, was worth 10,200 on Tuesday and holds ten shares now. */
    private DepotCard practice(double now) {
        DepotSource.Course course = new DepotSource.Course(new BigDecimal("10000"), List.of(new PracticeDay(LocalDate.of(2026, 3, 3), new BigDecimal("10200")),
                new PracticeDay(LocalDate.of(2026, 3, 4), BigDecimal.valueOf(now))));
        DepotSource.Depot depot = new DepotSource.Depot("Spielgeld", "EUR", BigDecimal.valueOf(now), List.of(TodayMarket.position(ALPHA, 10, 90)),
                List.of(order(BETA, OrderDraft.Side.BUY, 45.0, null)), List.of(new TodayInstruments.Found(market.instrument(ALPHA), market.listings.get(ALPHA))), course);
        return DepotCard.practice(() -> Optional.of(depot), market.instruments(), market.quotes(), market.courses(), Underlyings.none(), rates);
    }

    @Test
    void thePracticeAccountIsACardOfItsOwnThatCountsItsCash() {
        DepotCard card = practice(10149);
        TodayContent content = card.load(market.moment());
        TodayLine head = content.head();
        assertEquals("Übungskonto", card.title());
        assertEquals("Spielgeld", head.text());
        assertEquals("10.149,00 €", head.value());
        assertEquals("heute", head.lead());
        assertEquals("−51,00 € (−0,50 %)", head.change());
        assertEquals("Seit Beginn +149,00 € (+1,49 %)", head.note());
        assertEquals("Demo Alpha AG", line(content, "best").text());
        assertEquals("Kauf Demo Beta AG", line(content, "orders").note());
        // Neither its key nor its targets are those of the real depot, and it stands behind it all day long.
        DepotCard real = card(null);
        assertEquals(TodayTarget.in(PanelKind.PORTFOLIO, DepotCard.PRACTICE), card.target());
        assertEquals(TodayTarget.in(PanelKind.ORDERS, DepotCard.PRACTICE), line(content, "orders").target());
        for (DayPhase phase : DayPhase.values()) assertTrue(card.rank(phase) > real.rank(phase));
    }

    @Test
    void onTheWeekendThePracticeAccountTellsTheLastTradingDay() {
        market.now = TodayMarket.berlin("2026-03-05T07:30:00");
        assertEquals("gestern", practice(10149).load(market.moment()).head().lead());
        // The program did not run on Friday: there is no figure for that day, so none is made up.
        market.now = TodayMarket.berlin("2026-03-08T11:00:00");
        TodayLine head = practice(10149).load(market.moment()).head();
        assertEquals("", head.change());
        assertEquals("Seit Beginn +149,00 € (+1,49 %)", head.note());
    }

    @Test
    void withoutALoginThePracticeAccountTellsTheDayBeforeInsteadOfAZeroForToday() {
        TodayStore.Stored kept = practice(10200).offline(market.moment()).orElseThrow();
        TodayLine head = kept.content().head();
        assertEquals("10.200,00 €", head.value());
        assertEquals("", head.change(), "the record begins on Tuesday, so nothing is known of that day's move");
        assertEquals("Seit Beginn +200,00 € (+2,00 %)", head.note());
        assertFalse(kept.content().pending());
        assertEquals("heute", practice(10149).offline(market.moment()).orElseThrow().content().head().lead());
        assertEquals(Optional.empty(), card(null).offline(market.moment()), "the depot of the bank can only be read there");
    }

    @Test
    void aPracticeAccountNobodyUsesHasNoCard() {
        TodayContent content = DepotCard.practice(() -> Optional.of(DepotSource.Depot.UNUSED), market.instruments(), market.quotes(), market.courses(), Underlyings.none(), rates).load(market.moment());
        assertFalse(content.visible());
        assertFalse(content.pending());
    }

    @Test
    void anUnknownDepotIsWaitedForAndAnEmptyOneSaysSo() {
        assertTrue(card(null).load(market.moment()).pending());
        TodayContent empty = card(depot(List.of())).load(market.moment());
        assertEquals("Noch keine Werte im Depot.", empty.empty());
        assertFalse(empty.pending());
    }
}
