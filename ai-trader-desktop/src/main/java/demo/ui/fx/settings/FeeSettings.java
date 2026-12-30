package demo.ui.fx.settings;

import com.aresstack.aitrader.application.research.ResearchServices;
import javafx.scene.Node;

/** The way from a window that calculates with fees to the page that explains and changes them. */
public final class FeeSettings {
    private FeeSettings() {
    }

    /**
     * Shows the page "Gebühren".
     *
     * @param from  something in the window that asks; the settings stand beside it
     * @param after calculates again once the settings are closed
     */
    public static void open(ResearchServices services, Node from, Runnable after) {
        services.find(SettingsWindow.class).ifPresent(settings -> {
            settings.show(from.getScene() == null ? null : from.getScene().getWindow(), FeesPage.ID);
            after.run();
        });
    }
}
