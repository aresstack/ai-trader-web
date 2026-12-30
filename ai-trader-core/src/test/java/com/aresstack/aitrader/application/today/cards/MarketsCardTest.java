package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.today.MarketSentence.Group;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.cards.MarketEntry.Hours;
import com.aresstack.aitrader.application.workspace.PanelKind;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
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
        return new MarketsCard(ENTRIES, chosen::get, chosen::set, market.instruments(), market.quotes(), market.courses(), () -> null, TodayMarket.AT_ONCE, market.nanos::get);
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
                chosen::get, chosen::set, market.instruments(), market.quotes(), market.courses(), () -> null, TodayMarket.AT_ONCE, market.nanos::get);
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
}
