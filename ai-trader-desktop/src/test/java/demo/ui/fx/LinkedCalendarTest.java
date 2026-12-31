package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Place;
import demo.ui.fx.present.Stagehand;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The calendar in the whole program: a country or a line of business chosen in one window holds in the ones linked with it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LinkedCalendarTest {
    /** Not deleted: a program just closed may still write its caches for a moment. */
    @TempDir(cleanup = CleanupMode.NEVER) Path home;
    private DemoDesk desk;

    @AfterEach void stop() throws Exception {
        if (desk != null) desk.close();
    }

    @Test void theCalendarGoesByTheOverviewAndTheOverviewByTheCalendar() throws Exception {
        desk = DemoDesk.open(home, "2026-12-29T16:30:00Z");
        String overview = open(PanelKind.INDICES), calendar = open(PanelKind.EVENT_CALENDAR);
        await("the week", () -> onFx(() -> node(".event-calendar .event-tile") != null));

        onFx(() -> desk.workspace().in(overview).showPlace(Place.country("DE", "Deutschland")));
        await("the calendar says what it is narrowed to", () -> "Deutschland".equals(text("#scope-place-" + calendar)));
        String told = Stagehand.get().read(calendar, 5, 1, "");
        assertTrue(told.contains("Land = Deutschland"), told);

        String answer = Stagehand.get().set(calendar, "Branche", "Autos");
        assertFalse(answer.contains("nicht"), answer);
        await("the overview goes by the calendar", () -> "Autos".equals(text("#scope-branch-" + overview)));
        MarketScope both = onFx(() -> desk.workspace().scope());
        assertEquals("Deutschland, Autos", both.name());

        // Central banks have no line of business: the title greys it out here, and the other window keeps it.
        Stagehand.get().set(calendar, "Welche Termine", "Notenbanken und Konjunktur");
        await("the title says what has no effect", () -> onFx(() -> ((ButtonBase) node("#scope-branch-" + calendar)).getTooltip().getText().startsWith("Notenbanken und Konjunktur gelten für alle Branchen.")));
        assertEquals("Autos", text("#scope-branch-" + overview));

        // One click in the title of the calendar shows everything again, in both.
        onFx(() -> {
            ((ButtonBase) node("#scope-place-" + calendar)).fire();
            ((ButtonBase) node("#scope-branch-" + calendar)).fire();
            return null;
        });
        await("everything again", () -> onFx(() -> desk.workspace().scope().everything()) && text("#scope-place-" + overview).isEmpty() && text("#scope-branch-" + overview).isEmpty());
        assertEquals("Notenbanken und Konjunktur", onFx(() -> ((MenuButton) node("#events-selection")).getText()));
    }

    private static String open(PanelKind kind) {
        return Stagehand.get().open(kind.id(), "");
    }

    private Node node(String selector) {
        return desk.stage().getScene().getRoot().lookup(selector);
    }

    /** What a button in a title says; empty while it is not shown. */
    private String text(String selector) throws Exception {
        return onFx(() -> node(selector) instanceof Labeled label && label.isVisible() ? label.getText() : "");
    }
}
