package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.FittingProducts.State;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.DemoDesk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The search in the running program, with its own prices, currency rates and "Mein Handel". */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FinderFeatureTest {
    @TempDir Path home;

    @Test void everyPartOfTheProgramCanAskForAFittingProduct() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            FittingProducts products = desk.services().find(FittingProducts.class).orElseThrow();
            CompletableFuture<Result> finished = new CompletableFuture<>();
            products.search(Request.usual(desk.instrument("DEMO-ARVX"), View.RISES), result -> {
                if (result.finished()) finished.complete(result);
            });
            Result result = finished.get(60, TimeUnit.SECONDS);
            assertEquals(State.DONE, result.state(), result.message());
            assertEquals("USD", result.currency());
            FittingProduct best = result.best().orElseThrow();
            assertEquals(ProductFamily.WARRANT, best.family());
            assertTrue(best.recommended(), best.product().name() + " " + best.broken());
        }
    }
}
