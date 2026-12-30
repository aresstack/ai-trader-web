package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The tooltip of a menu entry on screen. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MenuTipsTest {
    @BeforeAll static void startToolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of this JVM started it.
        }
    }

    @Test void whatChangesWhileTheMenuIsOpenIsWhatTheTooltipSays() throws Exception {
        MenuItem item = MenuTips.tip(new MenuItem("Von den Beratern"), "Wählbar, sobald der Preis dasteht.");
        MenuButton menu = onFx(() -> new MenuButton("Schreiben", null, item));
        Stage stage = onFx(() -> {
            Stage shown = new Stage();
            shown.setScene(new Scene(menu, 300, 80));
            shown.show();
            menu.show();
            return shown;
        });
        try {
            await("the entry with its tooltip", () -> onFx(() -> tooltip(item) != null));
            onFx(() -> MenuTips.tip(item, "Die Berater haben kein Guthaben."));
            assertEquals("Die Berater haben kein Guthaben.", onFx(() -> {
                Bounds at = item.getStyleableNode().localToScreen(item.getStyleableNode().getLayoutBounds());
                tooltip(item).show(item.getStyleableNode(), at.getMaxX(), at.getMinY());
                String said = tooltip(item).getText();
                tooltip(item).hide();
                return said;
            }));
        } finally {
            onFx(() -> {
                menu.hide();
                stage.close();
                return null;
            });
        }
    }

    private static Tooltip tooltip(MenuItem item) {
        Node row = item.getStyleableNode();
        return row == null ? null : (Tooltip) row.getProperties().get("aitrader.menu-tip.shown");
    }
}
