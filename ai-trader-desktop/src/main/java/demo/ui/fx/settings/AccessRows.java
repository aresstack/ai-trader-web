package demo.ui.fx.settings;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.setup.access.Access;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.KeePassAccess;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.scene.control.Hyperlink;

import java.util.ArrayList;
import java.util.List;

/**
 * The accesses a page shows. What is entered in one of them holds at once, so the window waits while something is
 * being kept, and it does not close over a key that lies nowhere yet.
 */
final class AccessRows {
    private final Accesses accesses;
    private final List<AccessRow> rows = new ArrayList<>();
    private final List<Access> shown = new ArrayList<>();
    private final List<Subscription> watched = new ArrayList<>();
    private final InvalidationListener told;

    /** @param changed called on the UI thread whenever {@link #keeping}, {@link #problem} or {@link #anyWorks} may say something else */
    AccessRows(Accesses accesses, Runnable changed) {
        this.accesses = accesses;
        told = observable -> changed.run();
    }

    /** Adds the access to a card, unless there is no such access with what the user chose elsewhere. */
    void add(SettingsSection card, Access access) {
        if (!access.offered()) return;
        AccessRow row = new AccessRow(access, accesses);
        row.keepingProperty().addListener(told);
        row.refusalProperty().addListener(told);
        rows.add(row);
        shown.add(access);
        watched.add(access.observe(() -> Platform.runLater(() -> told.invalidated(null))));
        card.wide(row);
    }

    /**
     * Says that keys need KeePass first, as long as it is not coupled.
     *
     * @param couple leads to where it is coupled; that is on another page
     */
    void needKeePass(SettingsSection card, Runnable couple) {
        KeePassAccess keePass = accesses.keePass();
        Hyperlink first = new Hyperlink("Für die Schlüssel muss KeePass gekoppelt sein");
        first.setId("keys-need-keepass");
        first.getStyleClass().add("settings-link");
        first.managedProperty().bind(first.visibleProperty());
        first.setVisible(!keePass.coupled());
        first.setOnAction(event -> {
            first.setVisited(false);
            couple.run();
        });
        watched.add(keePass.observe(() -> Platform.runLater(() -> first.setVisible(!keePass.coupled()))));
        card.wide(first);
    }

    /** Asks in the background for whatever is not known yet. */
    void look() {
        accesses.look();
    }

    boolean keeping() {
        return rows.stream().anyMatch(row -> row.keepingProperty().get());
    }

    /** What is entered and not kept; empty while there is nothing to lose. */
    String problem() {
        return rows.stream().filter(row -> !row.refusalProperty().get().isEmpty()).findFirst()
                .map(row -> row.title() + " ist noch nicht gespeichert.").orElse("");
    }

    boolean anyWorks() {
        return shown.stream().anyMatch(access -> access.state().works());
    }

    void close() {
        rows.forEach(AccessRow::close);
        watched.forEach(Subscription::close);
    }
}
