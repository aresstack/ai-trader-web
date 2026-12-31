package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.today.MarketSentence.Group;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayStore;
import com.aresstack.aitrader.application.today.cards.MarketEntry.Hours;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketsCardTest {
    private static final String DAX = "XX000000DE01", DOW = "XX000000US01", EARLY = "XX000000US02", OIL = "XX000000WW01";
    private static final List<MarketEntry> ENTRIES = List.of(
            new MarketEntry("dax", "Demo-DAX", Group.EUROPE, false, Hours.XETRA, List.of(DAX), List.of(), "", 2, "", "Ein erfundener Index."),
            new MarketEntry("dow", "Demo-Dow", Group.USA, false, Hours.NEW_YORK, List.of(DOW), List.of(EARLY), "", 0, "", ""),
            new MarketEntry("oil", "Demo-Öl", Group.OIL, false, Hours.AROUND_THE_CLOCK, List.of(OIL), List.of(), "", 2, "$", ""));

    private final AtomicReference<List<String>> chosen = new AtomicReference<>(List.of("dax", "dow", "oil"));

    private TodayMarket market(String time) {
        TodayMarket market = new TodayMarket(time);
        market.add(DAX, "Demo-DAX", "PKT");
        market.add(DOW, "Demo-Dow", "PKT");
        market.add(EARLY, "Demo-Dow Indikation", "PKT");
        market.add(OIL, "Demo-Öl", "USD");
        return market;
    }

    private MarketsCard card(TodayMarket market) {
        return new MarketsCard(ENTRIES, chosen::get, chosen::set, market.instruments(), market.quotes(), market.courses(), market.closes(), CurrencyRates.none(), () -> null, TodayMarket.AT_ONCE, market.nanos::get);
    }

    private static List<String> texts(TodayContent content) {
        return content.lines().stream().map(line -> line.text() + " " + line.value() + " " + line.change() + (line.note().isEmpty() ? "" : " " + line.note())).toList();
    }

    @Test
    void duringTheDayTheIndexesAreLiveAndNewYorkIsIndicated() {
        TodayMarket market = market("2026-03-04T13:30:00");
        market.price(DAX, 24120, 24000, "2026-03-04T13:29:00");
        market.price(DOW, 43500, 43000, "2026-03-03T22:00:00");
        market.price(EARLY, 43350, 43500, "2026-03-04T13:29:00");
        market.price(OIL, 72.72, 70, "2026-03-04T13:28:00");
        market.quarters.put(market.listings.get(DAX).id(), List.of(TodayMarket.candle(TodayMarket.berlin("2026-03-04T09:00:00"), 24010, 24050)));
        TodayContent content = card(market).load(market.moment());
        assertEquals(List.of("Demo-DAX 24.120,00 +0,50 %", "Demo-Dow 43.350 −0,34 % vorbörslich", "Demo-Öl 72,72 $ +3,89 %"), texts(content));
        assertEquals("Europa fester, US-Börsen vorbörslich etwas schwächer, Öl steigt deutlich.", content.sentence());
        TodayLine dax = content.lines().get(0);
        assertEquals(TodayLine.Trend.UP, dax.trend());
        assertEquals(24120, dax.course().values().get(dax.course().values().size() - 1));
        assertEquals(PanelKind.CHART, dax.target().window());
        assertEquals(DAX, dax.target().instrument().isin());
        assertTrue(dax.detail().contains("Vortag 24.000,00"), dax.detail());
        assertFalse(content.pending());
    }

    @Test
    void inTheEveningNewYorkComesFirstUnlessTheUserChose() {
        TodayMarket market = market("2026-03-04T19:00:00");
        market.price(DAX, 24120, 24000, "2026-03-04T17:35:00");
        market.price(DOW, 43100, 43000, "2026-03-04T18:59:00");
        market.price(OIL, 70, 70, "2026-03-04T18:59:00");
        assertEquals("Demo-DAX", card(market).load(market.moment()).lines().get(0).text());
        chosen.set(List.of());
        MarketsCard standard = new MarketsCard(MarketEntry.all().stream().map(entry -> ENTRIES.stream().filter(own -> own.key().equals(entry.key())).findFirst().orElse(entry)).toList(),
                chosen::get, chosen::set, market.instruments(), market.quotes(), market.courses(), market.closes(), CurrencyRates.none(), () -> null, TodayMarket.AT_ONCE, market.nanos::get);
        TodayContent content = standard.load(market.moment());
        assertEquals("Demo-Dow", content.lines().get(0).text());
        assertEquals("Europa schloss fester, US-Börsen etwas fester.", content.sentence());
    }

    @Test
    void inTheMorningYesterdaysCloseIsCalledYesterdays() {
        TodayMarket market = market("2026-03-04T08:00:00");
        market.price(DAX, 24120, 24000, "2026-03-03T17:35:00");
        assertEquals(List.of("Demo-DAX 24.120,00 +0,50 % gestern"), texts(card(market).load(market.moment())));
        // The broker measures the new day already: "gestern" stays what yesterday brought.
        market.price(DAX, 24120, 24120, "2026-03-03T17:35:00");
        TodayContent unknown = card(market).load(market.moment());
        assertEquals(List.of("Demo-DAX 24.120,00  gestern"), texts(unknown));
        assertFalse(unknown.sentence().contains("Europa"), unknown.sentence());
        market.closes(DAX, LocalDate.of(2026, 3, 3), 23900, 24000, 24120);
        TodayContent content = card(market).load(market.moment());
        assertEquals(List.of("Demo-DAX 24.120,00 +0,50 % gestern"), texts(content));
        assertTrue(content.lines().get(0).detail().contains("Vortag 24.000,00"), content.lines().get(0).detail());
    }

    @Test
    void atTheWeekendTheWeekCounts() {
        TodayMarket market = market("2026-03-07T11:00:00");
        market.price(DAX, 25440, 25000, "2026-03-06T17:35:00");
        market.closes(DAX, LocalDate.of(2026, 3, 6), 23900, 24000, 24100, 24500, 25200, 25000, 25440);
        TodayContent content = card(market).load(market.moment());
        assertEquals("Die Woche an den Märkten", content.title());
        assertEquals(List.of("Demo-DAX 25.440,00 +6,00 %"), texts(content));
        assertEquals("Die Woche: Europa deutlich fester.", content.sentence());
    }

    @Test
    void theUserChoosesWhatIsShownAndInWhichOrder() {
        TodayMarket market = market("2026-03-04T13:30:00");
        market.price(DAX, 24120, 24000, "2026-03-04T13:29:00");
        market.price(OIL, 72, 70, "2026-03-04T13:28:00");
        MarketsCard card = card(market);
        card.choose(List.of("oil", "dax", "oil"));
        assertEquals(List.of("Demo-Öl", "Demo-DAX"), card.load(market.moment()).lines().stream().map(TodayLine::text).toList());
        assertEquals(List.of("oil+", "dax+", "dow-"), card.options().stream().map((TodayCard.Selectable.Option option) -> option.key() + (option.shown() ? "+" : "-")).toList());
    }

    @Test
    void whatTheBrokerDoesNotOfferIsMissingWithoutAnError() {
        TodayMarket market = new TodayMarket("2026-03-04T13:30:00");
        TodayContent content = card(market).load(market.moment());
        assertFalse(content.visible());
        assertFalse(content.pending());
        assertEquals("", content.sentence());
    }

    @Test
    void everyStandardMarketIsAmongThoseThatCanBeChosen() {
        List<String> keys = MarketEntry.all().stream().map(MarketEntry::key).toList();
        assertTrue(keys.containsAll(MarketEntry.STANDARD));
        assertEquals(keys.size(), keys.stream().distinct().count());
    }

    // ---- without a login

    private static TodayContent offline(MarketsCard card, TodayMarket market) {
        TodayStore.Stored kept = card.offline(market.moment()).orElseThrow();
        assertEquals(kept.content().lines().isEmpty(), !kept.content().visible());
        return kept.content();
    }

    @Test
    void withoutALoginTheLastClosesAreShownWithTheirDay() {
        TodayMarket market = market("2026-03-04T08:00:00");
        market.keep(Subject.INDEXES, DAX, LocalDate.of(2026, 3, 3), "2026-03-03T18:20:00", 23900, 24000, 24120);
        market.keep(Subject.INDEXES, DOW, LocalDate.of(2026, 3, 2), "2026-03-03T18:20:00", 42500, 43000);
        MarketsCard card = card(market);
        TodayContent content = offline(card, market);
        assertEquals(List.of("Demo-DAX 24.120,00 +0,50 % gestern", "Demo-Dow 43.000 +1,18 % am Montag"), texts(content));
        assertEquals(TodayMarket.berlin("2026-03-03T17:30:00"), card.offline(market.moment()).orElseThrow().at());
        TodayLine dax = content.lines().get(0);
        assertTrue(dax.detail().contains("Schlusskurs vom Dienstag, 3. März, Vortag 24.000,00"), dax.detail());
        assertEquals(DAX, dax.target().instrument().isin());
        assertTrue(market.streams.isEmpty(), "nothing is asked of the broker");
        assertEquals("Kommt mit der Anmeldung.", card.options().stream().filter(option -> option.key().equals("oil")).findFirst().orElseThrow().missing());
        assertEquals("", card.options().get(0).missing());
    }

    @Test
    void aPriceFromTheMiddleOfADayNeverPassesForItsClose() {
        TodayMarket market = market("2026-03-04T20:00:00");
        market.keep(Subject.INDEXES, DAX, LocalDate.of(2026, 3, 4), "2026-03-04T15:02:00", 24000, 24120);
        market.keep(Subject.INDEXES, DOW, LocalDate.of(2026, 3, 3), "2026-03-03T18:20:00", 43000, 43100);
        assertEquals(List.of("Demo-DAX 24.120,00 +0,50 % 15:02", "Demo-Dow 43.100 +0,23 % Di 18:20"), texts(offline(card(market), market)));
    }

    @Test
    void beforeTheOpeningTheThinTradeOfTheMorningIsNoDayOfItsOwn() {
        TodayMarket market = market("2026-03-04T08:30:00");
        market.keep(Subject.INDEXES, DAX, LocalDate.of(2026, 3, 4), "2026-03-04T08:20:00", 24000, 24120, 24130);
        assertEquals(List.of("Demo-DAX 24.120,00 +0,50 % gestern"), texts(offline(card(market), market)));
    }

    @Test
    void aGapInWhatIsKeptIsNoMoveOfADay() {
        TodayMarket market = market("2026-03-04T08:00:00");
        market.keep(Subject.INDEXES, DAX, LocalDate.of(2026, 3, 3), "2026-03-03T18:20:00", 23900, 24120);
        DailySeries whole = market.kept.get("index " + DAX);
        market.kept.put("index " + DAX, new DailySeries(DAX, whole.instrumentId(), "", whole.name(), "", whole.listing(), true, whole.since(),
                List.of(new DailyBar(LocalDate.of(2026, 2, 24), BigDecimal.TEN, null, null, BigDecimal.valueOf(23000), null), whole.bars().getLast()), whole.checkedAt()));
        TodayContent content = offline(card(market), market);
        assertEquals(List.of("Demo-DAX 24.120,00  gestern"), texts(content));
        assertEquals("", content.sentence());
    }

    @Test
    void atTheWeekendTheKeptWeekCountsToo() {
        TodayMarket market = market("2026-03-07T11:00:00");
        market.keep(Subject.INDEXES, DAX, LocalDate.of(2026, 3, 6), "2026-03-06T18:20:00", 24000, 24100, 24500, 25200, 25000, 25440);
        TodayContent content = offline(card(market), market);
        assertEquals("Die Woche an den Märkten", content.title());
        assertEquals(List.of("Demo-DAX 25.440,00 +6,00 %"), texts(content));
    }

    @Test
    void theEuroComesFromTheReferenceRateOfTheCentralBank() {
        TodayMarket market = market("2026-03-04T08:00:00");
        chosen.set(List.of("eurusd"));
        MarketEntry euro = MarketEntry.all().stream().filter(entry -> entry.key().equals("eurusd")).findFirst().orElseThrow();
        CurrencyRates rates = new CurrencyRates() {
            @Override public Optional<ExchangeRate> rate(String from, String to) { return rateOn(from, to, LocalDate.of(2026, 3, 3)); }
            @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
                return Optional.of(new ExchangeRate(from, to, BigDecimal.valueOf(day.getDayOfMonth() == 3 ? 1.0880 : 1.0800), ExchangeRate.Kind.REFERENCE, day, null,
                        "Referenzkurs der EZB", DataQuality.DELAYED));
            }
            @Override public String missing(String from, String to) { return ""; }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
        MarketsCard card = new MarketsCard(List.of(euro), chosen::get, chosen::set, market.instruments(), market.quotes(), market.courses(), market.closes(), rates, () -> null,
                TodayMarket.AT_ONCE, market.nanos::get);
        TodayContent content = offline(card, market);
        assertEquals(List.of("Euro/Dollar 1,0880 $ +0,74 % gestern"), texts(content));
        assertTrue(content.lines().get(0).detail().endsWith("Referenzkurs der EZB vom 03.03.2026"), content.lines().get(0).detail());
    }
}
