package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;
import javafx.scene.control.TextInputDialog;

import java.util.Optional;

/** Small shared pieces of the news and insider windows. */
public final class MarketIntelUi {
    private MarketIntelUi() {
    }

    /** Open an address in the system browser; silently nothing without a desktop. */
    public static void browse(String url) {
        if (url == null || url.isBlank()) return;
        Thread opener = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
            } catch (Exception ignored) {
                // The address stays visible in the tooltip.
            }
        }, "intel-browse");
        opener.setDaemon(true);
        opener.start();
    }

    /**
     * Ask for the US ticker symbol of an instrument and store it. Returns true when the assignment
     * changed. The broker delivers no US symbol, so this is the confirmed link.
     */
    public static boolean askSymbol(javafx.stage.Window owner, Instrument instrument, SymbolMatch current) {
        if (instrument == null) return false;
        TextInputDialog dialog = new TextInputDialog(current == null ? "" : current.symbol());
        dialog.initOwner(owner);
        dialog.setTitle("US-Symbol zuordnen");
        dialog.setHeaderText("US-Tickersymbol für " + instrument.name()
                + (current != null && current.known() && !current.certain() ? "\nVorschlag: " + current.symbol() + " (" + current.note() + ")" : ""));
        dialog.setContentText("Symbol (leer = Zuordnung entfernen):");
        Optional<String> answer = dialog.showAndWait();
        if (answer.isEmpty()) return false;
        try {
            MarketIntel.get().assignments().assign(instrument, answer.get());
            return true;
        } catch (IllegalArgumentException invalid) {
            javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.WARNING, invalid.getMessage());
            alert.initOwner(owner);
            alert.showAndWait();
            return false;
        }
    }

    /** Ask for the contact line the SEC wants in automated requests and store it. */
    public static boolean askSecContact(javafx.stage.Window owner) {
        TextInputDialog dialog = new TextInputDialog(MarketIntel.get().assignments().secContact());
        dialog.initOwner(owner);
        dialog.setTitle("SEC-Kontaktangabe");
        dialog.setHeaderText("Die SEC bittet bei automatischen Abrufen um eine Kontaktangabe (Name und E-Mail-Adresse).\n"
                + "Sie wird nur in den Abrufen an sec.gov mitgeschickt und lokal gespeichert.");
        dialog.setContentText("Kontaktangabe:");
        Optional<String> answer = dialog.showAndWait();
        if (answer.isEmpty()) return false;
        MarketIntel.get().assignments().setSecContact(answer.get());
        return true;
    }

    /** Let the user choose the feeds that are read automatically. True when the choice was stored. */
    public static boolean askFeeds(javafx.stage.Window owner) {
        FeedSettings settings = MarketIntel.get().feeds();
        if (settings == null) return false;
        FeedSourcesPane pane = new FeedSourcesPane(settings);
        ContextSettings providers = MarketIntel.get().providers();
        ContextSourcesPane context = providers == null ? null : new ContextSourcesPane(providers, demo.ui.fx.connection.AccessKeys.shared());
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Nachrichtenquellen");
        dialog.setHeaderText("Automatisch gelesene Feeds");
        javafx.scene.layout.VBox content = new javafx.scene.layout.VBox(14, pane);
        if (context != null) content.getChildren().addAll(new javafx.scene.control.Separator(), context);
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(560);
        scroll.setPrefViewportWidth(560);
        scroll.setStyle("-fx-background-color: transparent;");
        dialog.getDialogPane().setContent(scroll);
        dialog.getDialogPane().getButtonTypes().setAll(javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        while (true) {
            Optional<javafx.scene.control.ButtonType> answer = dialog.showAndWait();
            if (answer.isEmpty() || answer.get() != javafx.scene.control.ButtonType.OK) return false;
            try {
                // The address is checked first, so a refused one leaves the feed choice untouched as well.
                if (context != null) context.save(problem -> {
                    // A key typed in the dialog is in KeePass now: the sources read it with their next question.
                    MarketIntel.get().sourcesChanged();
                    if (problem.isEmpty()) return;
                    javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.WARNING, problem);
                    alert.initOwner(owner);
                    alert.show();
                });
                pane.save();
                MarketIntel.get().sourcesChanged();
                return true;
            } catch (IllegalArgumentException invalid) {
                javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.WARNING, invalid.getMessage());
                alert.initOwner(owner);
                alert.showAndWait();
            }
        }
    }
}
