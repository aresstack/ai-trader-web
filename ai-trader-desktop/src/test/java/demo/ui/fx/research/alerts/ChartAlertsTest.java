package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.TrendLineTool;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.SearchableChoice;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Alarms on what the chart shows: averages, the RSI, signals of indicators, and lines the user has drawn. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartAlertsTest {
    @TempDir Path home;
    private DemoDesk program;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        if (program != null) program.close();
    }

    private AlertDesk desk() {
        return program.services().find(AlertDesk.class).orElseThrow();
    }

    private AlertActions actions() {
        return program.services().find(AlertActions.class).orElseThrow();
    }

    private AlertInput strip() throws Exception {
        await("the strip is there", () -> onFx(() -> actions().showing() != null));
        return onFx(() -> actions().showing());
    }

    private static String hint(AlertInput strip) throws Exception {
        return onFx(() -> ((Label) strip.lookup("#alert-hint")).getText());
    }

    private static void kind(AlertInput strip, String label) throws Exception {
        onFx(() -> {
            MenuButton kinds = (MenuButton) strip.lookup("#alert-kind");
            kinds.show();
            entry(kinds, label).fire();
            kinds.hide();
            return null;
        });
    }

    private static MenuItem entry(MenuButton kinds, String label) {
        return kinds.getItems().stream().flatMap(item -> item instanceof Menu menu ? menu.getItems().stream() : Stream.of(item))
                .filter(item -> item.getText() != null && item.getText().startsWith(label)).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<Object> choice(AlertInput strip, String name) {
        return (ComboBox<Object>) strip.lookup("#alert-" + name);
    }

    private static void choose(AlertInput strip, String name, String label) throws Exception {
        onFx(() -> {
            ComboBox<Object> choice = choice(strip, name);
            choice.setValue(choice.getItems().stream().filter(one -> one.toString().equals(label)).findFirst().orElseThrow());
            return null;
        });
    }

    /** The entries of an open drop-down, the grey ones in brackets of their own. */
    private static List<String> entries(AlertInput strip, String name) throws Exception {
        onFx(() -> {
            choice(strip, name).show();
            return null;
        });
        Thread.sleep(300);
        return onFx(() -> {
            ListView<?> list = (ListView<?>) ((ComboBoxListViewSkin<?>) choice(strip, name).getSkin()).getPopupContent();
            return list.lookupAll(".list-cell").stream().map(ListCell.class::cast).filter(cell -> cell.getText() != null)
                    .sorted(java.util.Comparator.comparingInt(ListCell::getIndex)).map(cell -> cell.isDisabled() ? "[" + cell.getText() + "]" : cell.getText()).toList();
        });
    }

    private void picture(String name) throws Exception {
        Thread.sleep(350);
        onFx(() -> {
            UiPreview.screen(name);
            return null;
        });
    }

    private static <T extends Node> Optional<T> find(Node node, Class<T> type) {
        if (type.isInstance(node) && node.isVisible()) return Optional.of(type.cast(node));
        if (!(node instanceof Parent parent) || !node.isVisible()) return Optional.empty();
        return parent.getChildrenUnmodifiable().stream().map(child -> find(child, type)).flatMap(Optional::stream).findFirst();
    }

    @Test void theStripKnowsTheIndicatorsOfTheChart() throws Exception {
        program = DemoDesk.open(home);
        Instrument share = program.instrument("DEMO-A");
        onFx(() -> {
            actions().open(program.stage().getScene().getRoot(), 500, 250, share, null, null);
            return null;
        });
        AlertInput strip = strip();
        kind(strip, "Gleitender Durchschnitt");
        assertEquals("SMA 200", onFx(() -> choice(strip, "average").getValue().toString()));
        await("the average is known", () -> hint(strip).startsWith("Bei "));
        assertEquals("Kurs fällt unter", onFx(() -> choice(strip, "side").getValue().toString()), "the price is above it already, so this comes next");
        picture("alert-average.png");
        assertEquals(List.of("im Tageschart", "[im Stundenchart (zu kurz für SMA 200)]", "[im 15-Minuten-Chart (zu kurz für SMA 200)]",
                "[im 5-Minuten-Chart (zu kurz für SMA 200)]"), entries(strip, "bars"));
        picture("alert-average-bars.png");
        onFx(() -> {
            choice(strip, "bars").hide();
            return null;
        });
        choose(strip, "average", "SMA 20");
        assertEquals(List.of("im Tageschart", "im Stundenchart", "im 15-Minuten-Chart", "im 5-Minuten-Chart"), entries(strip, "bars"));
        onFx(() -> {
            choice(strip, "bars").hide();
            return null;
        });
        choose(strip, "bars", "im Stundenchart");
        await("the average of the hours is known", () -> hint(strip).startsWith("Bei "));
        choose(strip, "side", "Kurs steigt über");
        assertEquals("Kurs steigt über", onFx(() -> choice(strip, "side").getValue().toString()), "what the user says counts");

        kind(strip, "RSI");
        assertEquals("30", onFx(() -> ((TextField) strip.lookup("#alert-level")).getText()));
        choose(strip, "side", "steigt über");
        assertEquals("70", onFx(() -> ((TextField) strip.lookup("#alert-level")).getText()), "what was only proposed follows the side");
        // What the own products on this share cost then may follow.
        await("the index is known", () -> hint(strip).matches("RSI \\d+, löst bei [0-9,.]+ € aus(, .+)?") || hint(strip).startsWith("Der RSI steht schon"));
        picture("alert-rsi.png");

        kind(strip, "Signal eines Indikators");
        assertFalse(onFx(() -> strip.lookup("#alert-set").isDisabled()));
        SearchableChoice signals = onFx(() -> (SearchableChoice) strip.lookup("#alert-signal"));
        assertEquals("MACD steigt über seine Signallinie", onFx(signals::getText));
        onFx(() -> {
            signals.open();
            signals.textField().setText("macd");
            return null;
        });
        assertEquals(List.of("MACD steigt über seine Signallinie", "MACD fällt unter seine Signallinie"), onFx(signals::listed));
        picture("alert-signal.png");
        onFx(() -> {
            signals.textField().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            assertEquals("MACD steigt über seine Signallinie", signals.getText());
            MenuButton kinds = (MenuButton) strip.lookup("#alert-kind");
            kinds.show();
            assertEquals("Gezeichnete Linie (nichts gezeichnet)", entry(kinds, "Gezeichnete Linie").getText());
            assertTrue(entry(kinds, "Gezeichnete Linie").isDisable());
            kinds.hide();
            ((Button) strip.lookup("#alert-set")).fire();
            return null;
        });
        await("the alarm is set", () -> desk().alerts(share).size() == 1);
        assertEquals("MACD steigt über seine Signallinie im Tageschart", desk().alerts(share).getFirst().text());
        assertTrue(desk().alerts(share).getFirst().repeating());
    }

    @Test void aShareBoughtInEurosOffersItsEntryPriceInDollars() throws Exception {
        program = DemoDesk.open(home);
        Instrument share = program.instrument("DEMO-US");
        var depots = program.context().accountOverview();
        await("the depots are known", () -> onFx(() -> depots.bankAccountProperty().get() != null));
        onFx(() -> {
            depots.select(depots.bankAccountProperty().get());
            return null;
        });
        program.account().position(onFx(() -> depots.bankAccountProperty().get()), share.id(), "10", "100.00");
        await("the depot has it", () -> onFx(() -> depots.portfolioProperty().get() != null && depots.portfolioProperty().get().positions().stream()
                .anyMatch(position -> position.instrumentId().equals(share.id()))));
        BigDecimal dollars = program.services().find(CurrencyRates.class).orElseThrow().convert(new Money(new BigDecimal("100.00"), "EUR"), "USD").orElseThrow().amount();
        onFx(() -> {
            actions().open(program.stage().getScene().getRoot(), 500, 250, share, null, null);
            return null;
        });
        AlertInput strip = strip();
        await("what was paid is offered as the venue would write it", () -> onFx(() -> strip.lookupAll(".alert-offer").stream().map(Button.class::cast)
                .anyMatch(offer -> offer.getText().equals("Einstand " + AlertText.price(dollars)))));
    }

    @Test void aDrawnLineGetsAnAlarmThatFollowsIt() throws Exception {
        program = DemoDesk.open(home);
        Instrument share = program.instrument("DEMO-A");
        BigDecimal price = program.price(share);
        CandleChart chart = onFx(() -> find(program.stage().getScene().getRoot(), CandleChart.class).orElseThrow());
        await("the chart is drawn", () -> onFx(() -> chart.projection() != null && chart.candles().size() > 5));
        Listing venue = program.context().overview().listings(share).getFirst();
        // Two points in the past, three percent below the price; the line goes on until now.
        List<Instant> times = onFx(() -> List.of(chart.candles().get(1).time(), chart.candles().get(chart.candles().size() - 2).time()));
        double low = price.doubleValue() * 0.97;
        Drawing line = new Drawing("trend", TrendLineTool.ID, List.of(new ChartPoint(times.getFirst(), low), new ChartPoint(times.getLast(), low)), DrawingStyle.DEFAULT,
                Map.of("extend", "right"));
        HistoricalChartView.sharedDrawingStore().save(DrawingScope.of(venue), List.of(line));
        AggregationPeriod period = onFx(() -> period(chart));
        onFx(() -> {
            chart.drawings().setDrawings(List.of(line));
            actions().onDrawing(program.stage().getScene().getRoot(), 420, 300, share, venue, line, null, period);
            return null;
        });
        AlertInput strip = strip();
        assertEquals("Gezeichnete Linie", onFx(() -> ((MenuButton) strip.lookup("#alert-kind")).getText()));
        assertTrue(onFx(() -> choice(strip, "line").getValue().toString()).startsWith("Trendlinie vom "));
        // What the own products on the share are worth then may follow.
        await("it is known where the line runs", () -> hint(strip).matches("Bei [0-9,]+ €, noch 3,0 %(, .+)?"));
        picture("alert-drawing.png");
        onFx(() -> {
            ((Button) strip.lookup("#alert-set")).fire();
            return null;
        });
        await("the alarm is set", () -> desk().alerts(share).size() == 1);
        Alert alert = desk().alerts(share).getFirst();
        assertEquals("berührt Trendlinie", alert.text());
        await("it knows how far it is", () -> desk().view(alert.id()).map(AlertView::distance).filter(way -> way != null && way.text().startsWith("noch ")).isPresent());

        // The user moves the line up; the alarm goes along without going off.
        await("the desk has looked at the line", () -> shape(alert).isPresent());
        String before = shape(alert).orElseThrow();
        Drawing higher = line.withAnchors(List.of(new ChartPoint(times.getFirst(), low * 1.015), new ChartPoint(times.getLast(), low * 1.015)));
        HistoricalChartView.sharedDrawingStore().save(DrawingScope.of(venue), List.of(higher));
        await("the alarm has followed", () -> Math.abs(desk().view(alert.id()).orElseThrow().mark().doubleValue() - low * 1.015) < 0.02);
        await("and has taken note", () -> !shape(alert).orElseThrow().equals(before));
        assertTrue(desk().find(alert.id()).orElseThrow().on());
        onFx(() -> {
            program.price(share, BigDecimal.valueOf(low * 1.012).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            return null;
        });
        await("it has gone off", () -> !desk().find(alert.id()).orElseThrow().on());
        assertTrue(desk().find(alert.id()).orElseThrow().last().sentence().startsWith("hat die Trendlinie bei "), desk().find(alert.id()).orElseThrow().last().sentence());
        picture("alert-drawing-hit.png");
        HistoricalChartView.sharedDrawingStore().save(DrawingScope.of(venue), List.of());
    }

    /** The run of the line the desk last compared the price with. */
    private Optional<String> shape(Alert alert) {
        return desk().find(alert.id()).orElseThrow().memory().get("shape");
    }

    /** What the chart shows is not said by anybody; the distance of its candles tells. */
    private static AggregationPeriod period(CandleChart chart) {
        int last = chart.candles().size() - 1;
        AggregationPeriod period = AggregationPeriod.ofLength(Duration.between(chart.candles().get(last - 1).time(), chart.candles().get(last).time()));
        return period == null ? AggregationPeriod.FIVE_MINUTES : period;
    }
}
