package demo.ui.fx.settings;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.TooltipDelay;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;

/** "Allgemein": what concerns the whole application and belongs to no single window. */
final class GeneralPage extends SettingsPage {
    private final Spinner<Integer> millis;

    GeneralPage(TooltipDelay delay) {
        super("general", "Allgemein", Icons.SLIDERS);
        // Applies at once, so that the next tooltip already shows the difference.
        millis = Controls.number(0, TooltipDelay.MAX_MILLIS, delay.millis(), 50);
        millis.setId("tooltip-delay");
        millis.valueProperty().addListener((observable, before, value) -> {
            if (value != null) delay.set(value);
        });
        section("Tooltips").row("Erscheinen nach", "So lange ruht die Maus auf einem Element, bevor sein Tooltip "
                + "erscheint. 0 zeigt ihn sofort. Standard: " + TooltipDelay.DEFAULT_MILLIS + " ms.", millis, new Label("ms"));
    }

    @Override protected void save() {
        // A number that was typed and not confirmed counts as well.
        Controls.commit(millis);
    }
}
