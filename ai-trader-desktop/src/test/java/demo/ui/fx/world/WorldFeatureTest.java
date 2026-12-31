package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.WorldImpact;
import demo.ui.fx.DemoDesk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The world situation in the assembled application: events, own shares and the advisors' tools fit together. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WorldFeatureTest {
    @TempDir Path home;
    private DemoDesk desk;

    @BeforeEach void start() throws Exception {
        desk = DemoDesk.open(home);
    }

    @AfterEach void stop() throws Exception {
        desk.close();
    }

    @Test void anAdvisorFollowsAnEventToTheUsersSharesAndTheirPrices() throws Exception {
        WorldImpact world = desk.services().find(WorldImpact.class).orElseThrow();
        assertTrue(world.own().size() >= 20, "the shares of both demo watchlists: " + world.own().size());
        // The prices come one share after the other, on a busy machine slower than the first of them.
        await("the prices of the user's shares are stored", () -> !ownShares(desk.call("world_impact", Map.of("case", "Zölle auf Halbleiter"))).contains("Keine Tageskurse"));

        String events = desk.call("world_cases", Map.of("own", true));
        assertTrue(events.contains("US-Zölle auf Halbleiter"), events);
        assertTrue(events.contains("Lumoptic Devices"), events);

        String impact = desk.call("world_impact", Map.of("case", "Zölle auf Halbleiter"));
        assertTrue(impact.contains("Lumoptic Devices"), impact);
        assertTrue(impact.contains("Halbleiter aus den USA"), impact);
        assertTrue(ownShares(impact).contains("Kurs "), impact);

        String back = desk.call("world_impact", Map.of("stock", "Demo Automobil AG"));
        assertTrue(back.contains("29 % des Umsatzes entstehen in China"), back);
        assertFalse(desk.call("world_news", Map.of()).isBlank(), "the older tools share the same reading of the world");
        assertTrue(List.of("world_cases", "world_impact", "world_news", "world_events", "world_markets").stream()
                .allMatch(tool -> desk.application().toolbox().find(tool).isPresent()));
    }

    private static String ownShares(String impact) {
        return impact.substring(impact.indexOf("Eigene Werte"), impact.indexOf("Weitere betroffene"));
    }
}
