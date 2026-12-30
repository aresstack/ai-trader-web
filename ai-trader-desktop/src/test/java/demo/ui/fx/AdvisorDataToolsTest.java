package demo.ui.fx;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an advisor learns from the running program without opening a window. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorDataToolsTest {
    @TempDir
    Path home;

    @Test
    void anAdvisorKnowsPricesDatesPlansAndTheDepot() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            String several = desk.call("market_quote", Map.of("securities", "Demo Industrie AG, Demo-Index 12, EUR/USD"));
            assertTrue(several.contains("Demo Industrie AG (WKN DEMOA1") && several.contains(" zum Vortag ("), several);
            assertTrue(several.contains("52 Wochen ") && several.contains("1 Jahr "), several);
            assertTrue(several.contains(" Punkte, "), several);
            assertTrue(several.contains("1 EUR = "), several);

            String warrant = desk.call("market_quote", Map.of("securities", "DEMO01"));
            assertTrue(warrant.contains("Discount-Call auf Demo Industrie AG, gewinnt, wenn der Kurs steigt"), warrant);
            assertTrue(warrant.contains("Dahinter: Demo Industrie AG"), warrant);

            String dates = desk.call("calendar_events", Map.of("show", "all"));
            assertTrue(dates.startsWith("Alles vom 2. März bis 9. März:\n- ") && dates.contains("Quartalszahlen"), dates);
            String lastDay = desk.call("calendar_events", Map.of("security", "DEMO01", "to", "2026-06-30"));
            assertTrue(lastDay.contains("Der Schein läuft am Freitag, 19. Juni aus"), lastDay);

            String reports = desk.call("earnings_history", Map.of("security", "DEMO01"));
            assertTrue(reports.contains("Zahlen von Demo Industrie AG:\nDer Kurs bewegt sich nach Zahlen meist um "), reports);
            assertTrue(reports.contains("Als Nächstes: Quartalszahlen von Demo Industrie"), reports);
            assertEquals(8, reports.lines().filter(line -> line.startsWith("- ") && line.contains("Kurs danach ")).count(), reports);
            assertTrue(desk.call("earnings_history", Map.of("security", "Demo-Index 12")).contains("keine Firma, die Quartalszahlen meldet"));

            planTogether(desk);
            depotAndPractice(desk);
        }
    }

    /** A plan written down by an advisor is the user's plan: in the program's own store, with pieces for the warrant. */
    private static void planTogether(DemoDesk desk) throws Exception {
        String written = desk.call("plan_write", Map.of("security", "DEMO01", "idea", "Hält sich über 100", "entry", 102, "stop", 97, "target", 110));
        assertTrue(written.startsWith("Plan angelegt. ") && written.contains(" Stück Demo Discount-Call 1 (WKN DEMO01)"), written);
        assertTrue(written.contains("Demo Industrie AG (WKN DEMOA1) · aktiv"), written);
        assertEquals(1, desk.context().trading().plans().plans().size());
        String moved = desk.call("plan_write", Map.of("plan", "Demo Industrie", "stop", 98));
        assertTrue(moved.contains("Stopp von 97,00 € auf 98,00 €"), moved);
        assertTrue(desk.call("plan_list", Map.of()).contains("Demo Industrie AG (WKN DEMOA1) · „Hält sich über 100“"));
    }

    /** The bank's depot is read whichever depot the windows show, and never mixed up with the practice account. */
    private static void depotAndPractice(DemoDesk desk) throws Exception {
        String depot = desk.call("depot_read", Map.of());
        assertTrue(depot.startsWith("Depot bei der Bank: ") && depot.contains("Demo Discount-Call 1 (WKN DEMO01): 1.000 Stück"), depot);
        assertTrue(depot.contains("Guthaben 10.000,00 €") && depot.contains("Discount-Call auf Demo Industrie AG, Basispreis 78,00 €"), depot);
        var accounts = desk.context().accountOverview();
        desk.onFx(() -> {
            accounts.select(accounts.practice().orElseThrow().ownAccounts().getFirst());
            return null;
        });
        String practising = desk.call("depot_read", Map.of("part", "positions"));
        assertTrue(practising.startsWith("Depot bei der Bank: ") && practising.contains("Demo Discount-Call 1 (WKN DEMO01): 1.000 Stück"), practising);
        assertTrue(practising.contains("statt des Übungskontos") && !practising.contains("Guthaben 10.000"), practising);
    }
}
