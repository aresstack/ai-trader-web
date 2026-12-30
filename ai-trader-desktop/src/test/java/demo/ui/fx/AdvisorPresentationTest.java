package demo.ui.fx;

import demo.ui.fx.present.Presentable;
import demo.ui.fx.present.Spotlight;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The advisor's presentation tools against the assembled application in demo mode: every kind of window can be
 * read, a chart pattern and a table row are framed, and the order window is shown but not operated.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorPresentationTest {
    /**
     * Windows that paint a picture and do not yet say what is in it: an advisor can open them, set their
     * controls and read their texts, but cannot name or frame a single tile, bar or country. A window that newly
     * paints fails the test until it implements {@link Presentable} (or, if that has to wait, is listed here).
     */
    private static final Set<PanelKind> PICTURE_NOT_READ = Set.of();

    @TempDir Path home;

    @Test void anAdvisorPresentsInEveryWindow() throws Exception {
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

            // A chart, its patterns, and one of them framed.
            String opened = call(tools, "view_open", Map.of("kind", "chart", "instrument", "Demo Bank"));
            log.append(opened).append("\n\n");
            String chartId = opened.split(" ")[1];
            // The demo's minutes of one morning are too quiet for a formation; a year of days has some.
            log.append(call(tools, "view_set", Map.of("panel", chartId, "setting", "Zeitraum", "value", "1 Jahr"))).append("\n\n");
            try {
                await("the chart found patterns", () -> call(tools, "view_read", Map.of("panel", chartId)).contains(" — "));
            } finally {
                log.append(call(tools, "view_read", Map.of("panel", chartId))).append("\n\n");
                shot(stage, "advisor-chart-opened.png");
            }
            String chart = call(tools, "view_read", Map.of("panel", chartId));
            log.append(chart).append("\n\n");
            assertTrue(chart.contains("Erkannte Muster im Chart"), chart);
            String pattern = chart.lines().filter(line -> line.contains(" — ") && !line.contains("Kerzenmuster")).findFirst()
                    .orElseGet(() -> chart.lines().filter(line -> line.contains(" — ")).findFirst().orElseThrow());
            String patternId = pattern.strip().split(" — ")[0];
            var settingsBefore = onFx(() -> application.workspaces().active().state().panel(chartId).orElseThrow().settings());
            String pointed = call(tools, "view_point", Map.of("panel", chartId, "target", patternId));
            log.append(pointed).append("\n\n");
            assertTrue(pointed.startsWith("Hervorgehoben: "), pointed);
            Thread.sleep(400);
            Bounds frame = onFx(() -> Spotlight.get().bounds());
            assertNotNull(frame, "the pattern is framed");
            assertTrue(frame.getWidth() > 10 && frame.getHeight() > 10, frame.toString());
            shot(stage, "advisor-points-at-pattern.png");
            assertEquals(settingsBefore, onFx(() -> application.workspaces().active().state().panel(chartId).orElseThrow().settings()),
                    "pointing changes none of the chart's settings");

            // The chart's range is a setting like any other.
            assertTrue(chart.contains("Zeitraum = 1 Jahr"), chart);

            // Where it is set: the menu opens with the entry marked, and closes again with the frame.
            String where = call(tools, "view_point", Map.of("panel", chartId, "target", "Zeitraum"));
            log.append(where).append("\n\n");
            assertTrue(where.startsWith("Geöffnet: das Menü „Chart-Einstellungen“, hervorgehoben darin: Zeitraum: 1 Jahr"), where);
            shot(stage, "advisor-opens-chart-settings.png");
            String keys = call(tools, "view_point", Map.of("panel", chartId, "target", "Chart-Einstellungen > Maus und Tasten"));
            log.append(keys).append("\n\n");
            assertTrue(keys.contains("Darin steht: "), keys);

            // The user clicks: the frame goes.
            call(tools, "view_point", Map.of("panel", chartId, "target", "Analyse"));
            assertTrue(onFx(() -> Spotlight.get().showing()));
            onFx(() -> {
                javafx.event.Event.fireEvent(stage.getScene().getRoot(), new MouseEvent(MouseEvent.MOUSE_PRESSED, 5, 5, 5, 5,
                        MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, false, false, false, null));
                return null;
            });
            assertFalse(onFx(() -> Spotlight.get().showing()), "a click of the user ends the frame");

            // Every kind of window opens and offers something to read; which do not is listed above.
            Set<String> silent = new TreeSet<>();
            Map<PanelKind, String> texts = new LinkedHashMap<>();
            for (PanelKind kind : PanelKind.values()) {
                application.workspaces().execute(WorkspaceCommand.OpenPanel.of(kind)).get(20, TimeUnit.SECONDS);
                onFx(() -> null);
            }
            Thread.sleep(2500);
            for (PanelKind kind : PanelKind.values()) {
                List<PanelState> panels = onFx(() -> application.workspaces().active().state().panels().stream()
                        .filter(panel -> panel.kind() == kind).toList());
                if (panels.isEmpty()) continue;
                String text = call(tools, "view_read", Map.of("panel", panels.get(0).panelId(), "rows", 5));
                texts.put(kind, text);
                log.append("── ").append(kind).append('\n').append(text).append("\n\n");
                assertFalse(text.contains("nichts Lesbares"), kind + " offers an advisor nothing: " + text);
                if (text.contains("malt außerdem ein Bild")) silent.add(kind.name());
            }
            Files.writeString(Path.of("build", "ui-preview", "advisor-view-read.txt").toAbsolutePath(), log.toString());
            Set<String> allowed = new TreeSet<>();
            PICTURE_NOT_READ.forEach(kind -> allowed.add(kind.name()));
            silent.removeAll(allowed);
            assertEquals(Set.of(), silent, "windows that paint a picture an advisor cannot read, and are not known for it");

            // A row of a table is framed where it stands.
            String list = call(tools, "view_list", Map.of());
            assertTrue(list.contains("news"), list);
            String row = call(tools, "view_point", Map.of("panel", "news", "target", "1"));
            assertTrue(row.startsWith("Hervorgehoben: Zeile 1"), row);
            Thread.sleep(400);
            assertNotNull(onFx(() -> Spotlight.get().bounds()), "the news row is framed");
            shot(stage, "advisor-points-at-news.png");
            call(tools, "view_point_end", Map.of());
            assertNull(onFx(() -> Spotlight.get().bounds()));

            // The second act: a headline, the sector it is about in the market overview, then a chart of one of its companies.
            String headline = call(tools, "view_point", Map.of("panel", "news", "target", "Industrie"));
            log.append("── Nachricht\n").append(headline).append("\n\n");
            assertTrue(headline.contains("Industrie"), headline);
            String overview = onFx(() -> application.workspaces().active().state().panelOfKind(PanelKind.INDICES).orElseThrow().panelId());
            call(tools, "view_open", Map.of("kind", "indices"));
            log.append(call(tools, "view_set", Map.of("panel", overview, "setting", "Unternehmen", "value", "an"))).append('\n');
            log.append(call(tools, "view_set", Map.of("panel", overview, "setting", "Branche", "value", "Industrie"))).append('\n');
            Thread.sleep(600);
            String sector = call(tools, "view_read", Map.of("panel", overview));
            log.append("── Marktübersicht nach Branche\n").append(sector).append("\n\n");
            assertTrue(sector.contains("Branche = Industrie"), sector);
            String company = call(tools, "view_point", Map.of("panel", overview, "target", "Demo Industrie"));
            log.append(company).append("\n\n");
            Thread.sleep(400);
            shot(stage, "advisor-points-at-sector-company.png");
            String second = call(tools, "view_open", Map.of("kind", "chart", "instrument", "Demo Industrie AG"));
            assertTrue(second.contains("Demo Industrie AG"), second);

            // The order window is shown and read, never filled in.
            // What a window paints is named and framed too: a tile of the map, a line of the timeframes,
            // a fiscal year, a trading place on the globe.
            log.append(call(tools, "view_open", Map.of("kind", "market_map"))).append('\n');
            log.append(call(tools, "view_set", Map.of("panel", "market_map", "setting", "Aktienuniversum", "value", "Demo-Universum"))).append('\n');
            try {
                await("the map has tiles", () -> call(tools, "view_read", Map.of("panel", "market_map")).contains(" — "));
            } finally {
                log.append("── Marktkarte, Demo-Universum\n").append(call(tools, "view_read", Map.of("panel", "market_map"))).append("\n\n");
            }
            String map = call(tools, "view_read", Map.of("panel", "market_map"));
            String tile = map.lines().filter(line -> line.contains(" — ")).findFirst().orElseThrow().trim().split(" — ")[0];
            painted(tools, stage, log, "market_map", tile, "advisor-points-at-map.png");
            painted(tools, stage, log, "timeframes", "1J", "advisor-points-at-timeframe.png");
            painted(tools, stage, log, "fundamental_chart", "2025", "advisor-points-at-year.png");
            // With all 34 windows open the globe's window hangs over the edge of the desk: pointing moves it in.
            painted(tools, stage, log, "world", "frankfurt", "advisor-points-at-place.png");

            // What the globe shows is within reach without its window: overview, indexes, headlines, releases.
            String world = call(tools, "world_overview", Map.of());
            log.append("── Weltlage ohne Fenster\n").append(world).append("\n\n");
            assertTrue(world.contains("Leitindizes · ") && world.contains("mit Kurs"), world);
            String japan = call(tools, "world_markets", Map.of("place", "Japan"));
            log.append(japan).append("\n\n");
            assertTrue(japan.contains("Japan | Nikkei 225 | "), japan);
            String worldNews = call(tools, "world_news", Map.of("from", "2026-02-01"));
            log.append(worldNews).append("\n\n");
            assertTrue(worldNews.contains("Quellen: "), worldNews);
            log.append(call(tools, "world_events", Map.of())).append("\n\n");

            String order = texts.get(PanelKind.ORDER);
            assertNotNull(order);
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                    () -> call(tools, "view_set", Map.of("panel", "order", "setting", "Stück", "value", "10")));
            assertTrue(refused.getMessage().contains("nur"), refused.getMessage());
            for (String button : List.of("Senden", "Prüfen", "Aktualisieren")) {
                refused = assertThrows(IllegalArgumentException.class, () -> call(tools, "view_press", Map.of("panel", "order", "button", button)));
                assertTrue(refused.getMessage().contains("nur"), refused.getMessage());
            }
            // Its buttons are named all the same, so an advisor can show where they are.
            assertTrue(order.contains("Knöpfe, die der Nutzer drückt") && order.contains("Senden"), order);
            assertTrue(call(tools, "view_point", Map.of("panel", "order", "target", "Senden")).contains("Knopf „Senden“"));

            theProgramItself(tools, application, log);
        } finally {
            Files.createDirectories(Path.of("build", "ui-preview"));
            Files.writeString(Path.of("build", "ui-preview", "advisor-view-read.txt").toAbsolutePath(), log.toString());
            onFx(() -> {
                Spotlight.get().clear();
                stage.close();
                application.stop();
                return null;
            });
            demo.ui.fx.research.news.MarketIntel.get().uninstall();
            System.setProperties(before);
        }
    }

    /** The main window around the windows, how windows are arranged, and which buttons an advisor may press. */
    private static void theProgramItself(DeskToolbox tools, AiTraderApplication application, StringBuilder log) throws Exception {
        String program = call(tools, "view_read", Map.of("panel", "programm"));
        log.append("── Programm\n").append(program).append("\n\n");
        assertTrue(program.contains("Perspektive = ") && program.contains("Knöpfe, die der Nutzer drückt"), program);
        assertTrue(call(tools, "view_point", Map.of("panel", "programm", "target", "Perspektive")).startsWith("Hervorgehoben: "));
        assertThrows(IllegalArgumentException.class, () -> call(tools, "view_press", Map.of("panel", "programm", "button", "Schließen")));

        // A window is maximised, put back and closed again.
        String opened = call(tools, "view_open", Map.of("kind", "event_calendar"));
        String calendar = opened.split(" ")[1];
        call(tools, "view_window", Map.of("panel", calendar, "action", "maximieren"));
        assertTrue(onFx(() -> application.workspaces().active().state().panel(calendar).orElseThrow().maximized()));
        call(tools, "view_window", Map.of("panel", calendar, "action", "wiederherstellen"));
        assertFalse(onFx(() -> application.workspaces().active().state().panel(calendar).orElseThrow().maximized()));

        // The globe hands its buttons for the day over; "Schließen" of the frame it does not.
        call(tools, "view_open", Map.of("kind", "world"));
        String day = call(tools, "view_press", Map.of("panel", "world", "button", "Einen Tag voraus"));
        assertTrue(day.contains("ist gedrückt"), day);
        assertTrue(call(tools, "view_read", Map.of("panel", "world")).contains("Zeitpunkt in Tagen ab heute = 1"));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> call(tools, "view_press", Map.of("panel", "world", "button", "Schließen")));
        assertTrue(refused.getMessage().contains("Drücken darfst du"), refused.getMessage());
        assertThrows(IllegalArgumentException.class, () -> call(tools, "view_point", Map.of("panel", "world", "target", "Schließen > Ja")));
        assertTrue(onFx(() -> application.workspaces().active().state().panelOfKind(PanelKind.WORLD).isPresent()), "pointing closes no window");

        assertTrue(call(tools, "view_window", Map.of("panel", calendar, "action", "schließen")).contains("geschlossen"));
        assertTrue(onFx(() -> application.workspaces().active().state().panel(calendar).isEmpty()));

        // A perspective is a choice of the program.
        String before = onFx(() -> application.workspaces().active().state().name());
        assertTrue(call(tools, "view_open", Map.of("kind", "Weltlage")).startsWith("Die Perspektive „Weltlage“")
                || call(tools, "view_open", Map.of("kind", "Depot")).startsWith("Fenster "));
        call(tools, "view_set", Map.of("panel", "programm", "setting", "Perspektive", "value", before));
        await("back in the first perspective", () -> onFx(() -> application.workspaces().active().state().name().equals(before)));
    }

    private static String call(DeskToolbox tools, String name, Map<String, Object> arguments) throws Exception {
        DeskToolResult result = tools.find(name).orElseThrow().handler().call(new java.util.HashMap<>(arguments));
        return ((DeskToolResult.Text) result).text();
    }

    private void painted(DeskToolbox tools, Stage stage, StringBuilder log, String panel, String target, String file) throws Exception {
        call(tools, "view_open", Map.of("kind", panel));
        String pointed = call(tools, "view_point", Map.of("panel", panel, "target", target));
        log.append(pointed).append('\n');
        assertTrue(pointed.startsWith("Hervorgehoben: "), pointed);
        Thread.sleep(500);
        Bounds frame = onFx(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            Spotlight.get().place();
            return Spotlight.get().bounds();
        });
        assertNotNull(frame, panel + ": framed");
        assertTrue(frame.getWidth() > 4 && frame.getHeight() > 4, panel + ": " + frame);
        shot(stage, file);
    }

    private static void shot(Stage stage, String name) throws Exception {
        onFx(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            Spotlight.get().place();
            UiPreview.write(stage.getScene().getRoot(), name);
            return null;
        });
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
