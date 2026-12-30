package demo.ui.fx.world;

import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * What opens under the window's name while the mouse rests there: date and time, which exchanges trade, and how much the
 * window knows right now, each line with the sign of the map mode it belongs to. None of it is needed all the time, so
 * it does not stand on the globe.
 */
final class WorldStatus extends VBox {
    /**
     * One line about what the window knows.
     *
     * @param icon the sign of the map mode it belongs to
     * @param name what that is, for the tooltip
     * @param more what else there is to say, e.g. which indexes have no price; empty for nothing
     */
    record Line(String icon, String name, String text, String more) {
    }

    private static final double WIDTH = 310;

    private final List<MarketCentre> centres;
    private final ZoneId zone;
    private final Label clock = new Label();
    private final Map<MarketRegion, Button> regions = new EnumMap<>(MarketRegion.class);
    private final VBox known = new VBox(3);
    private List<Line> shown = List.of();

    /** @param fly turns the globe to a region */
    WorldStatus(List<MarketCentre> centres, ZoneId zone, Consumer<MarketRegion> fly) {
        super(7);
        this.centres = centres;
        this.zone = zone;
        getStyleClass().add("world-status");
        getStylesheets().add(WorldStatus.class.getResource("/demo/ui/fx/world.css").toExternalForm());
        setPrefWidth(WIDTH);
        clock.getStyleClass().add("world-status-clock");
        VBox sessions = new VBox(1);
        for (MarketRegion region : MarketRegion.values()) {
            Button button = new Button();
            button.getStyleClass().add("world-status-region");
            button.setFocusTraversable(false);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setAlignment(Pos.BASELINE_LEFT);
            button.setGraphic(new Circle(4));
            button.setGraphicTextGap(8);
            button.setTooltip(new Tooltip("Handelsplätze: " + centres.stream().filter(centre -> centre.region() == region)
                    .map(MarketCentre::city).collect(Collectors.joining(", ")) + ". Ein Klick dreht die Kugel dorthin."));
            AdvisorMay.press(button).setOnAction(event -> fly.accept(region));
            regions.put(region, button);
            sessions.getChildren().add(button);
        }
        Label hands = new Label("Ziehen dreht die Kugel, das Mausrad zoomt, ein Klick wählt ein Land oder einen Handelsplatz.");
        hands.getStyleClass().add("world-status-hint");
        hands.setWrapText(true);
        getChildren().addAll(clock, sessions, known, hands);
    }

    void show(Instant now, List<Line> lines) {
        clock.setText(WorldText.clock(now, zone));
        regions.forEach((region, button) -> {
            button.setText(WorldText.region(region, centres, now));
            boolean open = WorldText.openIn(region, centres, now) > 0;
            ((Circle) button.getGraphic()).setFill(GlobeView.color(open ? MarketCentre.Phase.OPEN : MarketCentre.Phase.CLOSED));
        });
        if (lines.equals(shown)) return;
        shown = List.copyOf(lines);
        List<Node> rows = new ArrayList<>();
        for (Line line : lines) {
            Label text = new Label(line.text());
            text.setWrapText(true);
            text.getStyleClass().add("world-status-line");
            HBox row = new HBox(8, Icons.of(line.icon(), 13), text);
            row.setAlignment(Pos.CENTER_LEFT);
            Tooltip tip = new Tooltip(line.name() + (line.more().isEmpty() ? "" : ". " + line.more()));
            tip.setWrapText(true);
            tip.setMaxWidth(420);
            Tooltip.install(row, tip);
            rows.add(row);
        }
        known.getChildren().setAll(rows);
    }

    /** For tests: what the lines say. */
    List<String> texts() {
        return shown.stream().map(Line::text).toList();
    }

    Button region(MarketRegion region) {
        return regions.get(region);
    }
}
