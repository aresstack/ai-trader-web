package demo.ui.fx;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.chart.DrawingLayer;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.AdvisorRights;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What an advisor does inside a chart, against the assembled application in demo mode: it draws, switches
 * indicators, lets patterns glow and takes them away again; and it deletes the user's drawings only as the
 * user's setting says.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorChartToolsTest {
    @TempDir Path home;

    @Test void anAdvisorDrawsSwitchesIndicatorsAndHighlights() throws Exception {
        Properties before = (Properties) System.getProperties().clone();
        AdvisorRights.Level levelBefore = AdvisorRights.eraseUserDrawings();
        System.setProperty(DemoMode.PROPERTY, "true");
        System.setProperty(DemoMode.TIME_PROPERTY, "2026-03-02T11:30:00Z");
        System.setProperty("aitrader.home", home.toString());
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        AiTraderApplication application = new AiTraderApplication();
        Stage stage = onFx(() -> {
            Stage created = new Stage();
            application.start(created);
            created.setWidth(1500);
            created.setHeight(900);
            return created;
        });
        StringBuilder log = new StringBuilder();
        try {
            await("the demo connects", () -> onFx(() -> application.context().connection().state() == ConnectionController.State.CONNECTED));
            DeskToolbox tools = application.toolbox();
            String chartId = call(tools, "view_open", Map.of("kind", "chart", "instrument", "Demo Bank")).split(" ")[1];
            call(tools, "view_set", Map.of("panel", chartId, "setting", "Zeitraum", "value", "1 Jahr"));
            await("the chart found patterns", () -> call(tools, "view_read", Map.of("panel", chartId)).contains(" — "));
            // The desk comes with charts of its own: the one that was opened here is meant.
            CandleChart chart = onFx(() -> find(stage.getScene().getRoot().lookup("#instrument-panel-" + chartId)));
            assertNotNull(chart, "the chart is in the window");

            // Reading: what there is to work with.
            String read = call(tools, "chart_read", Map.of("panel", chartId, "candles", 5));
            log.append(read).append("\n\n");
            assertTrue(read.contains("Zeichenwerkzeuge (chart_draw): ") && read.contains("; trend-line (Trendlinie, 2 Punkte"), read);
            assertTrue(read.contains("Die letzten 5 Kerzen"), read);
            List<String> lastCandles = read.lines().dropWhile(line -> !line.startsWith("Die letzten")).skip(1).toList();
            String[] older = lastCandles.get(0).strip().split(" ");
            String[] newer = lastCandles.get(4).strip().split(" ");

            // Drawing: a trend line through two lows and a horizontal line at a price alone.
            String line = call(tools, "chart_draw", Map.of("panel", chartId, "tool", "trend-line",
                    "points", older[0] + " " + older[3] + "; " + newer[0] + " " + newer[3], "colour", "#e8890c"));
            log.append(line).append('\n');
            assertTrue(line.startsWith("Gezeichnet: Trendlinie"), line);
            String level = call(tools, "chart_draw", Map.of("panel", chartId, "tool", "horizontal-line", "points", newer[4]));
            log.append(level).append('\n');
            String label = call(tools, "chart_draw", Map.of("panel", chartId, "tool", "text", "points", older[0] + " " + older[2], "text", "Hier dreht es"));
            log.append(label).append("\n\n");
            List<Drawing> drawn = onFx(() -> chart.drawings().drawings());
            assertEquals(3, drawn.size());
            assertTrue(drawn.stream().allMatch(DrawingLayer::byAdvisor), "what the advisor drew is marked as its own");
            assertEquals(Double.parseDouble(older[3]), drawn.get(0).anchor(0).price(), 1e-6);
            IllegalArgumentException wrong = assertThrows(IllegalArgumentException.class,
                    () -> call(tools, "chart_draw", Map.of("panel", chartId, "tool", "trend-line", "points", "100")));
            assertTrue(wrong.getMessage().contains("genau 2 Punkte"), wrong.getMessage());

            // Deleting: its own freely, the user's only as the user set it.
            onFx(() -> {
                chart.drawings().add(Drawing.create("horizontal-line",
                        List.of(new ChartPoint(chart.candles().getLast().time(), Double.parseDouble(older[1]))), DrawingStyle.DEFAULT));
                chart.refresh();
                return null;
            });
            String listed = call(tools, "chart_read", Map.of("panel", chartId));
            assertTrue(listed.contains("· von dir") && listed.contains("· vom Nutzer"), listed);
            AtomicReference<String> asked = new AtomicReference<>();
            AdvisorRights.setEraseUserDrawings(AdvisorRights.Level.ASK);
            AdvisorRights.setAsker(question -> {
                asked.set(question);
                return false;
            });
            String kept = call(tools, "chart_erase", Map.of("panel", chartId, "drawings", "alle"));
            log.append(kept).append('\n');
            assertTrue(kept.startsWith("Gelöscht: 3 Zeichnungen."), kept);
            assertTrue(kept.contains("nicht zugestimmt"), kept);
            assertNotNull(asked.get(), "the user was asked");
            assertTrue(asked.get().contains("eine deiner Zeichnungen"), asked.get());
            assertEquals(1, onFx(() -> chart.drawings().drawings().size()), "the user's drawing stays after a no");
            AdvisorRights.setEraseUserDrawings(AdvisorRights.Level.NEVER);
            asked.set(null);
            String refused = call(tools, "chart_erase", Map.of("panel", chartId, "drawings", "alle"));
            log.append(refused).append('\n');
            assertTrue(refused.contains("eingestellt"), refused);
            assertEquals(null, asked.get(), "with 'never' nobody is asked");
            assertEquals(1, onFx(() -> chart.drawings().drawings().size()));
            AdvisorRights.setEraseUserDrawings(AdvisorRights.Level.ASK);
            AdvisorRights.setAsker(question -> true);
            String gone = call(tools, "chart_erase", Map.of("panel", chartId, "drawings", "alle"));
            log.append(gone).append("\n\n");
            assertEquals("Gelöscht: 1 Zeichnung.", gone);
            assertEquals(0, onFx(() -> chart.drawings().drawings().size()));

            // Indicators: shown, hidden, shown again; hiding keeps the configuration.
            String rsi = call(tools, "chart_indicator", Map.of("panel", chartId, "indicator", "rsi"));
            log.append(rsi).append('\n');
            assertTrue(call(tools, "chart_read", Map.of("panel", chartId)).contains("rsi · RSI 14 · Relative-Stärke-Index · zu sehen"));
            String average = call(tools, "chart_indicator", Map.of("panel", chartId, "indicator", "SMA", "parameters", "period=50"));
            log.append(average).append('\n');
            assertTrue(average.startsWith("SMA 50"), average);
            String hidden = call(tools, "chart_indicator", Map.of("panel", chartId, "indicator", "rsi", "show", false));
            log.append(hidden).append('\n');
            assertTrue(call(tools, "chart_read", Map.of("panel", chartId)).contains("rsi · RSI 14 · Relative-Stärke-Index · ausgeblendet"));
            String back = call(tools, "chart_indicator", Map.of("panel", chartId, "indicator", "rsi", "show", true));
            log.append(back).append("\n\n");
            assertTrue(back.contains("wieder eingeblendet"), back);
            await("the RSI is computed and drawn", () -> onFx(() -> chart.indicators().stream().anyMatch(result -> result.spec().type() == IndicatorType.RSI)));
            call(tools, "chart_indicator", Map.of("panel", chartId, "indicator", "rsi", "show", false));

            // Highlights: every pattern of a kind glows, each highlight in its own colour.
            String patterns = call(tools, "view_read", Map.of("panel", chartId));
            List<String> names = patterns.lines().filter(row -> row.contains(" — ")).map(row -> row.split(" — ")[1].split(" [(·]")[0].strip())
                    .distinct().toList();
            assertTrue(names.size() >= 2, "the demo year has two kinds of pattern: " + names);
            String first = call(tools, "chart_highlight", Map.of("panel", chartId, "pattern", names.get(0)));
            log.append(first).append('\n');
            assertTrue(first.startsWith("Hervorhebung h1 in Türkis: "), first);
            String second = call(tools, "chart_highlight", Map.of("panel", chartId, "pattern", names.get(1)));
            log.append(second).append('\n');
            assertTrue(second.contains(" in Pink: "), second);
            Thread.sleep(800);
            shot(stage, "advisor-chart-glow.png");
            assertTrue(onFx(() -> chart.glow().drawn()) > 0, "something glows in the picture");
            double[] spot = onFx(() -> chart.glow().firstSpot());
            assertTrue(onFx(() -> chart.glow().at(spot[0], spot[1]).isPresent()), "a right click finds the glowing pattern");
            // The user removes a highlight like a drawing: right click on it, then the menu.
            onFx(() -> {
                HistoricalChartView view = null;
                for (Node at = chart; at != null && view == null; at = at.getParent()) {
                    if (at instanceof HistoricalChartView found) view = found;
                }
                javafx.scene.control.ContextMenu menu = view.glowMenu(chart.glow().at(spot[0], spot[1]).orElseThrow());
                assertTrue(menu.getItems().stream().anyMatch(item -> "glow-remove-all".equals(item.getId())), "two highlights: all can go at once");
                menu.getItems().stream().filter(item -> "glow-remove".equals(item.getId())).findFirst().orElseThrow().fire();
                return null;
            });
            assertEquals(1, onFx(() -> chart.glow().highlights().size()), "the menu took the highlight away");
            call(tools, "chart_highlight", Map.of("panel", chartId, "pattern", names.get(0), "colour", "Türkis"));
            String none = assertThrows(IllegalArgumentException.class,
                    () -> call(tools, "chart_highlight", Map.of("panel", chartId, "pattern", "Gibtsnicht"))).getMessage();
            assertTrue(none.contains("kenne ich nicht"), none);
            String chosen = call(tools, "chart_highlight", Map.of("panel", chartId, "pattern", names.get(0), "colour", "gelb"));
            log.append(chosen).append('\n');
            assertTrue(chosen.contains(" in Gelb: "), chosen);
            assertEquals(2, onFx(() -> chart.glow().highlights().size()), "the same kind again replaces its highlight");
            if (onFx(() -> chart.glow().highlights().stream().noneMatch(highlight -> highlight.colour().equals("Pink")))) {
                call(tools, "chart_highlight", Map.of("panel", chartId, "pattern", names.get(1), "colour", "pink"));
            }
            String ended = call(tools, "chart_highlight_end", Map.of("panel", chartId, "highlight", "pink"));
            log.append(ended).append('\n');
            assertEquals(1, onFx(() -> chart.glow().highlights().size()));
            assertEquals("Alle Hervorhebungen sind weg.", call(tools, "chart_highlight_end", Map.of("panel", chartId)));
            assertFalse(onFx(() -> chart.glow().drawn() > 0 && chart.projection() != null && !chart.glow().highlights().isEmpty()));

            // Beside the chart, in percent: the index the share belongs to, another share by its name, and away again.
            String index = call(tools, "chart_compare", Map.of("panel", chartId, "with", "index"));
            log.append('\n').append(index).append('\n');
            assertTrue(index.startsWith("Demo-Index 12 steht jetzt daneben. Vergleich seit "), index);
            assertTrue(index.matches(".* Demo Bank [+-][\\d,]+ %, Demo-Index 12 [+-][\\d,]+ %\\. Der Wert im Chart lief (genauso|[\\d,]+ Prozentpunkte (besser|schlechter))\\."), index);
            String share = call(tools, "chart_compare", Map.of("panel", chartId, "with", "Demo Chemie AG"));
            log.append(share).append('\n');
            assertTrue(share.startsWith("Demo Chemie steht jetzt daneben."), share);
            assertTrue(call(tools, "chart_read", Map.of("panel", chartId)).contains("(chart_compare)"), "reading the chart tells of them");
            shot(stage, "advisor-chart-compare.png");
            String nothing = assertThrows(IllegalArgumentException.class,
                    () -> call(tools, "chart_compare", Map.of("panel", chartId, "with", "branche"))).getMessage();
            assertTrue(nothing.contains("kein Branchenindex"), nothing);
            assertEquals("Demo-Index 12 ist weg.", call(tools, "chart_compare", Map.of("panel", chartId, "with", "index", "show", false)).split("(?<=\\.) ")[0]);
            assertTrue(call(tools, "chart_compare", Map.of("panel", chartId)).contains("Demo Chemie"), "the other one stays");
            assertEquals("Demo Chemie ist weg.", call(tools, "chart_compare", Map.of("panel", chartId, "show", false)));
            assertEquals("Im Chart stand nichts daneben.", call(tools, "chart_compare", Map.of("panel", chartId, "show", false)));
        } finally {
            Files.createDirectories(Path.of("build", "ui-preview"));
            Files.writeString(Path.of("build", "ui-preview", "advisor-chart-tools.txt").toAbsolutePath(), log.toString());
            AdvisorRights.setAsker(null);
            AdvisorRights.setEraseUserDrawings(levelBefore);
            onFx(() -> {
                stage.close();
                application.stop();
                return null;
            });
            demo.ui.fx.research.news.MarketIntel.get().uninstall();
            System.setProperties(before);
        }
    }

    private static CandleChart find(Node node) {
        if (node instanceof CandleChart chart && chart.getScene() != null && !chart.candles().isEmpty()) return chart;
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                CandleChart found = find(child);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String call(DeskToolbox tools, String name, Map<String, Object> arguments) throws Exception {
        DeskToolResult result = tools.find(name).orElseThrow().handler().call(new java.util.HashMap<>(arguments));
        return ((DeskToolResult.Text) result).text();
    }

    private static void shot(Stage stage, String name) throws Exception {
        onFx(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            UiPreview.write(stage.getScene().getRoot(), name);
            return null;
        });
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("not in time: " + what);
            Thread.sleep(100);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(90, TimeUnit.SECONDS);
    }
}
