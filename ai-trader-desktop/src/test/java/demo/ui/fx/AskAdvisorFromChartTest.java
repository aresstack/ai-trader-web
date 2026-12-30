package demo.ui.fx;

import demo.ui.fx.chart.CandleChart;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * In the running program, with the real mouse: a right-click on a pattern's symbol in a chart opens a menu, its
 * entry hands the pattern to the advisor, the advisor window comes on screen with the pattern attached and
 * offers questions about it, and a click on one asks it.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AskAdvisorFromChartTest {
    @TempDir Path home;
    private Robot robot;

    @Test void aRightClickOnAPatternAsksTheAdvisor() throws Exception {
        Properties before = (Properties) System.getProperties().clone();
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
            AdvisorComposer.get().clear();
            Stage created = new Stage();
            application.start(created);
            created.setX(20);
            created.setY(20);
            created.setWidth(1500);
            created.setHeight(900);
            robot = new Robot();
            return created;
        });
        try {
            await("the demo connects", () -> onFx(() -> application.context().connection().state() == ConnectionController.State.CONNECTED));
            // From the start page to where the windows are.
            application.workspaces().execute(new com.aresstack.aitrader.application.workspace.WorkspaceCommand.ActivatePerspective("market")).get(10, TimeUnit.SECONDS);
            DeskToolbox tools = application.toolbox();
            String chartId = call(tools, "view_open", Map.of("kind", "chart", "instrument", "Demo Bank")).split(" ")[1];
            call(tools, "view_set", Map.of("panel", chartId, "setting", "Zeitraum", "value", "1 Jahr"));
            await("the chart found patterns", () -> call(tools, "view_read", Map.of("panel", chartId)).contains(" — "));
            // The advisor window is closed, as for somebody who never used it.
            onFx(() -> {
                var state = application.workspaces().active().state();
                state.panels().stream().filter(panel -> panel.kind() == PanelKind.ASSISTANT).forEach(panel ->
                        application.workspaces().execute(new com.aresstack.aitrader.application.workspace.WorkspaceCommand.ClosePanel(panel.panelId())));
                return null;
            });
            Thread.sleep(400);
            CandleChart chart = onFx(() -> {
                stage.getScene().getRoot().applyCss();
                stage.getScene().getRoot().layout();
                // The desk comes with charts of its own: the one that was opened here is meant.
                return charts(stage.getScene().getRoot().lookup("#instrument-panel-" + chartId)).stream()
                        .filter(one -> !one.patterns().isEmpty()).findFirst().orElseThrow();
            });
            double[] symbol = onFx(() -> {
                for (PatternKind kind : PatternKind.of(PatternCategory.CHART)) {
                    double[] at = chart.patternLayer().symbolAt(kind);
                    if (at != null && kind != PatternKind.AUTO_TREND) return at;
                }
                return chart.patternLayer().roundMarkers().isEmpty() ? null : chart.patternLayer().roundMarkers().get(0);
            });
            assertNotNull(symbol, "a pattern symbol in the chart");
            String name = onFx(() -> chart.patternLayer().matchesAt(symbol[0], symbol[1]).get(0).kind().label());

            // The real mouse: right-click on the symbol, then a click on the menu's entry.
            Node canvas = chart.getChildrenUnmodifiable().get(0);
            Point2D onScreen = onFx(() -> canvas.localToScreen(symbol[0], symbol[1]));
            press(onScreen, MouseButton.SECONDARY);
            Node entry = null;
            for (int tries = 0; tries < 30 && entry == null; tries++) {
                Thread.sleep(100);
                entry = onFx(() -> {
                    for (Window window : Window.getWindows()) {
                        if (!(window instanceof javafx.scene.control.ContextMenu menu) || !menu.isShowing()) continue;
                        if (menu.getItems().stream().noneMatch(item -> "pattern-ask-advisor".equals(item.getId()))) continue;
                        return menu.getScene().getRoot().lookup(".menu-item");
                    }
                    return null;
                });
            }
            assertNotNull(entry, "the menu with „Berater fragen“ is open");
            screen("ask-advisor-menu");
            Node item = entry;
            Bounds bounds = onFx(() -> item.localToScreen(item.getBoundsInLocal()));
            press(new Point2D(bounds.getCenterX(), bounds.getCenterY()), MouseButton.PRIMARY);

            await("the advisor window is on screen with the pattern attached", () -> onFx(() -> {
                var state = application.workspaces().active().state();
                boolean open = state.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.ASSISTANT
                        && (state.inCenter(panel.panelId()) ? !panel.minimized() : state.tools().isOpen(panel.panelId())));
                return open && visible(stage, ".advisor-attachment") != null && visible(stage, ".advisor-tag") != null;
            }));
            onFx(() -> {
                assertEquals(1, AdvisorComposer.get().attached().size());
                AdvisorAttachment attached = AdvisorComposer.get().attached().get(0);
                assertEquals(name, attached.title());
                assertTrue(attached.details().contains("Fenster " + chartId), attached.details());
                assertTrue(attached.details().contains("Demo Bank"), attached.details());
                assertTrue(attached.details().contains("Muster-Id "), attached.details());
                assertTrue(attached.details().contains("Zeitraum 1 Jahr"), attached.details());
                // The right-click was in the chart: it is the window worked in last.
                assertEquals(chartId, AdvisorComposer.get().lastView().orElseThrow().panelId());
                return null;
            });
            Thread.sleep(300);
            screen("ask-advisor-attached");

            // A real click on the first offered question: it does not vanish or change under the mouse, it is asked.
            Node tag = onFx(() -> visible(stage, ".advisor-tag"));
            String label = ((javafx.scene.control.Button) tag).getText();
            Bounds tagBounds = onFx(() -> tag.localToScreen(tag.getBoundsInLocal()));
            press(new Point2D(tagBounds.getCenterX(), tagBounds.getCenterY()), MouseButton.PRIMARY);
            assertEquals("Erklären", label);
            await("the question is asked", () -> onFx(() -> demo.ui.fx.assistant.Staff.desk().staff().stream()
                    .flatMap(advisor -> demo.ui.fx.assistant.Staff.desk().conversation(advisor.id()).stream())
                    .anyMatch(message -> message.text().startsWith("Erklär mir dieses Muster") && message.text().contains("Muster-Id "))));
            onFx(() -> {
                assertTrue(AdvisorComposer.get().attached().isEmpty());
                return null;
            });
            Thread.sleep(300);
            screen("ask-advisor-asked");

            // The same menu lets the pattern glow, as an advisor would do it, and takes the glow away again.
            HistoricalChartView chartView = onFx(() -> {
                for (Node at = chart; at != null; at = at.getParent()) {
                    if (at instanceof HistoricalChartView found) return found;
                }
                return null;
            });
            var asked = onFx(() -> chart.patternLayer().matchesAt(symbol[0], symbol[1]).subList(0, 1));
            onFx(() -> {
                var menu = chartView.patternMenu(asked);
                assertTrue(menu.getItems().stream().noneMatch(line -> "glow-remove".equals(line.getId())));
                menu.getItems().stream().filter(line -> "pattern-glow-one".equals(line.getId())).findFirst().orElseThrow().fire();
                return null;
            });
            await("the pattern glows", () -> onFx(() -> chartView.highlights().size() == 1
                    && chart.glow().matches(chartView.highlights().get(0)).size() == 1));
            Thread.sleep(700);
            screen("ask-advisor-glow-one");
            onFx(() -> {
                var menu = chartView.patternMenu(asked);
                assertTrue(menu.getItems().stream().noneMatch(line -> "pattern-glow-one".equals(line.getId())), "it glows: removing stands there instead");
                assertTrue(menu.getItems().stream().anyMatch(line -> "pattern-ask-advisor".equals(line.getId())));
                menu.getItems().stream().filter(line -> "glow-remove".equals(line.getId())).findFirst().orElseThrow().fire();
                assertEquals(0, chartView.highlights().size());
                chartView.patternMenu(asked).getItems().stream().filter(line -> "pattern-glow-kind".equals(line.getId())).findFirst().orElseThrow().fire();
                return null;
            });
            await("all of its kind glow", () -> onFx(() -> chartView.highlights().size() == 1
                    && !chart.glow().matches(chartView.highlights().get(0)).isEmpty()));
            onFx(() -> {
                assertTrue(chart.glow().matches(chartView.highlights().get(0)).stream().allMatch(match -> match.kind() == asked.get(0).kind()));
                chartView.endHighlight(null);
                return null;
            });

            // The list of patterns an advisor reads is cut where a chart has hundreds. A pattern it leaves out is
            // still found: by its id, as an attachment names it, and by a search for its kind or its time.
            String plain = call(tools, "view_read", Map.of("panel", chartId));
            assertTrue(plain.contains("weitere sind hier nicht aufgeführt"), plain);
            var left = onFx(() -> chart.patterns().stream().filter(match -> match.endIndex() < chart.candles().size()
                    && !plain.contains(demo.ui.fx.chart.PatternLayer.id(match) + " — ")).findFirst().orElseThrow());
            String leftId = demo.ui.fx.chart.PatternLayer.id(left);
            String leftName = left.kind().label();
            String byId = call(tools, "view_read", Map.of("panel", chartId, "containing", leftId));
            assertTrue(byId.contains("(1 von "), byId);
            assertTrue(byId.contains(leftId + " — " + leftName), byId);
            String framed = call(tools, "view_point", Map.of("panel", chartId, "target", leftId));
            assertTrue(framed.startsWith("Hervorgehoben: " + leftName), framed);
            Thread.sleep(300);
            assertNotNull(onFx(() -> {
                demo.ui.fx.present.Spotlight.get().place();
                return demo.ui.fx.present.Spotlight.get().bounds();
            }), "the pattern the list left out is framed");
            // A search by kind lists every one of that kind, and pointing by the kind's name takes one named exactly so.
            long ofKind = onFx(() -> chart.patterns().stream().filter(match -> match.kind() == left.kind()
                    && match.endIndex() < chart.candles().size()).count());
            String byKind = call(tools, "view_read", Map.of("panel", chartId, "containing", leftName));
            assertTrue(byKind.lines().filter(line -> line.contains(" — " + leftName + " ")).count() >= Math.min(ofKind, 60), byKind);
            String byName = call(tools, "view_point", Map.of("panel", chartId, "target", leftName));
            assertTrue(byName.startsWith("Hervorgehoben: " + leftName + " "), byName);
            // What glows is said and listed, however long the list: the advisor sees what the user marked.
            onFx(() -> chartView.highlight(leftName, java.util.EnumSet.of(left.kind()), null, ""));
            await("the kind glows", () -> onFx(() -> chartView.highlights().size() == 1
                    && chart.glow().matches(chartView.highlights().get(0)).size() == ofKind));
            String glowing = call(tools, "view_read", Map.of("panel", chartId));
            assertEquals(ofKind, glowing.lines().filter(line -> line.contains(" · leuchtet ")).count(), glowing);
            assertTrue(glowing.contains(leftId + " — "), glowing);
            onFx(() -> {
                chartView.endHighlight(null);
                demo.ui.fx.present.Spotlight.get().clear();
                return null;
            });

            // A headline of the news window is handed over the same way.
            call(tools, "view_open", Map.of("kind", "news"));
            Thread.sleep(500);
            javafx.scene.control.TableView<?> news = onFx(() -> {
                for (Node table : stage.getScene().getRoot().lookupAll(".table-view")) {
                    if (table instanceof javafx.scene.control.TableView<?> view && view.getContextMenu() != null
                            && view.getContextMenu().getItems().stream().anyMatch(one -> "news-ask-advisor".equals(one.getId()))) return view;
                }
                return null;
            });
            assertNotNull(news, "the news table offers the advisor");
            onFx(() -> {
                news.getContextMenu().getOnShowing().handle(null);
                assertTrue(news.getContextMenu().getItems().get(0).isDisable(), "greyed out without a headline");
                news.getSelectionModel().select(0);
                news.getContextMenu().getOnShowing().handle(null);
                news.getContextMenu().getItems().get(0).fire();
                assertEquals(1, AdvisorComposer.get().attached().size());
                AdvisorAttachment attached = AdvisorComposer.get().attached().get(0);
                assertEquals("Nachricht", attached.kind());
                assertTrue(attached.details().contains("Überschrift: "), attached.details());
                return null;
            });
            // The advisor finds the attached headline by its words, whatever row it is in.
            String headline = onFx(() -> AdvisorComposer.get().attached().get(0).details().lines()
                    .filter(line -> line.startsWith("Überschrift: ")).findFirst().orElseThrow().substring("Überschrift: ".length()));
            String newsId = onFx(() -> AdvisorComposer.get().attached().get(0).details().split(" ")[1]);
            String pointed = call(tools, "view_point", Map.of("panel", newsId, "target", headline));
            // Its row or the link to it in the reading pane, whichever carries these words on screen.
            assertTrue(pointed.startsWith("Hervorgehoben: ") && pointed.contains(headline), pointed);
            Thread.sleep(300);
            assertEquals("Zusammenfassen", onFx(() -> ((javafx.scene.control.Button) visible(stage, ".advisor-tag")).getText()));
            screen("ask-advisor-news");
        } finally {
            onFx(() -> {
                AdvisorComposer.get().clear();
                stage.close();
                application.stop();
                return null;
            });
            demo.ui.fx.research.news.MarketIntel.get().uninstall();
            System.setProperties(before);
        }
    }

    private static Node visible(Stage stage, String selector) {
        for (Node node : stage.getScene().getRoot().lookupAll(selector)) {
            boolean shown = node.getScene() != null;
            for (Node up = node; up != null && shown; up = up.getParent()) shown = up.isVisible();
            if (shown) return node;
        }
        return null;
    }

    private static java.util.List<CandleChart> charts(Node node) {
        java.util.List<CandleChart> found = new java.util.ArrayList<>();
        if (node instanceof CandleChart chart) found.add(chart);
        if (node instanceof Parent parent) parent.getChildrenUnmodifiable().forEach(child -> found.addAll(charts(child)));
        return found;
    }

    private void press(Point2D at, MouseButton button) throws Exception {
        onFx(() -> {
            robot.mouseMove(at);
            return null;
        });
        Thread.sleep(150);
        onFx(() -> {
            robot.mousePress(button);
            return null;
        });
        Thread.sleep(80);
        onFx(() -> {
            robot.mouseRelease(button);
            return null;
        });
        Thread.sleep(250);
    }

    private void screen(String name) throws Exception {
        onFx(() -> {
            var image = robot.getScreenCapture(null, 20, 20, 1500, 900);
            int width = (int) image.getWidth(), height = (int) image.getHeight();
            BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) copy.setRGB(x, y, image.getPixelReader().getArgb(x, y));
            }
            File directory = new File("build/ui-preview");
            directory.mkdirs();
            ImageIO.write(copy, "png", new File(directory, name + ".png"));
            return null;
        });
    }

    private static String call(DeskToolbox tools, String name, Map<String, Object> arguments) throws Exception {
        DeskToolResult result = tools.find(name).orElseThrow().handler().call(new java.util.HashMap<>(arguments));
        return ((DeskToolResult.Text) result).text();
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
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
