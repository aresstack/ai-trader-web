package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.product.ProductMemory;
import com.aresstack.aitrader.application.product.ProductReminders;
import com.aresstack.aitrader.application.product.ProductWatch;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.settings.SettingsWindow;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Popup;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** In the running demo: what the user hears of the products in the depot, where a click on it leads and where it is set. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductNoticesTest {
    @TempDir Path home;

    private static Optional<Node> card(DemoDesk desk, String title) {
        return desk.stage().getScene().getRoot().lookupAll(".notice-title").stream()
                .filter(label -> ((Label) label).getText().startsWith(title)).map(Node.class::cast).findFirst();
    }

    private static void both(String name, Node root) throws Exception {
        for (Theme theme : List.of(Theme.DARK, Theme.METAL)) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                root.applyCss();
                UiPreview.write(root, name + "-" + theme.name().toLowerCase() + ".png");
                return null;
            });
        }
    }

    @Test void theProductsInTheDepotSpeakUp() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            ProductWatch watch = desk.services().find(ProductWatch.class).orElseThrow();
            AlertDesk alarms = desk.services().find(AlertDesk.class).orElseThrow();
            Notifications notifications = desk.services().find(Notifications.class).orElseThrow();
            List<Notice> told = new CopyOnWriteArrayList<>();
            notifications.listen(told::add);
            Instrument ending = desk.instrument("DEMO-OC1");
            String expiry = "product-expiry:" + InstrumentRef.of(ending).key();
            await("the warrant in its last weeks", () -> {
                watch.look();
                return told.stream().anyMatch(notice -> notice.id().equals(expiry));
            });
            Notice notice = told.stream().filter(one -> one.id().equals(expiry)).findFirst().orElseThrow();
            assertTrue(notice.title().matches("Noch \\d\\d Tage: Call auf Demo Chemie AG"), notice.title());
            assertTrue(notice.text().contains("Die Aktie"), notice.text());

            String turbo = "knockout:" + InstrumentRef.of(desk.instrument("DEMO-TL1")).key();
            await("the alarm of the knock-out", () -> alarms.find(turbo).isPresent());
            assertTrue(alarms.find(turbo).map(Alert::line).orElseThrow().startsWith("Demo Turbo Long 5 % vor dem Knock-out"));
            // Told once more, for a card leaves by itself after some seconds.
            notifications.tell(notice);
            await("the card of the warrant", () -> onFx(() -> card(desk, notice.title()).isPresent()));
            assertFalse(onFx(() -> card(desk, "Alarm gesetzt").isPresent()), "nobody has asked for that alarm, so it only stands in the list");
            both("product-notices", desk.stage().getScene().getRoot());

            // A click shows how the product stands.
            notifications.tell(notice);
            await("the click", () -> onFx(() -> card(desk, notice.title()).map(title -> {
                title.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, true, null));
                return title;
            }).isPresent()));
            await("the product", () -> onFx(() -> control("product-title", Label.class).filter(label -> label.getText().equals("Call auf Demo Chemie AG")).isPresent()));
            Popup shown = onFx(() -> (Popup) Window.getWindows().stream().filter(window -> window instanceof Popup popup
                    && popup.getContent().stream().anyMatch(ProductView.class::isInstance)).findFirst().orElseThrow());
            await("it is valued", () -> onFx(() -> control("product-sentence", Label.class).filter(label -> label.getText().contains("Tag ohne Bewegung")).isPresent()));
            both("product-notice-card", shown.getScene().getRoot());
            onFx(() -> {
                assertTrue(shown.getX() + shown.getWidth() <= desk.stage().getX() + desk.stage().getWidth(), "inside the window");
                shown.hide();
                return null;
            });

            // Its button leads to what could take the place of the warrant.
            notifications.tell(notice);
            await("the button", () -> onFx(() -> desk.stage().getScene().getRoot().lookupAll(".button").stream()
                    .filter(node -> node instanceof Button button && button.getText().equals("Wechseln")).map(Button.class::cast).findFirst().map(button -> {
                        button.fire();
                        return button;
                    }).isPresent()));
            await("the successors", () -> onFx(() -> control("product-successor-table", TableView.class).filter(table -> !table.getItems().isEmpty()).isPresent()));
            onFx(() -> {
                control("product-successor-table", TableView.class).orElseThrow().getScene().getWindow().hide();
                return null;
            });

            // Nothing is told twice, and what is set counts from the next look on.
            int before = told.size();
            desk.services().find(ProductMemory.class).orElseThrow().change(state -> state.with(new ProductReminders(30, 0, 8, 0, false)));
            await("the other distance", () -> {
                watch.look();
                return alarms.find(turbo).map(Alert::line).orElse("").startsWith("Demo Turbo Long 8 %");
            });
            assertEquals(before, told.stream().filter(one -> !one.id().startsWith("alert")).count(), told.toString());

            Platform.runLater(() -> desk.services().find(SettingsWindow.class).orElseThrow().show(desk.stage(), "notices"));
            await("the settings", () -> onFx(() -> control("product-barrier", ComboBox.class).isPresent()));
            onFx(() -> {
                ComboBox<?> barrier = control("product-barrier", ComboBox.class).orElseThrow();
                assertEquals(8.0, barrier.getValue());
                return null;
            });
            both("product-settings", onFx(() -> control("product-barrier", ComboBox.class).orElseThrow().getScene().getRoot()));
            onFx(() -> {
                control("product-barrier", ComboBox.class).orElseThrow().getScene().getWindow().hide();
                return null;
            });
        }
    }
}
