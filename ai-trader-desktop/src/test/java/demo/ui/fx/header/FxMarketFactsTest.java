package demo.ui.fx.header;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.context.InterestRatesPort;
import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.domain.context.RateQuote;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.transform.Transform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The figures beside the clock fill from their publishers and leave a narrow title bar whole. Numbers are invented. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FxMarketFactsTest {
    @Test void ratesShowBesideTheirFlagsAndLeaveANarrowBarFromTheOutside() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        InterestRatesPort fed = rates("ny-fed", "New York Fed", "Hinweis der New York Fed",
                new RateQuote("EFFR", "Effektiver Leitzins der USA", "", LocalDate.parse("2026-12-28"), 3.58, "Zielband der Fed 3.50 bis 3.75 %"));
        InterestRatesPort ecb = rates("ecb", "Europäische Zentralbank", "Quelle: Statistik der EZB.",
                new RateQuote("ECBDFR", "Leitzins der EZB (Einlagesatz)", "", LocalDate.parse("2026-12-28"), 2.0, ""));
        MarketContext context = new MarketContext(List::of, null, List.of(fed, ecb), null, List.of(), Clock.systemUTC());
        MarketOverview market = new MarketOverview(query -> List.of(), instrument -> List.of(), List::of);

        FxMarketFacts[] facts = new FxMarketFacts[1];
        HBox[] bar = new HBox[1];
        Scene[] scene = new Scene[1];
        onFx(() -> {
            // Loading runs on the calling thread here, so the figures are filled when the constructor returns.
            facts[0] = new FxMarketFacts(() -> context, market, null, Runnable::run);
            bar[0] = new HBox(6);
            Region search = new Region();
            search.setMinWidth(300);
            search.setPrefWidth(300);
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            bar[0].getChildren().addAll(search, spacer);
            bar[0].getChildren().addAll(facts[0].items());
            Region clock = new Region();
            clock.setMinWidth(38);
            clock.setPrefWidth(38);
            bar[0].getChildren().add(clock);
            bar[0].getStyleClass().add("title-bar");
            scene[0] = new Scene(bar[0], 700, 44);
            scene[0].getStylesheets().add(demo.ui.fx.Theme.class.getResource("aitrader.css").toExternalForm());
            scene[0].getStylesheets().add(demo.ui.fx.Theme.class.getResource("theme-dark.css").toExternalForm());
            return null;
        });
        onFx(() -> null);
        List<Node> items = facts[0].items();
        FxMarketFacts.Item us = (FxMarketFacts.Item) items.get(0);
        FxMarketFacts.Item euro = (FxMarketFacts.Item) items.get(1);
        FxMarketFacts.Item pair = (FxMarketFacts.Item) items.get(2);
        onFx(() -> {
            bar[0].resize(700, 44);
            bar[0].applyCss();
            bar[0].layout();
            assertEquals("3,58 %", us.text());
            assertTrue(us.explanation().contains("Hinweis der New York Fed"), us.explanation());
            assertEquals("2,00 %", euro.text());
            assertEquals(MarketFacts.NONE, pair.text(), "no broker session, so no exchange rate and no invented one");
            double all = facts[0].shownWidth(6);
            facts[0].fit(all, 6);
            assertTrue(us.isManaged() && euro.isManaged() && pair.isManaged());
            snapshot(bar[0], "title-bar-market-facts");

            facts[0].fit(all - 10, 6);
            assertFalse(us.isManaged(), "the outermost figure leaves first");
            assertFalse(us.isVisible());
            assertTrue(euro.isManaged() && pair.isManaged());

            facts[0].fit(pair.prefWidth(-1) + 6, 6);
            assertFalse(euro.isManaged());
            assertTrue(pair.isManaged(), "the exchange rate next to the clock stays longest");

            facts[0].fit(20, 6);
            assertFalse(us.isManaged() || euro.isManaged() || pair.isManaged(), "no half figure");

            facts[0].fit(all, 6);
            assertTrue(us.isManaged() && euro.isManaged() && pair.isManaged(), "they come back with the room");
            return null;
        });
    }

    private static InterestRatesPort rates(String provider, String label, String notice, RateQuote quote) {
        return new InterestRatesPort() {
            @Override public String provider() { return provider; }
            @Override public String label() { return label; }
            @Override public String notice() { return notice; }
            @Override public List<RateQuote> recent(int days) { return List.of(quote); }
        };
    }

    private static void snapshot(Node node, String name) throws Exception {
        SnapshotParameters parameters = new SnapshotParameters();
        parameters.setTransform(Transform.scale(2, 2));
        File directory = new File("build/ui-preview");
        directory.mkdirs();
        WritableImage image = node.snapshot(parameters, null);
        int width = (int) image.getWidth(), height = (int) image.getHeight();
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) copy.setRGB(x, y, image.getPixelReader().getArgb(x, y));
        }
        ImageIO.write(copy, "png", new File(directory, name + ".png"));
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
