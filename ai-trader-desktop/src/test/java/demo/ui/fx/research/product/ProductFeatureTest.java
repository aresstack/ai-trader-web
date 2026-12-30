package demo.ui.fx.research.product;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductLink.State;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.DemoDesk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

/** What the whole program in demo mode knows about the products of the demo. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductFeatureTest {
    private static final Instant NOW = Instant.parse("2026-03-02T11:30:00Z");
    private static final Duration PATIENCE = Duration.ofSeconds(20);

    @TempDir Path home;

    private static ProductLink ask(DemoDesk desk, InstrumentRef product) {
        ProductLinks links = desk.services().find(ProductLinks.class).orElseThrow();
        return links.await(ProductLinks.instrument(product), PATIENCE);
    }

    @Test void everyProductOfTheDemoLeadsToItsUnderlying() throws Exception {
        DemoBroker market = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(NOW, ZoneOffset.UTC)));
        market.connect();
        Instrument call = market.derivatives().example("DEMO-ARVX", ProductType.CLASSIC_CALL).orElseThrow();
        try (DemoDesk desk = DemoDesk.open(home)) {
            ProductLink discount = ask(desk, InstrumentRef.ofWkn("DEMO01", ""));
            assertEquals("Demo Industrie AG", discount.subject().name());
            assertEquals("DEMO-DC1", discount.instrument().id(), "found by its WKN alone");
            assertEquals(ProductType.DISCOUNT_CALL, discount.type());
            assertEquals("78.00", discount.terms().orElseThrow().strike().toPlainString());
            assertEquals("EUR", discount.listing().orElseThrow().currency());
            assertTrue(discount.daysLeft(LocalDate.of(2026, 3, 2)).orElseThrow() >= 90);

            ProductLink turbo = ask(desk, new InstrumentRef("DEMO-TL1", "", "", ""));
            assertEquals(discount.subject().id(), turbo.subject().id());
            assertTrue(turbo.endless());
            assertEquals("90.00", turbo.terms().orElseThrow().barrier().toPlainString());

            ProductLink american = ask(desk, InstrumentRef.of(call));
            assertEquals("DEMO-ARVX", american.subject().id());
            assertEquals("USD", american.listing().orElseThrow().currency(), "in the currency of the strike");

            assertEquals(State.ITSELF, ask(desk, new InstrumentRef("DEMO-A", "", "", "")).state());
            assertEquals(2, ask(desk, InstrumentRef.ofWkn("DEMO05", "")).candidates().size());
            assertEquals(State.UNKNOWN, ask(desk, InstrumentRef.ofWkn("NOPE99", "")).state());
        }
        String kept = Files.readString(home.resolve("research/product/links.json"));
        assertTrue(kept.contains("DEMO-ARVX"), "remembered for the next start");
    }
}
