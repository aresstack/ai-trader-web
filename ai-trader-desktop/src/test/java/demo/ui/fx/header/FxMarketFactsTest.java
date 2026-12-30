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
            assertEquals("– $", pair.text(), "no broker session, so no exchange rate and no invented one");
            double withoutNumber = pair.prefWidth(-1);
            pair.show(new MarketFacts.Fact("1,0677 $", ""));
            assertEquals(withoutNumber, pair.prefWidth(-1), 0.01, "nothing beside it moves when the number arrives");
            pair.show(new MarketFacts.Fact(MarketFacts.NO_PRICE, ""));
            double all = items.stream().mapToDouble(item -> item.prefWidth(-1) + 6).sum();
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

        // With a session the exchange rate runs, and its tooltip draws the course of the last 24 hours.
        java.time.Instant now = java.time.Instant.now();
        var instrument = new com.aresstack.aitrader.domain.Instrument("FX1", "EUR/USD", "Devisen", "USD", "", "", java.math.BigDecimal.ONE,
                List.of("FX"), "EURUSD", "Spot");
        var listing = new com.aresstack.aitrader.domain.Listing(new com.aresstack.aitrader.domain.ListingId("FX1.FX"), "FX1", "FX", "Devisen", "USD",
                java.math.BigDecimal.ONE);
        List<com.aresstack.aitrader.domain.Candle> candles = new java.util.ArrayList<>();
        for (int k = 120; k >= 1; k--) {
            java.math.BigDecimal price = java.math.BigDecimal.valueOf(1.0650 + 0.0040 * Math.sin(k / 9.0) + (120 - k) * 0.00002);
            candles.add(new com.aresstack.aitrader.domain.Candle(now.minus(java.time.Duration.ofMinutes(15L * k)), price, price, price, price, 0L));
        }
        var quote = new com.aresstack.aitrader.domain.MarketDataSnapshot(listing, "live",
                java.util.Optional.empty(), java.util.Optional.of(new com.aresstack.aitrader.domain.MarketDataSnapshot.Quote(new java.math.BigDecimal("1.0676"), null, now)),
                java.util.Optional.of(new com.aresstack.aitrader.domain.MarketDataSnapshot.Quote(new java.math.BigDecimal("1.0678"), null, now)),
                java.util.Optional.of(new java.math.BigDecimal("1.0640")), java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.empty(), now);
        var data = new com.aresstack.aitrader.application.port.MarketDataPort() {
            @Override public com.aresstack.aitrader.domain.MarketDataSnapshot load(com.aresstack.aitrader.domain.Listing asked) { return quote; }
            @Override public com.aresstack.aitrader.application.port.Subscription subscribe(com.aresstack.aitrader.domain.Listing asked,
                    java.util.function.Consumer<com.aresstack.aitrader.domain.MarketDataSnapshot> onSnapshot, java.util.function.Consumer<Throwable> onError) {
                onSnapshot.accept(quote);
                return () -> { };
            }
        };
        MarketOverview connected = new MarketOverview(query -> query.contains("/") ? List.of(instrument) : List.of(), asked -> List.of(listing),
                (asked, request) -> new com.aresstack.aitrader.domain.HistoricalDataSnapshot(asked, request.period(), candles, null, null), data, List::of);
        FxMarketFacts[] live = new FxMarketFacts[1];
        onFx(() -> {
            live[0] = new FxMarketFacts(() -> null, connected, null, Runnable::run);
            FxMarketFacts.Item rate = (FxMarketFacts.Item) live[0].items().get(2);
            assertFalse(rate.hasGraphic(), "no course before a session");
            live[0].follow(demo.ui.fx.connection.ConnectionController.State.CONNECTED);
            return null;
        });
        onFx(() -> null);
        onFx(() -> null);
        onFx(() -> {
            FxMarketFacts.Item rate = (FxMarketFacts.Item) live[0].items().get(2);
            assertEquals("1,0677 $", rate.text());
            assertTrue(rate.hasGraphic(), "the course is drawn into the tooltip");
            assertEquals("0,35 %", live[0].course().changeText(), "against the broker's own close of the day before");
            assertTrue(live[0].course().rangeText().startsWith("Ø 1,06"), live[0].course().rangeText());
            javafx.scene.layout.VBox frame = new javafx.scene.layout.VBox(live[0].course());
            frame.setStyle("-fx-background-color: -at-surface-raised; -fx-padding: 6 8 6 8;");
            Scene preview = new Scene(frame);
            preview.getStylesheets().addAll(scene[0].getStylesheets());
            frame.applyCss();
            frame.layout();
            snapshot(frame, "title-bar-pair-course");
            return null;
        });

        // The real thing: the mouse rests on the exchange rate in a window and the tooltip opens with the course.
        javafx.stage.Stage[] stage = new javafx.stage.Stage[1];
        onFx(() -> {
            FxMarketFacts.Item rate = (FxMarketFacts.Item) live[0].items().get(2);
            HBox row = new HBox(rate);
            row.getStyleClass().add("title-bar");
            row.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
            Scene window = new Scene(row, 420, 44);
            window.getStylesheets().addAll(scene[0].getStylesheets());
            stage[0] = new javafx.stage.Stage();
            stage[0].setScene(window);
            stage[0].setX(200);
            stage[0].setY(120);
            stage[0].show();
            return null;
        });
        Thread.sleep(600);
        onFx(() -> {
            FxMarketFacts.Item rate = (FxMarketFacts.Item) live[0].items().get(2);
            javafx.geometry.Bounds place = rate.localToScreen(rate.getBoundsInLocal());
            javafx.scene.robot.Robot robot = new javafx.scene.robot.Robot();
            // A click into the empty part of the row gives the window the focus a tooltip asks for.
            robot.mouseMove(place.getMinX() - 60, place.getCenterY());
            robot.mouseClick(javafx.scene.input.MouseButton.PRIMARY);
            return null;
        });
        for (int step = 4; step >= 0; step--) {
            int back = step * 12;
            Thread.sleep(120);
            onFx(() -> {
                FxMarketFacts.Item rate = (FxMarketFacts.Item) live[0].items().get(2);
                javafx.geometry.Bounds place = rate.localToScreen(rate.getBoundsInLocal());
                new javafx.scene.robot.Robot().mouseMove(place.getCenterX() - back, place.getCenterY());
                return null;
            });
        }
        Thread.sleep(2500);
        onFx(() -> {
            FxMarketFacts.Item rate = (FxMarketFacts.Item) live[0].items().get(2);
            assertTrue(rate.explaining(), "the tooltip opened under the resting mouse");
            WritableImage shot = new javafx.scene.robot.Robot().getScreenCapture(null, stage[0].getX(), stage[0].getY(), 760, 330);
            write(shot, "title-bar-pair-course-hover");
            stage[0].close();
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
        write(node.snapshot(parameters, null), name);
    }

    private static void write(WritableImage image, String name) throws Exception {
        File directory = new File("build/ui-preview");
        directory.mkdirs();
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
