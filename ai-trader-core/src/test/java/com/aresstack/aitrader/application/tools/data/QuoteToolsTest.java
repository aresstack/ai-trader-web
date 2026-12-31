package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.NotConnected;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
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
import static com.aresstack.aitrader.application.tools.data.SmallMarket.INDEX;
import static com.aresstack.aitrader.application.tools.data.SmallMarket.WARRANT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuoteToolsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday, 16:30 in Berlin. */
    private static final Instant NOW = Instant.parse("2026-03-04T15:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);

    private final SmallMarket market = new SmallMarket(NOW);
    private final Map<String, DailySeries> kept = new HashMap<>();

    @Test
    void aShareComesWithPriceVenueTimeAndItsPast() {
        market.listed(CAR, "ETR", "Xetra", "EUR");
        market.priced(CAR, "ETR", "52.00", "50.00", "51.98", "52.02");
        kept.put(CAR.isin(), series(CAR, 40, 0.1));
        String text = quote("DEMO85");
        assertTrue(text.startsWith("Demo Auto AG (WKN DEMO85, ISIN DE0000000085)"), text);
        assertTrue(text.contains("Xetra: 52,00 €, +4 % zum Vortag (50,00), 16:29, Echtzeit"), text);
        assertTrue(text.contains("Geld 51,98, Brief 52,02, Spanne 0,08 %"), text);
        assertTrue(text.contains("Tag 49,50 bis 52,50; 1.234.567 Stück gehandelt"), text);
        assertTrue(text.contains("Entwicklung bis zum Schluss am Di. 03.03.: 1 Woche +"), text);
        assertTrue(text.contains("1 Monat +"), text);
        assertFalse(text.contains("3 Monate"), "Prices of forty days say nothing about three months: " + text);
        assertTrue(text.contains("Spanne seit"), text);
        assertTrue(text.contains("üblich am Tag ±"), text);
    }

    @Test
    void anAmericanShareIsQuotedAtHomeAndWhereTheUserTrades() {
        market.listed(CHIP, "NYSE", "NYSE", "USD");
        market.listed(CHIP, "FRA", "Frankfurt", "EUR");
        market.priced(CHIP, "NYSE", "130.00", "128.00", "129.95", "130.05");
        market.priced(CHIP, "FRA", "120.00", "118.00", "119.90", "120.10");
        String text = quote("DEMO10");
        assertTrue(text.indexOf("NYSE: 130,00 $") > 0 && text.indexOf("NYSE: 130,00 $") < text.indexOf("Frankfurt: 120,00 €"), text);
    }

    @Test
    void afterHoursAPriceOfZeroIsNoPrice() {
        market.listed(CAR, "ETR", "Xetra", "EUR");
        market.priced(CAR, "ETR", "52.00", "50.00", "0", "52.02");
        String text = quote("Demo Auto AG");
        assertTrue(text.contains("52,00 €"), text);
        assertFalse(text.contains("Spanne 100") || text.contains("Geld"), text);
    }

    @Test
    void aWarrantComesWithWhatIsBehindIt() {
        market.listed(CHIP, "NYSE", "NYSE", "USD");
        market.priced(CHIP, "NYSE", "130.00", "128.00", "129.95", "130.05");
        market.listed(WARRANT, "STU", "Stuttgart", "EUR");
        market.priced(WARRANT, "STU", "1.20", "1.00", "1.19", "1.21");
        market.callOnChips();
        String text = quote("DEMO01");
        assertTrue(text.contains("Stuttgart: 1,20 €, +20 % zum Vortag"), text);
        assertTrue(text.contains("Optionsschein (Call) auf Demo Chip Corp") || text.contains("auf Demo Chip Corp, gewinnt, wenn der Kurs steigt"), text);
        assertTrue(text.contains("Aus dem Geld: Der Kurs muss noch 7,7 % laufen"), text);
        assertTrue(text.contains("Kaufst du jetzt, muss die Aktie bis 18. Dezember 9 % steigen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet"), text);
        assertTrue(text.contains("Dahinter: Demo Chip Corp (WKN DEMO10"), text);
        assertTrue(text.contains("NYSE: 130,00 $"), text);

        // And the share names the warrants on it.
        assertTrue(quote("DEMO10").contains("im Programm schon vorkamen: Call Demo Chip 140 12/26 (WKN DEMO01"), quote("DEMO10"));
    }

    @Test
    void severalAreAskedAtOnceAndASlowOneHoldsNobodyUp() {
        market.listed(CAR, "ETR", "Xetra", "EUR");
        market.priced(CAR, "ETR", "52.00", "50.00", "51.98", "52.02");
        market.listed(CHIP, "NYSE", "NYSE", "USD");
        market.slow = new CountDownLatch(1);
        try {
            String text = tools().waiting(Duration.ofMillis(400)).quotes(List.of("DEMO10", "DEMO85", "Inc."));
            assertTrue(text.startsWith("DEMO10: Der Kurs kam nicht rechtzeitig."), text);
            assertTrue(text.contains("Xetra: 52,00 €"), text);
            assertEquals(2, text.split("\n\n").length, "\"Inc.\" is no name of its own: " + text);
        } finally {
            market.slow.countDown();
        }
    }

    @Test
    void aNameThatFitsSeveralIsNotGuessed() {
        for (String name : List.of("Beispiel Bank AG", "Beispiel Bau AG")) {
            market.add(SmallMarket.instrument("DE00000000" + name.length() + "0", "DEMO" + name.length(), name, "Aktie", "EUR"));
        }
        String text = quote("Beispiel");
        assertTrue(text.startsWith("„Beispiel“: Das können mehrere sein: "), text);
        assertTrue(text.contains("Beispiel Bank AG (WKN DEMO16") && text.contains("Beispiel Bau AG") && text.endsWith("Nenn die WKN oder ISIN."), text);
        // One of them is on the user's own list, so it is meant; the others are still named.
        assertTrue(quote("Demo").startsWith("Demo Auto AG (WKN DEMO85, ISIN DE0000000085) · auch möglich: "), quote("Demo"));
        assertEquals("„Nirgendwo“: Dazu finde ich kein Wertpapier.", quote("Nirgendwo"));
    }

    @Test
    void anIndexIsMeantByItsName() {
        market.listed(INDEX, "IX", "Index", "PKT");
        market.priced(INDEX, "IX", "25000", "24900", "0", "0");
        assertTrue(quote("demo index").contains("Index: 25.000,00 Punkte, +0,4 % zum Vortag"), quote("demo index"));
    }

    @Test
    void withoutAConnectionTheLastKeptCloseIsNamedWithItsDay() {
        kept.put(CAR.isin(), series(CAR, 40, 0.1));
        market.offline = new IllegalStateException("Nicht angemeldet.");
        String text = quote("Demo Auto");
        assertTrue(text.startsWith("Demo Auto AG (WKN DEMO85, ISIN DE0000000085)"), text);
        assertTrue(text.contains("Kein laufender Kurs: Nicht angemeldet."), text);
        assertTrue(text.contains("Letzter gespeicherter Schlusskurs: 53,90 € am 03.03.26"), text);
    }

    @Test
    void withoutAConnectionAnIndexIsStillTheIndex() {
        market.offline = new NotConnected();
        NamedSecurities.Found dax = market.securities().find("DAX");
        assertTrue(dax.known(), dax.problem());
        assertEquals("DE0008469008", dax.instrument().isin());
        assertTrue(dax.instrument().isIndex());
        assertEquals("Die Suche geht gerade nicht: Keine Verbindung zu comdirect: nicht angemeldet oder unterbrochen.", market.securities().find("Unbekannte Prüf AG").problem());
    }

    @Test
    void currenciesAreKnownByTheirPair() {
        String text = quote("EUR/USD");
        assertTrue(text.startsWith("EUR/USD: "), text);
        assertTrue(quote("Dollarkurs").startsWith("EUR/USD: "), quote("Dollarkurs"));
        assertTrue(quote("ABC-DEF").startsWith("„ABC-DEF“"), "No such currencies, so it is a security");
    }

    @Test
    void theToolSaysWhatIsMissing() throws Exception {
        DeskToolbox toolbox = new DeskToolbox();
        tools().register(toolbox);
        String answer = ((DeskToolResult.Text) toolbox.find("market_quote").orElseThrow().handler().call(Map.of("securities", " , "))).text();
        assertTrue(answer.startsWith("Nenn mindestens ein Wertpapier"), answer);
    }

    private String quote(String name) {
        return tools().quotes(List.of(name));
    }

    private QuoteTools tools() {
        DailyHistory history = new DailyHistory() {
            @Override public Optional<DailySeries> series(String isin, String name, HomeMarket home, int sessions) {
                return stored(isin, home);
            }

            @Override public Optional<DailySeries> stored(String isin, HomeMarket home) {
                return Optional.ofNullable(kept.get(isin));
            }
        };
        return new QuoteTools(market.securities(), market.overview(), market.preference(), () -> Optional.of(history), market::links,
                asked -> asked.equals(WARRANT) ? Optional.of(market.callNow(TODAY)) : Optional.empty(), CurrencyRates::none,
                Executors.newVirtualThreadPerTaskExecutor(), Clock.fixed(NOW, BERLIN), BERLIN);
    }

    /** Closes that rise by a step each day up to yesterday. */
    private static DailySeries series(Instrument instrument, int sessions, double step) {
        List<DailyBar> bars = new ArrayList<>();
        LocalDate day = TODAY.minusDays(1);
        for (int back = 0; back < sessions; day = day.minusDays(1)) {
            if (day.getDayOfWeek().getValue() > 5) continue;
            BigDecimal close = BigDecimal.valueOf(50 + (sessions - 1 - back) * step);
            bars.add(new DailyBar(day, close, close.add(BigDecimal.ONE), close.subtract(BigDecimal.ONE), close, null));
            back++;
        }
        return new DailySeries(instrument.isin(), instrument.id(), "", instrument.name(), instrument.wkn(),
                new Listing(new ListingId("home"), instrument.id(), "ETR", "Xetra", "EUR", BigDecimal.ONE), true, day, bars, NOW);
    }
}
