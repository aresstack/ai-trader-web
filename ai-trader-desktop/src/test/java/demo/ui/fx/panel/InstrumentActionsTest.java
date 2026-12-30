package demo.ui.fx.panel;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.assistant.AskAboutInstrument;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The common right-click entries of a security: registered once, in every window's own menu at the place it wants. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class InstrumentActionsTest {
    private static final Instrument SHARE = new Instrument("DEMO1", "Demo Industrie AG", "Xetra", "EUR");

    @Test void everyOpeningShowsTheEntriesOnceAndInBlocks() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        FutureTask<Void> run = new FutureTask<>(() -> {
            ResearchServices services = new ResearchServices();
            InstrumentActions actions = new InstrumentActions();
            services.provide(InstrumentActions.class, actions);
            actions.register("alarm", 200, target -> List.of(new MenuItem("Alarm für " + target.instrument().name())));
            actions.register("practice", 100, target -> List.of(new MenuItem("alt")));
            actions.register("practice", 100, target -> List.of(new MenuItem("Im Übungskonto kaufen")));
            actions.register("broken", 150, target -> { throw new IllegalStateException("weg"); });
            AskAboutInstrument.install(services);

            StackPane root = new StackPane();
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 200, 100));
            stage.show();
            try {
                ContextMenu menu = new ContextMenu(new MenuItem("Entfernen"));
                Instrument[] clicked = {SHARE};
                InstrumentActions.attach(services, menu, () -> Optional.ofNullable(clicked[0])
                        .map(instrument -> new InstrumentActions.Target(instrument, null, null, PanelKind.WATCHLIST, root)));
                List<String> expected = List.of("Entfernen", "—", "Im Übungskonto kaufen", "Alarm für Demo Industrie AG", "—", "Berater fragen");
                for (int opening = 0; opening < 2; opening++) {
                    menu.show(root, 10, 10);
                    assertEquals(expected, texts(menu));
                    menu.hide();
                }
                // For several rows at once, or none, the window's own entries stand alone.
                clicked[0] = null;
                menu.show(root, 10, 10);
                assertEquals(List.of("Entfernen"), texts(menu));
                menu.hide();

                // A window says where they belong: below what it is for, above what only concerns its list.
                actions.register("product", 50, target -> List.of(new MenuItem("Zur Aktie")));
                actions.register("trading", 300, target -> List.of(new MenuItem("Handelsplan")));
                ContextMenu list = new ContextMenu(new MenuItem("Im neuen Chart zeigen"), InstrumentActions.place(), new MenuItem("Entfernen"));
                InstrumentActions.attach(services, list, () -> Optional.ofNullable(clicked[0])
                        .map(instrument -> new InstrumentActions.Target(instrument, null, null, PanelKind.WATCHLIST, root)));
                for (int opening = 0; opening < 2; opening++) {
                    clicked[0] = SHARE;
                    list.show(root, 10, 10);
                    assertEquals(List.of("Im neuen Chart zeigen", "—", "Zur Aktie", "—", "Im Übungskonto kaufen", "Alarm für Demo Industrie AG", "—",
                            "Handelsplan", "—", "Berater fragen", "—", "Entfernen"), texts(list));
                    list.hide();
                    clicked[0] = null;
                    list.show(root, 10, 10);
                    assertEquals(List.of("Im neuen Chart zeigen", "—", "Entfernen"), texts(list));
                    list.hide();
                }
            } finally {
                stage.close();
            }
            return null;
        });
        Platform.runLater(run);
        run.get(30, TimeUnit.SECONDS);
    }

    private static List<String> texts(ContextMenu menu) {
        return menu.getItems().stream().map(item -> item instanceof SeparatorMenuItem ? "—" : item.getText()).toList();
    }
}
