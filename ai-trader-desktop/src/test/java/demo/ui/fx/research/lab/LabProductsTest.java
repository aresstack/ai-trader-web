package demo.ui.fx.research.lab;

import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** The invented warrants and certificates of the demo as a script gets them. */
class LabProductsTest {
    /** A discount call on Demo Industrie from 78 to 110, a tenth of it, until 19.06.2026. */
    private static final String CALL = "DEMO01";
    /** A knock-out on the same share without an end; strike and barrier at 90. */
    private static final String TURBO = "DEMO04";

    @TempDir Path home;
    private DemoLab lab;

    @BeforeEach void openTheLab() {
        lab = new DemoLab(home);
        lab.calculateProducts();
    }

    private PythonFrame product(String name, List<Integer> days, boolean touched) {
        return lab.data.answer("product", Map.of("name", name, "days", days, "touched", touched));
    }

    private String missing(Map<String, Object> question) {
        return assertThrows(PythonData.Missing.class, () -> lab.data.answer("product", question)).getMessage();
    }

    /** What stands in a column where the share has this price. */
    private static double at(PythonFrame frame, String day, double share) {
        List<?> prices = frame.columns().get("underlying");
        int row = IntStream.range(0, prices.size()).filter(one -> Math.abs((Double) prices.get(one) - share) < 1e-9).findFirst().orElseThrow();
        return (Double) frame.columns().get(day).get(row);
    }

    @Test void aWarrantIsATableOfPricesAndDays() {
        PythonFrame call = lab.data.answer("product", Map.of("name", CALL));
        assertEquals(List.of("underlying", "0", "7", "30", "91", "107"), List.copyOf(call.columns().keySet()), "the last day is always there");
        Map<String, Object> about = call.about();
        assertEquals("Discount-Call auf Demo Industrie AG", about.get("name"));
        assertEquals(List.of("Discount-Call", true, "Demo Industrie AG", "EUR", "EUR"), List.of(about.get("kind"), about.get("rises"), about.get("underlying"), about.get("currency"), about.get("price_currency")));
        assertEquals(List.of(78.0, 110.0, "2026-06-19", 107, false), List.of(about.get("strike"), about.get("cap"), about.get("last_day"), about.get("days"), about.get("watched")));
        assertNull(about.get("barrier"));
        assertNull(about.get("factor"));

        double now = (Double) about.get("price"), bid = (Double) about.get("bid"), ask = (Double) about.get("ask");
        assertEquals(bid, at(call, "0", now), 1e-6, "sold at once it brings the bid");
        assertEquals(3.2, at(call, "107", now * 3), 1e-6, "in the end the way from strike to cap at most");
        assertEquals(0, at(call, "107", 78), 0.0011);
        // Whoever pays the ask needs that much above the strike. The user's own purchase price would give another figure.
        assertEquals(78 + ask * 10, (Double) about.get("break_even"), 0.011);
        List<?> prices = call.columns().get("underlying");
        assertEquals(prices.stream().sorted().toList(), prices);
        assertTrue((Double) prices.getFirst() < now * 0.21 && (Double) prices.getLast() > now * 2.99);
        assertTrue(call.origin().startsWith("Discount-Call auf Demo Industrie AG, Basispreis 78,00 €, Höchstbetrag ab 110,00 €, läuft bis 19.06.2026 (DEMO01): Kurs vom 04.03.2026, "), call.origin());
    }

    @Test void aKnockOutEndsAtItsBarrier() {
        PythonFrame turbo = product(TURBO, List.of(30), false);
        assertEquals(List.of("underlying", "30"), List.copyOf(turbo.columns().keySet()), "without a last day only what was asked for");
        assertEquals(List.of("Turbo Long", 90.0, true, ""), List.of(turbo.about().get("kind"), turbo.about().get("barrier"), turbo.about().get("watched"), turbo.about().get("last_day")));
        assertNull(turbo.about().get("days"));
        assertEquals(0, at(turbo, "30", 90));
        double now = (Double) turbo.about().get("price");
        assertTrue(at(turbo, "30", now) > 1, turbo.about().toString());
        // Touched on the way it is gone, wherever the share stands afterwards.
        assertTrue(product(TURBO, List.of(30), true).columns().get("30").stream().allMatch(value -> (Double) value == 0));
    }

    @Test void afterTheLastDayThereIsNothingToAsk() {
        assertEquals(List.of("underlying", "2", "107"), List.copyOf(product(CALL, List.of(400, 2, -3 + 5, 9999), false).columns().keySet()));
        assertEquals("Höchstens 60 Tage auf einmal, nicht 90.", missing(Map.of("name", CALL, "days", IntStream.range(0, 90).boxed().toList())));
    }

    /** For an order as large as the user's usually are; how many pieces the user has nobody learns. */
    @Test void whatAnOrderOfTheUsualSizeCosts() {
        List<String> fees = List.of("stake", "fee_buy", "fee_sell", "fee_share", "fees_assumed");
        Map<String, Object> unknown = product(CALL, List.of(0), false).about();
        assertTrue(fees.stream().allMatch(one -> unknown.containsKey(one) && unknown.get(one) == null), unknown.toString());
        lab.services.provide(TraderProfiles.class, new TraderProfiles(new TraderProfiles.Store() {
            @Override public Optional<TraderProfile> load() {
                return Optional.of(TraderProfile.standard().withStakePerTrade(Money.eur("1500")));
            }

            @Override public void save(TraderProfile profile) {
            }
        }, Runnable::run));
        Map<String, Object> about = product(CALL, List.of(0), false).about();
        assertEquals(List.of(1500.0, 10.0, 10.0, 10.0, true), fees.stream().map(about::get).toList(), "there is no price list in this test, so every order counts as ten euros");
    }

    /** Whoever speaks of an index says its article, and it counts in points. */
    @Test void aProductOnAnIndexNamesItAsPeopleDo() {
        lab.commonNames.put(DemoIndexes.ALL_ISIN, "Demo 12");
        Map<String, Object> about = product(lab.product(DemoIndexes.ALL_ISIN, ProductType.CLASSIC_CALL), List.of(30), false).about();
        assertEquals(List.of("Call auf den Demo 12", "Demo 12", "", "EUR"),
                List.of(about.get("name"), about.get("underlying_name"), about.get("price_currency"), about.get("currency")));
    }

    @Test void aShareIsNoProduct() {
        assertEquals("Demo Bank AG (XX00DEMOS068) ist kein Optionsschein, kein Knock-out und kein Zertifikat.", missing(Map.of("name", "Demo Bank AG")));
    }
}
