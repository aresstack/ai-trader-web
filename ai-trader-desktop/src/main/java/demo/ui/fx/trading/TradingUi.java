package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.TradingMode;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Function;

/** Small building blocks shared by the trading panels, so they look and read alike. */
public final class TradingUi {
    private TradingUi() {
    }

    static Label caption(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section-title");
        return label;
    }

    static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        label.setWrapText(true);
        return label;
    }

    static Label placeholder(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("placeholder");
        label.setWrapText(true);
        label.setPadding(new Insets(12));
        return label;
    }

    /**
     * The badge every trading view carries: demo, simulation or live. Live never means that an
     * order is sent from here.
     */
    public static Label modeBadge(TradingMode mode) {
        Label badge = new Label(mode.label());
        badge.getStyleClass().addAll("trading-mode", "trading-mode-" + mode.name().toLowerCase(java.util.Locale.ROOT));
        badge.setId("trading-mode");
        badge.setMinWidth(Region.USE_PREF_SIZE);
        badge.setTooltip(new Tooltip(switch (mode) {
            case DEMO -> "Erfundene Werte zum Ausprobieren. Nichts davon stammt aus deinem Depot.";
            case SIMULATION -> "Echte Kurse, aber nur gedachte Käufe und Verkäufe.";
            case LIVE -> "Echte Kurse und dein echtes Depot. Eine Order sendest nur du selbst, im Orderfenster.";
        }));
        return badge;
    }

    static TextField field(String id, String prompt, double width) {
        TextField field = new TextField();
        field.setId(id);
        field.setPromptText(prompt);
        field.setPrefWidth(width);
        field.setMinWidth(Math.min(width, 60));
        return field;
    }

    /** A two-column form grid: label left, control right. */
    static GridPane form() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("trading-form");
        grid.setHgap(8);
        grid.setVgap(4);
        return grid;
    }

    static void row(GridPane grid, String label, Node control) {
        int row = grid.getRowCount();
        Label key = new Label(label);
        key.getStyleClass().add("kv-key");
        key.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        grid.add(key, 0, row);
        grid.add(control, 1, row);
        GridPane.setHgrow(control, Priority.ALWAYS);
    }

    /** A read-only pair in a form grid; returns the value label so the caller can update it. */
    static Label value(GridPane grid, String label, String id) {
        Label value = new Label(TradingText.MISSING);
        value.setId(id);
        value.getStyleClass().add("kv-value");
        value.setWrapText(true);
        row(grid, label, value);
        return value;
    }

    /** Findings as lines, the blocking ones marked; empty and unmanaged when there are none. */
    static VBox findings(String id) {
        VBox box = new VBox(2);
        box.setId(id);
        box.getStyleClass().add("trading-findings");
        box.setManaged(false);
        box.setVisible(false);
        return box;
    }

    static void show(VBox box, List<Finding> findings) {
        box.getChildren().clear();
        if (findings != null) {
            findings.stream().filter(finding -> !finding.message().isBlank()).map(finding -> finding.severity() + "|" + finding.message())
                    .distinct().forEach(key -> {
                        String severity = key.substring(0, key.indexOf('|'));
                        Label line = new Label(key.substring(key.indexOf('|') + 1));
                        line.setWrapText(true);
                        line.getStyleClass().add("trading-finding-" + severity.toLowerCase(java.util.Locale.ROOT));
                        box.getChildren().add(line);
                    });
        }
        boolean any = !box.getChildren().isEmpty();
        box.setManaged(any);
        box.setVisible(any);
    }

    static <S> TableColumn<S, String> column(TableView<S> table, String title, double width, Function<S, String> text) {
        TableColumn<S, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(text.apply(cell.getValue())));
        column.setPrefWidth(width);
        table.getColumns().add(column);
        return column;
    }

    /** A right-aligned column for numbers; sorting stays textual, so it is switched off. */
    static <S> TableColumn<S, String> number(TableView<S> table, String title, double width, Function<S, String> text) {
        TableColumn<S, String> column = column(table, title, width, text);
        column.setStyle("-fx-alignment: CENTER-RIGHT;");
        column.setSortable(false);
        return column;
    }

    static ScrollPane scroll(Node content) {
        ScrollPane pane = new ScrollPane(content);
        pane.setFitToWidth(true);
        pane.getStyleClass().add("trading-scroll");
        return pane;
    }

    static VBox section(String title, Node... children) {
        VBox box = new VBox(4);
        box.getStyleClass().add("trading-section");
        box.setAlignment(Pos.TOP_LEFT);
        if (title != null && !title.isEmpty()) box.getChildren().add(caption(title));
        box.getChildren().addAll(children);
        return box;
    }
}
