package demo.ui.fx.trading;

import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.theme.ThemeManager;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A trade drawn into the chart of the running program: its card says pieces and euros, and the plan and the practice account take over from it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TradeCardTest {
    private static final AccountId BANK = new AccountId("DEMO-DEPOT-1");
    private static final Pattern BOUGHT = Pattern.compile("([\\d.]+) Stück für ([\\d.,]+) €");

    @TempDir Path home;

    @AfterEach void back() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
    }

    @Test void whatIsDrawnIsCountedChangedAndHandedOver() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            CandleChart chart = chart(desk, "Demo Industrie AG", "6 Monate");
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            AccountId account = practice.broker().ownAccounts().getFirst();
            List<PracticeOrder> practised = practice.broker().practiceOrders(account);
            var ordered = List.copyOf(desk.account().orders(BANK));

            draw(chart, 40, 22, 0.94);
            counted();
            assertTrue(text("trade-card-product").startsWith("Call "), "the user usually buys warrants: " + text("trade-card-product"));
            assertEquals("18 Börsentage", text("trade-card-time"), "as long as the box is wide");
            within(text("trade-card-risk"), -100, 0);
            within(text("trade-card-chance"), 1, 5000);
            assertEquals("", text("trade-card-busy"));
            desk.shot("trade-card.png");
            onFx(() -> {
                ThemeManager.get().preview(Theme.DARK);
                return null;
            });
            desk.shot("trade-card-dark.png");

            // A longer trade: the right end is pulled over.
            Drawing drawn = drawing(chart);
            drag(chart, x(chart, drawn.anchor(ChanceRiskTool.STOP)), middle(chart, drawn), x(chart, drawn.anchor(ChanceRiskTool.STOP)) + 11 * step(chart), middle(chart, drawn));
            await("the holding time follows", () -> text("trade-card-time").equals("29 Börsentage"));
            counted();

            // The share itself instead, and the box remembers it.
            String warrant = text("trade-card-product"), pieces = text("trade-card-pieces");
            choose("Aktie");
            await("the share is counted", () -> text("trade-card-product").equals("Aktie") && !text("trade-card-pieces").equals(pieces));
            counted();
            onFx(() -> {
                chart.drawings().select(null);
                chart.refresh();
                return null;
            });
            await("the card is gone", () -> onFx(() -> control("trade-card", Node.class).isEmpty()));
            onFx(() -> {
                chart.drawings().select(drawn.id());
                chart.refresh();
                return null;
            });
            counted();
            assertEquals("Aktie", text("trade-card-product"));
            choose("Optionsscheine");
            await("a warrant again", () -> text("trade-card-product").startsWith("Call "));
            counted();
            assertEquals(warrant, text("trade-card-product"));

            // On to the plan: the same prices, the same warrant, the same time.
            ChanceRiskTool.Levels levels = ChanceRiskTool.levels(drawing(chart)).orElseThrow();
            String bought = text("trade-card-product"), many = pieces(text("trade-card-pieces"));
            press(chart, "trade-card-plan");
            await("the plan is open", () -> onFx(() -> control("trade-plan", Node.class).isPresent()));
            await("with the warrant", () -> onFx(() -> !control("plan-busy", Node.class).isPresent() && !control("plan-search-busy", Node.class).isPresent()) && !text("plan-pieces").isBlank());
            for (var price : Map.of("plan-entry", levels.entry(), "plan-stop", levels.stop(), "plan-target", levels.target()).entrySet()) {
                assertEquals(0, TradingText.parse(text(price.getKey())).orElseThrow().compareTo(BigDecimal.valueOf(price.getValue())), price.getKey() + " " + text(price.getKey()) + " " + levels);
            }
            assertTrue(text("plan-idea").startsWith("Im Chart gezeichnet: Kauf bei "), text("plan-idea"));
            assertEquals(many, pieces(text("plan-pieces")), "both count alike");
            assertEquals("29 Börsentage", text("plan-time"));
            assertTrue(onFx(() -> control("trade-plan", Parent.class).orElseThrow().lookupAll(".label").stream().filter(Labeled.class::isInstance)
                    .anyMatch(label -> ((Labeled) label).getText() != null && ((Labeled) label).getText().contains(bought.split(" bis ")[0]))), "the plan is about " + bought);
            assertTrue(desk.context().trading().plans().plans().isEmpty(), "nothing is kept before the user says so");

            // And into the practice account: filled in, never sent.
            press(chart, "plan-practise");
            await("the ticket is for the practice account", () -> onFx(() -> control("order-practice", Label.class).isPresent()) && many.equals(text("order-quantity")));
            Thread.sleep(500);
            assertEquals(practised, practice.broker().practiceOrders(account), "nothing was sent");
            assertEquals(ordered, desk.account().orders(BANK));
        }
    }

    @Test void anAdvisorDrawsReadsAndShowsATrade() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            CandleChart chart = chart(desk, "Demo Industrie AG", "6 Monate");
            assertTrue(desk.call("chart_read", Map.of("panel", panel)).contains("chance-risk (Chance und Risiko, 3 Punkte: Einstieg, Stopp und Ziel in beliebiger Reihenfolge"));
            List<String> days = onFx(() -> chart.candles().stream().map(candle -> candle.time().toString()).toList());
            double now = onFx(() -> chart.candles().getLast().close().doubleValue());
            String from = days.get(days.size() - 15), to = days.getLast();
            String said = desk.call("chart_draw", Map.of("panel", panel, "tool", "chance-risk", "points",
                    from + " " + rounded(now) + "; " + to + " " + rounded(now * 0.95) + "; " + to + " " + rounded(now * 1.12)));
            assertTrue(said.startsWith("Gezeichnet: Chance und Risiko mit der Id "), said);
            counted();
            Drawing drawn = drawing(chart);
            ChanceRiskTool.Levels levels = ChanceRiskTool.levels(drawn).orElseThrow();
            assertEquals(now, levels.entry(), 0.01);
            String read = desk.call("chart_read", Map.of("panel", panel));
            assertTrue(read.contains("ausgewählt, auf der Karte daneben: Einstieg "), read);
            assertTrue(read.contains(text("trade-card-pieces")) && read.contains("Risiko " + text("trade-card-risk")) && read.contains("Haltedauer "), read);

            String listed = desk.call("view_read", Map.of("panel", panel));
            assertTrue(listed.contains(drawn.id() + " — Zeichnung · Chance und Risiko · Einstieg "), listed);
            String shown = desk.call("view_point", Map.of("panel", panel, "target", drawn.id()));
            assertTrue(shown.startsWith("Hervorgehoben: "), shown);
            desk.shot("trade-card-advisor.png");
            desk.call("view_point_end", Map.of());

            // It goes on as the user would: with the button on the card.
            desk.call("view_press", Map.of("panel", panel, "button", "Handelsplan"));
            await("the plan is open", () -> onFx(() -> control("trade-plan", Node.class).isPresent()) && !text("plan-stop").isBlank());
            assertEquals(0, TradingText.parse(text("plan-stop")).orElseThrow().compareTo(BigDecimal.valueOf(levels.stop())));
        }
    }

    @Test void theWindowOfAWarrantPlansWithThatWarrant() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            CandleChart chart = chart(desk, "DI3CMA", "6 Monate");
            draw(chart, 25, 15, 0.95);
            counted();
            assertEquals("Call 145 bis Sept. 2027", text("trade-card-product"));
        }
    }

    // ---- helpers ----

    private String panel;

    /** A chart of its own for a security, with its prices there. */
    private CandleChart chart(DemoDesk desk, String instrument, String range) throws Exception {
        panel = desk.call("view_open", Map.of("kind", "chart", "instrument", instrument)).split(" ")[1];
        String id = panel;
        HistoricalChartView view = onFx(() -> all(all(desk.stage().getScene().getRoot(), PanelHost.class).stream().map(host -> host.widget(id)).filter(Objects::nonNull)
                .findFirst().orElseThrow(), HistoricalChartView.class).getFirst());
        desk.call("view_set", Map.of("panel", panel, "setting", "Zeitraum", "value", range));
        await("the prices of the range", () -> onFx(() -> view.chart().period() == AggregationPeriod.ONE_DAY && view.chart().candles().size() > 100 && view.chart().projection() != null));
        return view.chart();
    }

    /**
     * Draws with the mouse from the price of now down to the stop.
     *
     * @param from candles before the last one where the box begins
     * @param to   candles before the last one where it ends
     * @param stop stop as a part of the entry
     */
    private static void draw(CandleChart chart, int from, int to, double stop) throws Exception {
        onFx(() -> {
            chart.drawings().setActiveTool(chart.drawings().tools().find(ChanceRiskTool.ID).orElseThrow());
            return null;
        });
        double[] places = onFx(() -> {
            var projection = chart.projection();
            double price = chart.candles().getLast().close().doubleValue();
            int last = chart.candles().size() - 1;
            return new double[] {projection.xOfIndex(last - from), projection.y(price), projection.xOfIndex(last - to), projection.y(price * stop)};
        });
        drag(chart, places[0], places[1], places[2], places[3]);
        assertTrue(onFx(() -> chart.drawings().selected().isPresent()), "drawn");
    }

    private static Drawing drawing(CandleChart chart) throws Exception {
        return onFx(() -> chart.drawings().selected().orElseThrow());
    }

    private static double x(CandleChart chart, com.aresstack.aitrader.analysis.drawing.ChartPoint point) throws Exception {
        return onFx(() -> chart.projection().x(point));
    }

    private static double step(CandleChart chart) throws Exception {
        return onFx(() -> chart.projection().xOfIndex(1) - chart.projection().xOfIndex(0));
    }

    /** Between entry and target, where no price can be taken. */
    private static double middle(CandleChart chart, Drawing drawing) throws Exception {
        return onFx(() -> chart.projection().y(drawing.anchor(ChanceRiskTool.ENTRY)) / 2 + chart.projection().y(drawing.anchor(ChanceRiskTool.TARGET)) / 2);
    }

    private static void drag(CandleChart chart, double x, double y, double toX, double toY) throws Exception {
        onFx(() -> {
            mouse(chart, x, y, MouseEvent.MOUSE_MOVED);
            mouse(chart, x, y, MouseEvent.MOUSE_PRESSED);
            for (int i = 1; i <= 4; i++) mouse(chart, x + (toX - x) * i / 4, y + (toY - y) * i / 4, MouseEvent.MOUSE_DRAGGED);
            mouse(chart, toX, toY, MouseEvent.MOUSE_RELEASED);
            return null;
        });
    }

    private static void mouse(CandleChart chart, double x, double y, EventType<MouseEvent> type) {
        Node canvas = chart.getChildrenUnmodifiable().getFirst();
        // An event without a pick carries places of the scene; the canvas gets them as its own.
        Point2D scene = canvas.localToScene(x, y), screen = canvas.localToScreen(x, y);
        boolean moved = type == MouseEvent.MOUSE_MOVED, down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
        canvas.fireEvent(new MouseEvent(type, scene.getX(), scene.getY(), screen.getX(), screen.getY(), moved ? MouseButton.NONE : MouseButton.PRIMARY, moved ? 0 : 1,
                false, false, false, false, down, false, false, true, false, true, null));
    }

    /** Figures are there and the search for products has ended. */
    private static void counted() throws Exception {
        await("the card has its figures", () -> BOUGHT.matcher(text("trade-card-pieces")).matches() && onFx(() -> control("trade-card-busy", Node.class).isEmpty()));
        // Another look follows as soon as the mouse rests.
        Thread.sleep(800);
        await("and stays with them", () -> BOUGHT.matcher(text("trade-card-pieces")).matches() && onFx(() -> control("trade-card-busy", Node.class).isEmpty()));
    }

    private static String pieces(String text) {
        Matcher bought = Pattern.compile("^([\\d.]+)").matcher(text);
        assertTrue(bought.find(), text);
        return bought.group(1).replace(".", "");
    }

    private static void within(String euros, double least, double most) {
        double value = TradingText.parse(euros.replace("€", "").replace("+", "").replace("−", "-").strip()).orElseThrow().doubleValue();
        assertTrue(value >= least && value <= most, euros);
        assertNotEquals(0, value);
    }

    private static void choose(String kind) throws Exception {
        onFx(() -> {
            MenuButton what = control("trade-card-product", MenuButton.class).orElseThrow();
            what.show();
            MenuItem entry = what.getItems().stream().filter(item -> kind.equals(item.getText())).findFirst().orElseThrow();
            what.hide();
            assertFalse(entry.isDisable());
            entry.fire();
            return null;
        });
    }

    /** A button on the card; the plan has some with the same names. */
    private static void press(CandleChart chart, String id) throws Exception {
        await(id + " can be pressed", () -> onFx(() -> chart.lookup("#" + id) instanceof ButtonBase button && !button.isDisabled()));
        javafx.application.Platform.runLater(() -> ((ButtonBase) chart.lookup("#" + id)).fire());
    }

    private static String text(String id) throws Exception {
        return onFx(() -> control(id, Node.class).map(node -> node instanceof TextInputControl field ? field.getText() : node instanceof Labeled label ? label.getText() : "").orElse(""));
    }

    private static String rounded(double price) {
        return String.format(java.util.Locale.ROOT, "%.2f", price);
    }

    private static <T extends Node> List<T> all(Parent root, Class<T> kind) {
        List<T> found = new ArrayList<>();
        for (Node child : root.getChildrenUnmodifiable()) {
            if (kind.isInstance(child)) found.add(kind.cast(child));
            else if (child instanceof Parent parent) found.addAll(all(parent, kind));
        }
        return found;
    }
}
