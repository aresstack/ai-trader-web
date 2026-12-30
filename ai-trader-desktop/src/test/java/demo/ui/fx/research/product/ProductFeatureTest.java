package demo.ui.fx.research.product;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductLink.State;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.practice.PracticeDesk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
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

    /** The practice account has pieces of its own; they never count together with those of the bank. */
    private static void theChosenDepotTellsWhatIsHeld(DemoDesk desk, Instrument discount) throws Exception {
        ProductSituations situations = desk.services().find(ProductSituations.class).orElseThrow();
        Holdings holdings = desk.services().find(Holdings.class).orElseThrow();
        AccountOverviewController accounts = desk.context().accountOverview();
        AtomicInteger told = new AtomicInteger();
        AtomicReference<ProductSituation> followed = new AtomicReference<>();
        await("the depot of the bank", () -> onFx(() -> accounts.selectedProperty().get() != null && !accounts.practising()));
        await("its pieces", () -> holdings.of(discount).isPresent());
        BigDecimal atTheBank = holdings.of(discount).orElseThrow().quantity();
        try (Subscription changes = holdings.onChange(told::incrementAndGet); Subscription following = situations.follow(discount, followed::set)) {
            await("the value of them", () -> followed.get() != null && followed.get().holding().filter(holding -> holding.quantity().compareTo(atTheBank) == 0).isPresent());
            onFx(() -> {
                accounts.select(accounts.accounts().filtered(PracticeAccounts::isPractice).getFirst());
                return null;
            });
            BigDecimal practised = holdings.of(discount).orElseThrow().quantity();
            assertEquals(0, new BigDecimal("200").compareTo(practised), "what the demo's practice account has left of 400");
            assertNotEquals(0, practised.compareTo(atTheBank));
            BigDecimal paid = desk.services().find(PracticeDesk.class).orElseThrow().positions().stream()
                    .filter(position -> !position.model() && position.instrument().id().equals(discount.id())).findFirst().orElseThrow().averageCost();
            assertEquals(0, paid.compareTo(holdings.of(discount).orElseThrow().cost().orElseThrow()), "with the fee, as the depot window counts");
            assertTrue(told.get() > 0);
            await("the other value", () -> followed.get().holding().filter(holding -> holding.quantity().compareTo(practised) == 0).isPresent());
            onFx(() -> {
                accounts.select(accounts.accounts().filtered(account -> !PracticeAccounts.isPractice(account)).getFirst());
                return null;
            });
            await("back at the bank", () -> followed.get().holding().filter(holding -> holding.quantity().compareTo(atTheBank) == 0).isPresent());
        }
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

            theChosenDepotTellsWhatIsHeld(desk, discount.instrument());
        }
        String kept = Files.readString(home.resolve("research/product/links.json"));
        assertTrue(kept.contains("DEMO-ARVX"), "remembered for the next start");
    }
}
