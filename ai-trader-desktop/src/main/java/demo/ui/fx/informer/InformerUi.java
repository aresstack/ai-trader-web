package demo.ui.fx.informer;

import javafx.geometry.Insets;
import javafx.scene.control.Label;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Small shared pieces of the Informer views: time stamps, links, a status line. */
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
}
