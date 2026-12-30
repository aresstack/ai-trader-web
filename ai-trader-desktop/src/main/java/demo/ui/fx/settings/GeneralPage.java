package demo.ui.fx.settings;

import demo.ui.fx.shell.SearchFieldWidth;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.TooltipDelay;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;

/** "Allgemein": what concerns the whole application and belongs to no single window. */
final class GeneralPage extends SettingsPage {
    private final SearchFieldWidth search;
    private final CheckBox grows = new CheckBox("Beim Reinklicken verbreitern");
    private final Spinner<Integer> millis;

    /** @param setUp goes through the setup once more; null where there is none */
    GeneralPage(SearchFieldWidth search, TooltipDelay delay, Runnable setUp) {
        super("general", "Allgemein", Icons.SLIDERS);
        this.search = search;
        grows.setId("search-field-grows");
        grows.setSelected(search.grows());
        section("Suchfeld").check(grows, "Ohne Haken behält das Suchfeld oben rechts immer dieselbe Breite. "
                + "Die Breite wird am linken Rand des Suchfelds gezogen.");

        // Applies at once, so that the next tooltip already shows the difference.
        millis = Controls.number(0, TooltipDelay.MAX_MILLIS, delay.millis(), 50);
        millis.setId("tooltip-delay");
        millis.valueProperty().addListener((observable, before, value) -> {
            if (value != null) delay.set(value);
        });
        section("Tooltips").row("Erscheinen nach", "So lange ruht die Maus auf einem Element, bevor sein Tooltip "
                + "erscheint. 0 zeigt ihn sofort. Standard: " + TooltipDelay.DEFAULT_MILLIS + " ms.", millis, new Label("ms"));

        if (setUp == null) return;
        Button again = new Button("Öffnen");
        again.setId("setup-again");
        again.setOnAction(event -> leaveFor(setUp));
        section("Einrichtung").row("Schritt für Schritt", "Geht noch einmal durch Anmeldung, Nachrichten, Berater und „Mein Handel“, wie beim "
                + "ersten Start. Was du hier geändert hast, wird vorher gespeichert.", again);
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void save() {
        search.setGrows(grows.isSelected());
        // A number that was typed and not confirmed counts as well.
        Controls.commit(millis);
    }
}
