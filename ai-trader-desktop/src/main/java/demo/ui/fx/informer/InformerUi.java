package demo.ui.fx.informer;

import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.InfoSection;
import demo.ui.fx.theme.ThemeManager;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Small shared pieces of the Informer views: time stamps, availability wording, verbatim tables, links. */
final class InformerUi {
    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private InformerUi() {
    }

    static String stamp(Instant at) {
        return at == null ? "–" : STAMP.format(at);
    }

    /** Source, time and session in one quiet line, as every Informer panel shows it. */
    static String provenance(String source, Instant collectedAt, boolean authenticated) {
        return source + " · Stand " + stamp(collectedAt) + (authenticated ? " · mit Kundensitzung" : " · öffentlich");
    }

    static String availability(DataAvailability availability) {
        return switch (availability) {
            case AVAILABLE -> "verfügbar";
            case LOGIN_REQUIRED -> "nur für comdirect-Kunden";
            case UNAVAILABLE -> "nicht angeboten";
            case ERROR -> "Fehler";
        };
    }

    /** A provider table exactly as delivered: header cells as columns, rows verbatim. */
    static VBox sectionTable(InfoSection section) {
        TableView<List<String>> table = new TableView<>();
        table.getStyleClass().add("info-section");
        int width = Math.max(section.columns().size(), section.rows().stream().mapToInt(List::size).max().orElse(0));
        for (int i = 0; i < width; i++) {
            int index = i;
            String header = i < section.columns().size() ? section.columns().get(i) : "";
            TableColumn<List<String>, String> column = new TableColumn<>(header);
            column.setCellValueFactory(cell -> new SimpleStringProperty(index < cell.getValue().size() ? cell.getValue().get(index) : ""));
            column.setPrefWidth(i == 0 ? 180 : 90);
            column.setSortable(false);
            table.getColumns().add(column);
        }
        table.getItems().setAll(section.rows());
        table.prefHeightProperty().bind(Bindings.min(320, ThemeManager.get().row(24).multiply(section.rows().size()).add(32)));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        VBox box = new VBox(2);
        if (!section.title().isEmpty()) {
            Label title = new Label(section.title());
            title.getStyleClass().add("caption");
            box.getChildren().add(title);
        }
        box.getChildren().add(table);
        box.setPadding(new Insets(0, 0, 6, 0));
        return box;
    }

    /** Open the provider's page in the system browser; silently nothing without a desktop. */
    static void browse(String url) {
        if (url == null || url.isBlank()) return;
        Thread opener = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
            } catch (Exception ignored) {
                // The link stays in the tooltip; failing to open a browser is no error of the data.
            }
        }, "informer-browse");
        opener.setDaemon(true);
        opener.start();
    }

    static Label placeholder(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("placeholder");
        label.setWrapText(true);
        label.setPadding(new Insets(12));
        label.setMaxWidth(420);
        return label;
    }

    /** Status line text that is also readable in full as a tooltip, since the line truncates. */
    static void status(Label label, String text) {
        label.setText(text == null ? "" : text);
        label.setTooltip(text == null || text.isBlank() ? null : wrapped(text));
    }

    private static javafx.scene.control.Tooltip wrapped(String text) {
        javafx.scene.control.Tooltip tooltip = new javafx.scene.control.Tooltip(text);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(520);
        return tooltip;
    }

    /**
     * What a customer-only part shows instead of data. Nothing to press while connected: the
     * view reads by itself after the login. Not connected, it offers the connection; when the
     * read with the session failed, it shows the reason in full so the cause is visible.
     *
     * @param reading whether a read is running or about to start by itself
     * @param detail  the provider's or reader's note about a failed read, or null
     */
    static VBox customerOnly(String lead, boolean connected, boolean reading, String detail, Runnable connect) {
        VBox box = new VBox(8);
        box.setPadding(new Insets(8));
        box.setAlignment(javafx.geometry.Pos.TOP_LEFT);
        if (!connected) {
            box.getChildren().add(placeholder(lead + " Nach der Anmeldung bei comdirect liest AiTrader sie von selbst."));
            javafx.scene.control.Button button = new javafx.scene.control.Button("Mit comdirect verbinden");
            button.setOnAction(event -> connect.run());
            box.getChildren().add(button);
        } else if (reading) {
            box.getChildren().add(placeholder(lead + " Wird mit der Kundensitzung gelesen …"));
        } else if (detail == null || detail.isBlank()) {
            box.getChildren().add(placeholder(lead + " Noch nicht gelesen; lesen über das Aktualisieren-Symbol oben rechts."));
        } else {
            box.getChildren().add(placeholder(lead + " Das Lesen mit der Kundensitzung ist fehlgeschlagen. "
                    + "Neu lesen über das Aktualisieren-Symbol oben rechts."));
            Label reason = new Label(detail);
            reason.setId("informer-session-detail");
            reason.getStyleClass().add("placeholder");
            reason.setWrapText(true);
            reason.setPadding(new Insets(0, 12, 12, 12));
            reason.setMaxWidth(420);
            box.getChildren().add(reason);
        }
        return box;
    }
}
