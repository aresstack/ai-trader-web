package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Shown;
import com.aresstack.aitrader.application.chart.EventPlaces;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.present.ChartPresentation;
import demo.ui.fx.settings.MemoryPreferences;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.theme.ThemeManager;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** In the running program: the marks at the time axis say what happened, open it, and leave when the user hides their kind. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartEventsInTheProgramTest {
    static {
        // A run that was stopped halfway leaves its choices on the computer; they must not decide here.
        MemoryPreferences.use();
    }

    @TempDir Path home;

    @AfterEach void back() throws Exception {
        fx(() -> {
            for (Kind kind : Kind.values()) EventControl.show(kind, true);
            ThemeManager.get().preview(Theme.METAL);
        });
    }

    @Test void theMarksTellWhatHappenedAndOpenIt() throws Exception {
        // The demo has bought and sold on some of the last days, so its clock and that of the chart have to agree.
        try (DemoDesk program = DemoDesk.open(home, Instant.now().toString())) {
            String panel = program.call("view_open", Map.of("kind", "chart", "instrument", "Demo Automobil")).split(" ")[1];
            program.call("view_set", Map.of("panel", panel, "setting", "Zeitraum", "value", "6 Monate"));
            HistoricalChartView view = onFx(() -> all(all(program.stage().getScene().getRoot(), PanelHost.class).stream().map(host -> host.widget(panel))
                    .filter(Objects::nonNull).findFirst().orElseThrow(), HistoricalChartView.class).getFirst());
            CandleChart chart = view.chart();
            await("a purchase, a sale and a report", () -> onFx(() -> events(chart, Kind.TRADE).size() == 2 && !events(chart, Kind.REPORT).isEmpty()));

            Event bought = onFx(() -> events(chart, Kind.TRADE).getFirst());
            assertEquals("K", bought.sign());
            fx(() -> mouse(chart, bought, MouseEvent.MOUSE_MOVED));
            await("the box beside the mark", () -> onFx(() -> !chart.eventBox().isEmpty()));
            List<String> said = onFx(chart::eventBox);
            assertTrue(said.stream().anyMatch(line -> line.startsWith("Gekauft, 50 Stück zu ") && line.endsWith(" €")), said.toString());
            assertTrue(said.stream().anyMatch(line -> line.endsWith(" % seitdem")), said.toString());
            program.shot("chart-events.png");
            fx(() -> ThemeManager.get().preview(Theme.DARK));
            fx(() -> mouse(chart, bought, MouseEvent.MOUSE_MOVED));
            program.shot("chart-events-dark.png");
            fx(() -> ThemeManager.get().preview(Theme.METAL));

            await("the news of the program", () -> onFx(() -> events(chart, Kind.NEWS).stream().anyMatch(news -> news.title().contains("Demo Automobil"))));
            // In so low and narrow a chart the analysts and the news share its mark; the advisor takes them out.
            program.call("view_set", Map.of("panel", panel, "setting", "Ereignisse: Analysten", "value", "ausgeblendet"));
            program.call("view_set", Map.of("panel", panel, "setting", "Ereignisse: Nachrichten", "value", "ausgeblendet"));
            await("the purchase has a mark of its own", () -> onFx(() -> mark(chart, bought).events().size() == 1));
            long orders = onFx(() -> windows(program, PanelKind.ORDERS));
            fx(() -> {
                for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) mouse(chart, bought, type);
            });
            await("the orders are open", () -> onFx(() -> windows(program, PanelKind.ORDERS) > orders));

            String read = program.call("view_read", Map.of("panel", panel));
            Event report = onFx(() -> events(chart, Kind.REPORT).getLast());
            assertTrue(read.contains(ChartPresentation.id(report)) && read.contains("Quartalszahlen"), read);
            fx(() -> mouse(chart, 5, 5, MouseEvent.MOUSE_MOVED));
            program.call("view_point", Map.of("panel", panel, "item", ChartPresentation.id(report)));
            await("the advisor shows the report", () -> onFx(() -> chart.eventBox().stream().anyMatch(line -> line.startsWith("Quartalszahlen"))));
            program.call("view_point_end", Map.of());
            await("the box is gone", () -> onFx(() -> chart.eventBox().isEmpty()));

            fx(() -> ((ButtonBase) view.lookup("#chart-events")).fire());
            await("the kinds are listed", () -> onFx(() -> control("chart-event-report", CheckBox.class).isPresent()));
            fx(() -> control("chart-event-report", CheckBox.class).orElseThrow().setSelected(false));
            await("no reports any more", () -> onFx(() -> events(chart, Kind.REPORT).isEmpty()));
            assertFalse(onFx(() -> events(chart, Kind.TRADE)).isEmpty(), "the others stay");
            fx(() -> control("chart-event-report", CheckBox.class).orElseThrow().setSelected(true));
            await("the reports are back", () -> onFx(() -> !events(chart, Kind.REPORT).isEmpty()));
        }
    }

    private static List<Event> events(CandleChart chart, Kind kind) {
        return chart.eventMarks().stream().flatMap(mark -> mark.events().stream()).map(Shown::event).filter(event -> event.kind() == kind).toList();
    }

    private static EventPlaces.Mark mark(CandleChart chart, Event event) {
        return chart.eventMarks().stream().filter(mark -> mark.events().stream().anyMatch(shown -> shown.event().equals(event))).findFirst().orElseThrow();
    }

    private static long windows(DemoDesk program, PanelKind kind) {
        return program.workspace().state().panels().stream().filter(panel -> panel.kind() == kind).count();
    }

    private static void mouse(CandleChart chart, Event event, javafx.event.EventType<MouseEvent> type) {
        Bounds box = chart.eventMark(event.id());
        mouse(chart, box.getCenterX(), box.getCenterY(), type);
    }

    private static void mouse(CandleChart chart, double x, double y, javafx.event.EventType<MouseEvent> type) {
        Node canvas = chart.getChildrenUnmodifiable().get(0);
        // An event without a pick carries places of the scene; the canvas gets them as its own.
        Point2D scene = canvas.localToScene(x, y), screen = canvas.localToScreen(x, y);
        boolean pressed = type != MouseEvent.MOUSE_MOVED;
        canvas.fireEvent(new MouseEvent(type, scene.getX(), scene.getY(), screen.getX(), screen.getY(), pressed ? MouseButton.PRIMARY : MouseButton.NONE, pressed ? 1 : 0,
                false, false, false, false, type == MouseEvent.MOUSE_PRESSED, false, false, true, false, true, null));
    }

    private static <T extends Node> List<T> all(Parent root, Class<T> kind) {
        List<T> found = new ArrayList<>();
        for (Node child : root.getChildrenUnmodifiable()) {
            if (kind.isInstance(child)) found.add(kind.cast(child));
            else if (child instanceof Parent parent) found.addAll(all(parent, kind));
        }
        return found;
    }

    private interface Step {
        void run() throws Exception;
    }

    private static void fx(Step step) throws Exception {
        onFx((Callable<Void>) () -> {
            step.run();
            return null;
        });
    }
}
