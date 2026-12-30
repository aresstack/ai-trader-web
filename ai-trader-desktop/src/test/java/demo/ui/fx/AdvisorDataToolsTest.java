package demo.ui.fx;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an advisor learns from the running program without opening a window. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorDataToolsTest {
    @TempDir
    Path home;

    @Test
    void anAdvisorKnowsPricesAndWhatIsBehindAWarrant() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            String several = desk.call("market_quote", Map.of("securities", "Demo Industrie AG, Demo-Index 12, EUR/USD"));
            assertTrue(several.contains("Demo Industrie AG (WKN DEMOA1") && several.contains(" zum Vortag ("), several);
            assertTrue(several.contains("52 Wochen ") && several.contains("1 Jahr "), several);
            assertTrue(several.contains(" Punkte, "), several);
            assertTrue(several.contains("1 EUR = "), several);

            String warrant = desk.call("market_quote", Map.of("securities", "DEMO01"));
            assertTrue(warrant.contains("Discount-Call auf Demo Industrie AG, gewinnt, wenn der Kurs steigt"), warrant);
            assertTrue(warrant.contains("Dahinter: Demo Industrie AG"), warrant);
        }
    }
}
