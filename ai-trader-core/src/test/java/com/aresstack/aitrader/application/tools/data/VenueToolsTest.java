package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.UsualOrder;
import com.aresstack.aitrader.application.exchanges.VenueHistories;
import com.aresstack.aitrader.application.timesales.TimeAndSales;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static com.aresstack.aitrader.application.tools.data.SmallMarket.CAR;
import static com.aresstack.aitrader.application.tools.data.SmallMarket.CHIP;
import static com.aresstack.aitrader.application.tools.data.SmallMarket.WARRANT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where an order goes best, the order book and the single trades, as an advisor reads them, with invented venues, prices and fees. */
class VenueToolsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday, 16:30 in Berlin: Xetra and New York trade. */
    private static final Instant NOW = Instant.parse("2026-03-04T15:30:00Z");

    private final SmallMarket market = new SmallMarket(NOW);
    /** The trades of a venue, the oldest first. */
    private final Map<String, List<TradeTick>> traded = new HashMap<>();
    private CostPlanning costs = TariffCostPlanning.on(new FeeTariff("beispiel", BERLIN, List.of(rule("Xetra", "7.90"), rule("Tradegate", "4.90"),
            rule("Frankfurt", "9.90"), rule("Stuttgart", "9.90"), rule("LT Demo Bank", "0")), "Beispiel", true));
    private BigDecimal held;
    private boolean reportsTrades = true;

    // ── All venues ──────────────────────────────────────────────

    @Test
    void theCheapestVenueComesWithItsFeeAndWhatItSaves() {
        car();
        assertEquals("""
                Demo Auto AG (WKN DEMO85, ISIN DE0000000085)
                Kauf von 38 Stück für etwa 2.000 € (so viel setzt der Nutzer üblicherweise ein). Stand 16:30.
                Am günstigsten bei Tradegate: 1.982,80 €. 38 Stück zu 52,05 € inklusive 4,90 € Gebühr; 10,70 € günstiger als bei Frankfurt; geöffnet bis 22:00.
                Alle Handelsplätze, der beste zuerst:
                - Tradegate: 1.982,80 €; Kurs 52,05 €, vor 30 s; Spanne 10 Cent (0,19 %); 400 Stück zu diesem Kurs; geöffnet bis 22:00
                - Xetra: 1.984,66 €, 1,86 € mehr; Kurs 52,02 €, vor 20 s; Spanne 4 Cent (0,08 %); 900 Stück zu diesem Kurs; geöffnet bis 17:30
                - Frankfurt: 1.993,50 €, 10,70 € mehr; Kurs 52,20 €, vor 50 s; Spanne 40 Cent (0,77 %); 100 Stück zu diesem Kurs; geöffnet bis 22:00""",
                ask("venue_compare", "security", "DEMO85"));
    }

    @Test
    void aSaleStartsWithWhatTheUserHoldsAndLooksAtTheBid() {
        car();
        held = new BigDecimal(40);
        String text = ask("venue_compare", "security", "DEMO85", "side", "sell");
        assertTrue(text.contains("\nVerkauf von 40 Stück (so viel hat der Nutzer im Depot). Stand 16:30.\nAm meisten bringt Tradegate: 2.073,10 €. 40 Stück zu 51,95 € nach Abzug "
                + "von 4,90 € Gebühr; 11,00 € mehr als bei Frankfurt"), text);
        assertTrue(text.contains("- Xetra: 2.071,30 €, 1,80 € weniger; Kurs 51,98 €"), text);
        // A purchase has nothing to do with what lies in the depot.
        assertTrue(ask("venue_compare", "security", "DEMO85").contains("so viel setzt der Nutzer üblicherweise ein"));
    }

    @Test
    void theOrderCanBeNamedInPiecesOrInEuros() {
        car();
        // For 300 pieces the better price of Xetra is worth its higher fee, and Frankfurt has not so many at its price.
        String pieces = ask("venue_compare", "security", "DEMO85", "side", "Kauf", "pieces", 300);
        assertTrue(pieces.contains("\nKauf von 300 Stück. Stand 16:30.\nAm günstigsten bei Xetra: 15.613,90 €."), pieces);
        assertTrue(pieces.contains("- Frankfurt: 15.669,90 €") && pieces.contains("zu diesem Kurs liegen dort nur 100 Stück"), pieces);
        String money = ask("venue_compare", "security", "DEMO85", "amount", 520.5);
        assertTrue(money.contains("\nKauf von 10 Stück für etwa 521 €. Stand 16:30."), money);

        assertEquals("pieces muss größer als null sein.", refused("venue_compare", "security", "DEMO85", "pieces", 0));
        assertEquals("amount muss größer als null sein.", refused("venue_book", "security", "DEMO85", "amount", -5));
        assertEquals("Bei side geht buy oder sell, nicht „hold“.", refused("venue_compare", "security", "DEMO85", "side", "hold"));
    }

    @Test
    void aWarrantIsAlsoBoughtFromItsIssuer() {
        warrant();
        String text = ask("venue_compare", "security", "DEMO01");
        assertTrue(text.startsWith("Call Demo Chip 140 12/26 (WKN DEMO01, ISIN DE000DEMO018)\nCall auf Demo Chip Corp, Basispreis 140,00 $, läuft bis 18.12.2026\nKauf von 1.652 Stück"), text);
        assertTrue(text.contains("Am günstigsten bei LT Demo Bank (Direkthandel): 1.998,92 €. 1.652 Stück zu 1,21 €, gebührenfrei; 26,42 € günstiger als bei Stuttgart; Spanne 2 Cent (1,67 %)."), text);
        assertTrue(text.contains("- Stuttgart: 2.025,34 €, 26,42 € mehr; Kurs 1,22 €, vor 40 s; Spanne 4 Cent (3,33 %)"), text);
    }

    @Test
    void dollarsAreComparedInEurosAndTheRateIsNamed() {
        chip();
        String text = ask("venue_compare", "security", "DEMO10", "pieces", 10);
        assertTrue(text.contains("- Frankfurt: 1.055,90 €; Kurs 104,60 €"), text);
        assertTrue(text.contains("- NYSE: 1.040,40 €") && text.contains("Kurs 130,05 USD"), text);
        assertTrue(text.endsWith("\nWechselkurs: 1 EUR = 1,2500 USD, Test"), text);
    }

    @Test
    void withoutConfirmedFeesTheAnswerSaysSo() {
        car();
        costs = CostPlanning.unavailable("Die Gebühren sind noch nicht bestätigt.");
        String text = ask("venue_compare", "security", "DEMO85");
        assertTrue(text.contains("\nAm günstigsten bei Xetra: 1.976,76 €."), text);
        assertTrue(text.endsWith("Ohne Gebühr gerechnet: Der Nutzer hat die Gebühren seiner Bank noch nicht bestätigt. Das geht im Fenster Börsenplätze mit „Gebühren bestätigen“."), text);
    }

    @Test
    void aVenueThatDoesNotAnswerHoldsNobodyUp() {
        car();
        market.listed(CAR, "GTX", "gettex", "EUR");
        market.slow = new CountDownLatch(1);
        String text = ask("venue_compare", "security", "DEMO85");
        assertTrue(text.contains("\nAm günstigsten bei Tradegate: 1.982,80 €."), text);
        assertTrue(text.contains("\n- gettex: kein Kurs"), text);
    }

    // ── The order book ──────────────────────────────────────────

    @Test
    void theOrderBookIsReadWithTheOrderInIt() {
        car();
        assertEquals("""
                Demo Auto AG (WKN DEMO85, ISIN DE0000000085)
                Orderbuch bei Xetra, Stand 16:30.
                Geld 51,98 €, Brief 52,02 €, Spanne 4 Cent (0,08 %).
                Käufer 84 %: Käufer wollen 12.000 Stück, Verkäufer bieten 2.330 Stück an.
                Kauf: 500 Stück im Schnitt zu 52,04 €, 1,9 Cent über dem besten Preis.
                Auffällig groß: Geld 51,95 €: 9.000 Stück, 0,06 % unter dem besten Geldkurs.
                Verkäufer, der beste Preis zuerst:
                - Brief 52,02 €: 30 Stück
                - Brief 52,04 €: 500 Stück
                - Brief 52,05 €: 600 Stück
                - Brief 52,08 €: 700 Stück
                - Brief 52,10 €: 500 Stück
                Käufer, der beste Preis zuerst:
                - Geld 51,98 €: 900 Stück
                - Geld 51,97 €: 700 Stück
                - Geld 51,95 €: 9.000 Stück, auffällig groß
                - Geld 51,93 €: 800 Stück
                - Geld 51,90 €: 600 Stück""", ask("venue_book", "security", "DEMO85", "pieces", 500));
    }

    @Test
    void theVenueIsKnownByItsNameAPartOfItOrItsCode() {
        car();
        for (String name : List.of("Xetra", "ETR", "xet", "Börse Xetra")) assertTrue(ask("venue_book", "security", "DEMO85", "venue", name).contains("\nOrderbuch bei Xetra"), name);
        String without = ask("venue_book", "security", "DEMO85", "venue", "tradegate", "pieces", 100);
        assertTrue(without.contains("\nKurs bei Tradegate. Für diesen Handelsplatz gibt es kein Orderbuch.\nGeld 51,95 €, Brief 52,05 €, Spanne 10 Cent (0,19 %)."), without);
        assertTrue(without.contains("\nKauf: 100 Stück kosten 5.205,00 €, ohne Gebühr.\nWer 100 Stück kauft und sofort wieder verkauft, verliert 10,00 € durch die Spanne."), without);
        assertTrue(ask("venue_book", "security", "DEMO85", "venue", "Mailand").endsWith("\n„Mailand“ ist kein Handelsplatz dieses Werts. Es gibt: Xetra, Tradegate, Frankfurt."));
    }

    @Test
    void insteadOfABookAWarrantHasThePriceOfItsIssuerAndTheWayToTheShare() {
        warrant();
        String text = ask("venue_book", "security", "DEMO01");
        assertTrue(text.contains("""

                Kurs bei LT Demo Bank. Kein Orderbuch: Hier gilt allein der Kurs des Emittenten.
                Geld 1,19 €, Brief 1,21 €, Spanne 2 Cent (1,67 %). Kurs von 16:29.
                Der Emittent stellt gerade Kurse.
                """), text);
        assertTrue(text.contains("1.652 Stück kosten 1.998,92 €, ohne Gebühr.\nWer 1.652 Stück kauft und sofort wieder verkauft, verliert 33,04 € durch die Spanne."), text);
        assertTrue(text.endsWith("\nGehandelt wird die Aktie dahinter: venue_book mit security=DEMO10 (Demo Chip Corp)."), text);
        // One price on each side at an exchange is no order book either.
        assertTrue(ask("venue_book", "security", "DEMO01", "venue", "Stuttgart").contains("\nKurs bei Stuttgart. Kein Orderbuch, nur der Kurs dieses Handelsplatzes."));
        for (String name : List.of("direkt", "issuer", "Demo Bank")) assertTrue(ask("venue_book", "security", "DEMO01", "venue", name).contains("\nKurs bei LT Demo Bank."), name);

        // The way the answer names leads to an order book.
        chip();
        market.book(CHIP, "NYSE", List.of("129.95 300", "129.90 500"), List.of("130.05 200", "130.10 400"));
        String share = ask("venue_book", "security", "DEMO10");
        assertTrue(share.contains("\nOrderbuch bei NYSE, Stand 16:30.\nGeld 129,95 USD, Brief 130,05 USD, Spanne 0,10 USD (0,08 %)."), share);
    }

    // ── Single trades ───────────────────────────────────────────

    @Test
    void theTradesTellWhoIsInAHurryAndWhichStandOut() {
        car();
        market.priced(CAR, "ETR", "52.02", "51.00", "51.98", "52.02");
        trades(60, new TradeTick(NOW.minusSeconds(30), new BigDecimal("52.02"), new BigDecimal(2500)));
        assertEquals("""
                Demo Auto AG (WKN DEMO85, ISIN DE0000000085)
                Umsätze bei Xetra.
                Letzte 15 Minuten: 16 Umsätze mit 3.040 Stück für 158.134 €, 94 % davon Käufe.
                Heute: 61 Umsätze mit 4.600 Stück für 239.264 €, 85 % davon Käufe.
                Das ist doppelt so viel wie üblich.
                Groß heißt hier: ab 200 Stück. Üblich sind 40. 1 Umsatz war auffällig groß, ein Kauf: 2.500 Stück für 130.050 €.
                - 16:29:30, Kauf: 2.500 Stück zu 52,02 €, zusammen 130.050,00 €
                Die letzten Umsätze:
                - 16:29:30, Kauf: 2.500 Stück zu 52,02 €, zusammen 130.050,00 €
                - 16:29:00, Kauf: 50 Stück zu 52,02 €, zusammen 2.601,00 €
                - 16:28:00, Kauf: 40 Stück zu 52,02 €, zusammen 2.080,80 €
                - 16:27:00, Verkauf: 30 Stück zu 51,98 €, zusammen 1.559,40 €
                - 16:26:00, Kauf: 20 Stück zu 52,02 €, zusammen 1.040,40 €
                Ob Kauf oder Verkauf, ist aus dem Kurs geschätzt; gemeldet wird es nicht.""", ask("venue_trades", "security", "DEMO85"));

        String minutes = ask("venue_trades", "security", "DEMO85", "period", "die letzten 10 Minuten");
        assertTrue(minutes.contains("\nLetzte 10 Minuten: 11 Umsätze mit 2.870 Stück für 149.293 €, 96 % davon Käufe.\n"), minutes);
        assertTrue(minutes.contains("\nHeute insgesamt 1,2 Mio. Stück, doppelt so viel wie üblich.\n"), minutes);
        assertEquals("Bei period geht today, 1 hour, 10 minutes oder since yesterday, nicht „Ostern“.", refused("venue_trades", "security", "DEMO85", "period", "Ostern"));
    }

    @Test
    void aListThatIsCutOffSaysFromWhenItIs() {
        car();
        List<TradeTick> many = new ArrayList<>();
        for (int k = 0; k < 2400; k++) many.add(new TradeTick(NOW.minusSeconds(4 * (2400 - k)), new BigDecimal("52.02"), BigDecimal.TEN));
        traded.put(CAR.id() + "@ETR", many);
        // The first two thousand end at three o'clock; what counts are the newest.
        String text = ask("venue_trades", "security", "DEMO85");
        assertTrue(text.contains("\nSeit 14:50: 1.497 Umsätze mit 14.970 Stück für 778.739 €.\nUmsätze vor 14:50 fehlen hier; mehr liefert der Broker nicht auf einmal.\n"), text);
        assertTrue(text.contains("\nDie letzten Umsätze:\n- 16:29:56: 10 Stück"), text);
    }

    @Test
    void whereNobodyTradesTheAnswerSaysWhatThatMeans() {
        warrant();
        String text = ask("venue_trades", "security", "DEMO01", "venue", "direkt");
        assertTrue(text.contains("\nLT Demo Bank: Was der Emittent verkauft, veröffentlicht er nicht."), text);
        assertTrue(text.endsWith("\nGehandelt wird die Aktie dahinter: venue_trades mit security=DEMO10 (Demo Chip Corp)."), text);
        // Without a venue it looks at the exchange, which would report a trade.
        market.quoted(WARRANT, "STU", "1.18", "1.22", 5000, Duration.ofDays(12));
        String before = ask("venue_trades", "security", "DEMO01");
        assertTrue(before.contains("\nStuttgart: In der letzten Woche wurde hier nichts gehandelt. Zuletzt gehandelt: 1,22 € am 20.02. um 16:30."), before);
        // The quote knows a trade of today that nobody reports.
        market.quoted(WARRANT, "STU", "1.18", "1.22", 5000, Duration.ofMinutes(4));
        String unreported = ask("venue_trades", "security", "DEMO01");
        assertTrue(unreported.contains("\nStuttgart: Einzelne Umsätze liefert der Broker für diesen Handelsplatz nicht. Zuletzt gehandelt: 1,22 € um 16:26."), unreported);
        reportsTrades = false;
        assertTrue(ask("venue_trades", "security", "DEMO01").endsWith("\nDiese Datenquelle liefert keine einzelnen Umsätze."));
    }

    // ── What cannot be answered ─────────────────────────────────

    @Test
    void nobodyTradesAnIndex() {
        assertEquals("Demo Index (WKN DEMO93, ISIN DE0000000093)\nEinen Index kann man nicht kaufen, nur Produkte darauf.", ask("venue_compare", "security", "Demo Index"));
        assertTrue(ask("venue_book", "security", "Demo Index").endsWith("\nEin Index hat kein Orderbuch. Einen Index kann man nicht kaufen, nur Produkte darauf."));
        assertTrue(ask("venue_trades", "security", "Demo Index").endsWith("\nEinen Index handelt niemand direkt. Umsätze gibt es bei den Aktien darin und bei Produkten darauf."));
    }

    @Test
    void whatIsMissingIsNamed() {
        assertEquals("„Nirgendwo“: Dazu finde ich kein Wertpapier.", ask("venue_compare", "security", "Nirgendwo"));
        for (String tool : List.of("venue_compare", "venue_book", "venue_trades")) {
            assertTrue(ask(tool, "security", "DEMO85").endsWith("\nFür diesen Wert kennt der Broker keinen Handelsplatz."), tool);
        }
        car();
        market.offline = new IllegalStateException("Nicht angemeldet.");
        assertEquals("Demo Auto AG (WKN DEMO85, ISIN DE0000000085)\nNicht angemeldet.", ask("venue_compare", "security", "DEMO85"));
    }

    @Test
    void theWordsOfAQuestionOpenTheTools() {
        DeskToolbox toolbox = new DeskToolbox();
        tools().register(toolbox);
        assertEquals(List.of(), List.copyOf(toolbox.undescribed()));
        ToolTopic venues = toolbox.topics().iterator().next();
        for (String question : List.of("Wo kaufe ich die Aktie gerade am günstigsten?", "Wie sieht das Orderbuch aus?", "Gab es auffällige Umsätze?", "Wie groß ist die Spanne auf Xetra?",
                "Wo verkaufe ich den Schein am besten?")) {
            assertTrue(venues.meant(question) > 0, question);
        }
        assertEquals(0, venues.meant("Was gibt es Neues zu SAP?"));
    }

    // ── The market ──────────────────────────────────────────────

    /** Three venues; Xetra has an order book in which 9,000 pieces are wanted a little below the best price. */
    private void car() {
        market.listed(CAR, "ETR", "Xetra", "EUR");
        market.listed(CAR, "TDG", "Tradegate", "EUR");
        market.listed(CAR, "FRA", "Frankfurt", "EUR");
        market.quoted(CAR, "ETR", "51.98", "52.02", 900, Duration.ofSeconds(20));
        market.quoted(CAR, "TDG", "51.95", "52.05", 400, Duration.ofSeconds(30));
        market.quoted(CAR, "FRA", "51.80", "52.20", 100, Duration.ofSeconds(50));
        market.book(CAR, "ETR", List.of("51.98 900", "51.97 700", "51.95 9000", "51.93 800", "51.90 600"), List.of("52.02 30", "52.04 500", "52.05 600", "52.08 700", "52.10 500"));
    }

    private void chip() {
        market.listed(CHIP, "NYSE", "NYSE", "USD");
        market.listed(CHIP, "FRA", "Frankfurt", "EUR");
        market.quoted(CHIP, "NYSE", "129.95", "130.05", 300, Duration.ofSeconds(5));
        market.quoted(CHIP, "FRA", "103.60", "104.60", 300, Duration.ofSeconds(5));
    }

    /** Its issuer trades it directly, and Stuttgart copies one price on each side. */
    private void warrant() {
        market.callOnChips();
        market.listed(WARRANT, "STU", "Stuttgart", "EUR");
        market.listed(WARRANT, "X17", "LT Demo Bank", "EUR");
        market.quoted(WARRANT, "STU", "1.18", "1.22", 5000, Duration.ofSeconds(40));
        market.quoted(WARRANT, "X17", "1.19", "1.21", 20000, Duration.ofSeconds(4));
        market.book(WARRANT, "STU", List.of("1.18 5000"), List.of("1.22 5000"));
    }

    /** One small trade a minute on Xetra, every third of them a sale, and one more at the end. */
    private void trades(int minutes, TradeTick last) {
        List<TradeTick> ticks = new ArrayList<>();
        for (int k = 0; k < minutes; k++) {
            ticks.add(new TradeTick(NOW.minusSeconds(60L * (minutes - k)), new BigDecimal(k % 3 == 0 ? "51.98" : "52.02"), BigDecimal.valueOf(20 + k % 4 * 10)));
        }
        ticks.add(last);
        traded.put(CAR.id() + "@ETR", ticks);
    }

    /** On each of the last days 82,000 pieces in every hour from nine to half past five. */
    private static List<Candle> usual(HistoryRequest request) {
        if (request.period() == AggregationPeriod.ONE_DAY) return List.of();
        List<Candle> candles = new ArrayList<>();
        request.startDate().datesUntil(LocalDate.ofInstant(NOW, BERLIN)).filter(day -> day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY).forEach(day -> {
            for (int hour = 9; hour <= 17; hour++) {
                BigDecimal price = new BigDecimal(52);
                candles.add(new Candle(day.atTime(LocalTime.of(hour, 0)).atZone(BERLIN).toInstant(), price, price, price, price, 82_000));
            }
        });
        return candles;
    }

    private static FeeRule rule(String venue, String fee) {
        return new FeeRule("r" + venue, "", "", venue, "", "", null, null, LocalDate.of(2026, 1, 1), null, "EUR", null, null, FeeRule.Basis.ORDER_VOLUME,
                new FeeSchedule(new BigDecimal(fee), null, null, null), BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Beispiel", NOW);
    }

    // ── Asking ──────────────────────────────────────────────────

    /** @param given names and values in turn */
    private String ask(String tool, Object... given) {
        Map<String, Object> arguments = new HashMap<>();
        for (int k = 0; k < given.length; k += 2) arguments.put((String) given[k], given[k + 1]);
        DeskToolbox toolbox = new DeskToolbox();
        tools().register(toolbox);
        try {
            return ((DeskToolResult.Text) toolbox.find(tool).orElseThrow().handler().call(arguments)).text();
        } catch (RuntimeException refused) {
            throw refused;
        } catch (Exception failed) {
            throw new AssertionError(failed);
        }
    }

    /** What a model is told when it asks with something nobody can read. */
    private String refused(String tool, Object... given) {
        return assertThrows(IllegalArgumentException.class, () -> ask(tool, given)).getMessage();
    }

    private VenueTools tools() {
        Clock clock = Clock.fixed(NOW, BERLIN);
        TimeAndSales trades = new TimeAndSales((listing, request, onSnapshot, onError) -> {
            // Like a broker: from the start on, and no more than it was asked for.
            List<TradeTick> since = traded.getOrDefault(listing.id().value(), List.of()).stream().filter(tick -> !tick.time().isBefore(request.start())).limit(request.limit()).toList();
            onSnapshot.accept(new TickHistorySnapshot(listing, request, since, 0, NOW));
            return () -> { };
        }, clock);
        return new VenueTools(new VenueTools.Desk(market.overview(), market::securities, market.preference(), () -> reportsTrades ? trades : null, () -> costs, SmallMarket::rates,
                market::links, SpreadMemory.fresh(), new VenueHistories((listing, request) -> usual(request), clock),
                (instrument, side) -> UsualOrder.of(side, Optional.ofNullable(held), Optional.empty(), Money.eur("2000"))),
                Executors.newVirtualThreadPerTaskExecutor(), clock, BERLIN).waiting(Duration.ofMillis(500));
    }
}
