package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.AttributeOption;
import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool;
import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.HorizontalLineTool;
import com.aresstack.aitrader.analysis.drawing.LineDash;
import com.aresstack.aitrader.analysis.drawing.VerticalLineTool;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Compact drawing menu: the tools by group, then stroke and delete commands.
 *
 * <p>Stroke changes apply to the selected drawing and become the default for new drawings.
 */
public final class DrawingMenu {
    /** Pencil icon of the drawing tools button. */
    public static final String ICON = "M4 20 L5 15 L16 4 L20 8 L9 19 Z M14 6 L18 10";

    /** Colour choices that read well on the light and the dark chart; empty is the theme colour. */
    static final Map<String, String> COLOURS = colours();
    static final double[] WIDTHS = {1, 1.5, 2, 3, 4};

    private final CandleChart chart;

    public DrawingMenu(CandleChart chart) {
        this.chart = chart;
    }

    private static Map<String, String> colours() {
        Map<String, String> colours = new LinkedHashMap<>();
        colours.put("Standard", "");
        colours.put("Blau", "#3574f0");
        colours.put("Rot", "#d7433d");
        colours.put("Grün", "#1f9d61");
        colours.put("Orange", "#e8890c");
        colours.put("Violett", "#8e5bd6");
        colours.put("Grau", "#8a9099");
        return colours;
    }

    /** The full menu of the toolbar button: tools, drawing mode, stroke and delete. */
    public ContextMenu toolMenu() {
        ContextMenu menu = new ContextMenu();
        menu.getItems().setAll(toolItems());
        menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().addAll(styleItems());
        return menu;
    }

    /** The menu of a right-clicked drawing: stroke and delete only. */
    public ContextMenu drawingMenu() {
        ContextMenu menu = new ContextMenu();
        menu.getItems().setAll(styleItems());
        return menu;
    }

    /**
     * Drawing from a right click into the chart: a level or a moment exactly there, drawn at once, and
     * below them every tool.
     */
    public Menu here(CandleChart.Spot spot) {
        Menu menu = new Menu("Zeichnen");
        menu.setId("chart-draw-here");
        java.time.Instant time = spot.candle() >= 0 && spot.candle() < chart.candles().size() ? chart.candles().get(spot.candle()).time() : null;
        if (time != null && spot.price() != null) {
            String price = spot.price().toPlainString().replace('.', ',');
            menu.getItems().add(hereItem(HorizontalLineTool.ID, "Linie bei " + price, time, spot.price().doubleValue()));
            layerTool(ChanceRiskTool.ID).ifPresent(tool -> {
                MenuItem item = new MenuItem(tool.label() + " ab " + price, Icons.of(tool.icon(), 16));
                item.setId("drawing-here-" + tool.id());
                item.setOnAction(event -> chart.planFrom(spot.candle(), spot.price().doubleValue()));
                menu.getItems().add(0, item);
            });
        }
        if (time != null) {
            double price = spot.price() != null ? spot.price().doubleValue() : chart.candles().get(spot.candle()).close().doubleValue();
            menu.getItems().add(hereItem(VerticalLineTool.ID, "Linie am " + chart.nameOf(spot.candle()), time, price));
        }
        if (!menu.getItems().isEmpty()) menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().addAll(toolItems());
        return menu;
    }

    private java.util.Optional<DrawingTool> layerTool(String id) {
        return chart.drawings().tools().find(id);
    }

    private MenuItem hereItem(String tool, String label, java.time.Instant time, double price) {
        DrawingLayer layer = chart.drawings();
        MenuItem item = new MenuItem(label, layer.tools().find(tool).map(found -> Icons.of(found.icon(), 16)).orElse(null));
        item.setId("drawing-here-" + tool);
        item.setOnAction(event -> {
            layer.add(Drawing.create(tool, List.of(new ChartPoint(time, price)), layer.defaultStyle()));
            chart.refresh();
        });
        return item;
    }

    List<MenuItem> toolItems() {
        DrawingLayer layer = chart.drawings();
        List<MenuItem> items = new ArrayList<>();
        ToggleGroup group = new ToggleGroup();
        Map<String, List<DrawingTool>> groups = new LinkedHashMap<>();
        for (DrawingTool tool : layer.tools().all()) groups.computeIfAbsent(tool.group(), key -> new ArrayList<>()).add(tool);
        for (Map.Entry<String, List<DrawingTool>> entry : groups.entrySet()) {
            if (!items.isEmpty()) items.add(new SeparatorMenuItem());
            MenuItem header = new MenuItem(entry.getKey());
            header.setDisable(true);
            header.getStyleClass().add("menu-header");
            items.add(header);
            for (DrawingTool tool : entry.getValue()) {
                RadioMenuItem item = new RadioMenuItem(tool.label(), Icons.of(tool.icon(), 16));
                item.setId("drawing-tool-" + tool.id());
                item.setToggleGroup(group);
                item.setSelected(layer.activeTool() == tool);
                item.setOnAction(event -> {
                    layer.setActiveTool(item.isSelected() ? tool : null);
                    chart.requestFocus();
                    chart.refresh();
                });
                items.add(item);
            }
        }
        items.add(new SeparatorMenuItem());
        MenuItem leave = new MenuItem("Zeichenmodus beenden\tEsc");
        leave.setDisable(!layer.drawingMode());
        leave.setOnAction(event -> {
            layer.setActiveTool(null);
            chart.refresh();
        });
        items.add(leave);
        return items;
    }

    List<MenuItem> styleItems() {
        DrawingLayer layer = chart.drawings();
        Drawing selected = layer.selected().orElse(null);
        DrawingStyle current = selected != null ? selected.style() : layer.defaultStyle();
        DrawingTool tool = selected == null ? null : layer.tools().find(selected.tool()).orElse(null);
        List<MenuItem> items = new ArrayList<>();
        if (tool == null || tool.styled()) items.addAll(strokeItems(current));
        if (tool != null && tool.extendable()) {
            CheckMenuItem extend = new CheckMenuItem("Nach rechts verlängern");
            extend.setSelected("right".equals(selected.attribute("extend")));
            extend.setOnAction(event -> {
                layer.updateSelected(drawing -> drawing.withAttribute("extend", extend.isSelected() ? "right" : ""));
                chart.refresh();
            });
            items.add(extend);
        }
        if (tool != null) {
            for (AttributeOption option : tool.options()) {
                CheckMenuItem item = new CheckMenuItem(option.label());
                item.setSelected(option.isOn(selected));
                item.setOnAction(event -> {
                    layer.updateSelected(drawing -> option.apply(drawing, item.isSelected()));
                    chart.refresh();
                });
                items.add(item);
            }
        }

        if (!items.isEmpty()) items.add(new SeparatorMenuItem());
        MenuItem delete = new MenuItem("Zeichnung löschen\tEntf");
        delete.setId("drawing-delete");
        delete.setDisable(selected == null);
        delete.setOnAction(event -> {
            layer.deleteSelected();
            chart.refresh();
        });
        items.add(delete);
        MenuItem clear = new MenuItem("Alle Zeichnungen dieses Charts löschen");
        clear.setDisable(layer.drawings().isEmpty());
        clear.setOnAction(event -> {
            layer.clear();
            chart.refresh();
        });
        items.add(clear);
        return items;
    }

    /** Colour, width and dash of the lines. */
    private List<MenuItem> strokeItems(DrawingStyle current) {
        List<MenuItem> items = new ArrayList<>();
        Menu colour = new Menu("Linienfarbe");
        ToggleGroup colours = new ToggleGroup();
        COLOURS.forEach((name, value) -> {
            Rectangle swatch = new Rectangle(12, 12, value.isEmpty() ? Color.TRANSPARENT : Color.web(value));
            swatch.getStyleClass().add("drawing-swatch");
            swatch.setStroke(Color.GRAY);
            RadioMenuItem item = new RadioMenuItem(name, swatch);
            item.setToggleGroup(colours);
            item.setSelected(value.equals(current.colour()));
            item.setOnAction(event -> restyle(style -> style.withColour(value)));
            colour.getItems().add(item);
        });
        items.add(colour);

        Menu width = new Menu("Strichstärke");
        ToggleGroup widths = new ToggleGroup();
        for (double value : WIDTHS) {
            RadioMenuItem item = new RadioMenuItem(String.format(java.util.Locale.GERMANY, "%.1f px", value));
            item.setToggleGroup(widths);
            item.setSelected(value == current.width());
            item.setOnAction(event -> restyle(style -> style.withWidth(value)));
            width.getItems().add(item);
        }
        items.add(width);

        Menu dash = new Menu("Linienstil");
        ToggleGroup dashes = new ToggleGroup();
        for (LineDash value : LineDash.values()) {
            RadioMenuItem item = new RadioMenuItem(value.label());
            item.setToggleGroup(dashes);
            item.setSelected(value == current.dash());
            item.setOnAction(event -> restyle(style -> style.withDash(value)));
            dash.getItems().add(item);
        }
        items.add(dash);
        return items;
    }

    private void restyle(UnaryOperator<DrawingStyle> change) {
        DrawingLayer layer = chart.drawings();
        DrawingStyle base = layer.selected().map(Drawing::style).orElse(layer.defaultStyle());
        DrawingStyle next = change.apply(base);
        layer.setDefaultStyle(change.apply(layer.defaultStyle()));
        layer.updateSelected(drawing -> drawing.withStyle(next));
        chart.refresh();
    }
}
