package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.reference.TrendHorizon;
import com.aresstack.aitrader.analysis.reference.TrendReading;
import com.aresstack.aitrader.analysis.reference.TrendWords;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Where a price is heading over weeks, months and a year, in three short phrases with a sign before each. Where a window has
 * no room for them the phrases become single words, and where not even those fit the line is empty; nothing is ever cut.
 */
final class TrendLine extends Region {
    private static final String UP = "M6 18 L18 6 M9 6 H18 V15";
    private static final String DOWN = "M6 6 L18 18 M18 9 V18 H9";
    private static final String NONE = "M3 12 H21 M8 7 L3 12 L8 17 M16 7 L21 12 L16 17";
    private static final String UNKNOWN = "M8 12 H16";
    private static final double SIGN = 11;
    /** How often the figures in the tooltips follow the price. */
    private static final long PACE = 1_000_000_000L;

    private final HBox phrases = new HBox(16);
    private final HBox words = new HBox(9);
    private final Function<TrendReading, String> details;
    private final BiConsumer<TrendReading, Node> open;
    private List<TrendReading> readings = List.of();
    private long told;

    /**
     * @param details what the tooltip says about a trend
     * @param open    a click on one: shows more about it under the given node
     */
    TrendLine(Function<TrendReading, String> details, BiConsumer<TrendReading, Node> open) {
        this.details = details;
        this.open = open;
        setId("chart-trend");
        getStyleClass().add("trend-line");
        for (HBox row : List.of(phrases, words)) {
            row.setAlignment(Pos.CENTER_LEFT);
            row.setManaged(false);
        }
        getChildren().addAll(phrases, words);
        build();
    }

    /** Called with every price: only another trend builds the line anew. */
    void show(List<TrendReading> next) {
        if (next.isEmpty() && readings.isEmpty()) return;
        boolean same = next.size() == readings.size();
        for (int i = 0; same && i < next.size(); i++) same = next.get(i).trend() == readings.get(i).trend();
        readings = List.copyOf(next);
        if (!same) build();
        long now = System.nanoTime();
        if (same && now - told < PACE) return;
        told = now;
        for (HBox row : List.of(phrases, words)) {
            for (int i = 0; i < readings.size(); i++) describe((Label) row.getChildren().get(i), readings.get(i));
        }
    }

    private void build() {
        phrases.getChildren().setAll(readings.stream().map(reading -> entry(reading, TrendWords.brief(reading), "")).toList());
        words.getChildren().setAll(readings.stream().map(reading -> entry(reading, reading.horizon().shortLabel(), "-word")).toList());
        setVisible(!readings.isEmpty());
        setManaged(!readings.isEmpty());
        requestLayout();
    }

    private Label entry(TrendReading reading, String text, String form) {
        TrendHorizon horizon = reading.horizon();
        Label label = new Label(text, sign(reading.trend()));
        label.setId("chart-trend-" + horizon.name().toLowerCase(java.util.Locale.ROOT) + form);
        label.getStyleClass().add("trend-entry");
        label.setMinWidth(USE_PREF_SIZE);
        boolean more = reading.trend() == Situation.Trend.UP || reading.trend() == Situation.Trend.DOWN;
        if (more) label.getStyleClass().add("more");
        if (!reading.isKnown()) label.getStyleClass().add("unknown");
        Tooltip tooltip = new Tooltip();
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(420);
        // Between two rounds the price may have moved on.
        tooltip.setOnShowing(event -> reading(horizon).ifPresent(now -> describe(label, now)));
        label.setTooltip(tooltip);
        label.setOnMouseClicked(event -> {
            if (more && event.getButton() == MouseButton.PRIMARY) reading(horizon).ifPresent(now -> open.accept(now, label));
        });
        return label;
    }

    private void describe(Label label, TrendReading reading) {
        String text = details.apply(reading);
        if (!text.equals(label.getTooltip().getText())) label.getTooltip().setText(text);
        label.setAccessibleText(TrendWords.brief(reading));
    }

    private Optional<TrendReading> reading(TrendHorizon horizon) {
        return readings.stream().filter(one -> one.horizon() == horizon).findFirst();
    }

    /** The sign of a direction, as it stands before its phrase. */
    static Node sign(Situation.Trend trend) {
        Node sign = Icons.of(switch (trend) {
            case UP -> UP;
            case DOWN -> DOWN;
            case SIDEWAYS -> NONE;
            case ANY -> UNKNOWN;
        }, SIGN);
        sign.getStyleClass().addAll("trend-sign", switch (trend) {
            case UP -> "trend-up";
            case DOWN -> "trend-down";
            default -> "trend-none";
        });
        return sign;
    }

    /** What stands in the line for a length of time right now; empty while the window is too narrow or nothing is known. */
    Optional<Node> entry(TrendHorizon horizon) {
        HBox shown = phrases.isVisible() ? phrases : words;
        if (!isVisible() || !shown.isVisible()) return Optional.empty();
        for (int i = 0; i < readings.size(); i++) if (readings.get(i).horizon() == horizon) return Optional.of(shown.getChildren().get(i));
        return Optional.empty();
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return snappedLeftInset() + snapSizeX(phrases.prefWidth(-1)) + snappedRightInset();
    }

    @Override protected double computePrefHeight(double width) {
        return snappedTopInset() + snapSizeY(Math.max(phrases.prefHeight(-1), words.prefHeight(-1))) + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected void layoutChildren() {
        double room = getWidth() - snappedLeftInset() - snappedRightInset() + 0.5;
        boolean whole = phrases.prefWidth(-1) <= room, brief = !whole && words.prefWidth(-1) <= room;
        place(phrases, whole);
        place(words, brief);
    }

    private void place(HBox row, boolean shown) {
        row.setVisible(shown);
        if (!shown) return;
        double height = snapSizeY(row.prefHeight(-1));
        row.resizeRelocate(snappedLeftInset(), snapPositionY((getHeight() - height) / 2), snapSizeX(row.prefWidth(-1)), height);
    }
}
