package com.aresstack.aitrader.adapter.local.cost;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.FeeTools;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the advisors read about fees, with the price list the program brings along. */
class FeeToolsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T12:00:00Z"), ZoneOffset.UTC);

    @TempDir Path directory;
    private final DeskToolbox toolbox = new DeskToolbox();

    @BeforeEach void register() {
        CostPlanning costs = CostModule.create(TradingEnvironment.forTest(TradingMode.LIVE, CLOCK), new JsonFeeTariffSource(directory));
        FeeTools.register(toolbox, () -> costs, () -> Money.eur("2000"), CLOCK);
    }

    private String ask(Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) toolbox.find("trader_fees").orElseThrow().call(arguments)).text();
    }

    @Test void theUsualOrdersAreNamedForWhatTheUserPutsIntoOneTrade() throws Exception {
        String said = ask(Map.of());
        assertTrue(said.startsWith("Gebühren für 2.000,00 EUR je Order. Grundlage: Preis- und Leistungsverzeichnis der comdirect, gültig ab 15.07.2026."), said);
        assertTrue(said.contains("\nOptionsschein oder Zertifikat von einer anderen Bank: eine Order 9,90 EUR, Kauf und Verkauf 19,80 EUR, "
                + "dafür muss der Kurs um 0,99 % steigen\n"), said);
        assertTrue(said.contains("Société Générale: eine Order 0,00 EUR"), said);
        assertTrue(said.contains("Aktie in New York: eine Order 12,90 EUR und dazu die Kosten der Börse dort"), said);
        assertTrue(ask(Map.of("amount", 500)).contains("Société Générale: eine Order 9,90 EUR"), "free only from 1,000 euro on");
    }

    @Test void oneOrderIsAnsweredExactlyAndWhatIsUnknownStaysUnknown() throws Exception {
        assertTrue(ask(Map.of("product", "warrant", "issuer", "Morgan Stanley", "amount", 1000)).contains("\nDiese Order: eine Order 0,00 EUR.") );
        assertTrue(ask(Map.of("product", "knock-out", "issuer", "Morgan Stanley", "amount", 1000)).contains("Diese Order: eine Order 9,90 EUR."));
        assertTrue(ask(Map.of("product", "share", "venue", "Tradegate", "amount", 10000)).contains("Diese Order: eine Order 32,40 EUR."));
        String unknown = ask(Map.of("product", "warrant", "amount", 1000));
        assertTrue(unknown.contains("Diese Order: unbekannt. "), "it depends on the bank that issues it: " + unknown);
        assertThrows(IllegalArgumentException.class, () -> ask(Map.of("product", "bond")));
        assertThrows(IllegalArgumentException.class, () -> ask(Map.of("amount", 0)));
        assertEquals(1, toolbox.tools().stream().filter(tool -> tool.name().startsWith("trader_")).count());
    }
}
