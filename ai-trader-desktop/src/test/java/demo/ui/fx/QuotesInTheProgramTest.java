package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.ui.PriceGlow;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The window "Kurse" beside the chart of the running program: a warrant with its issuer's price and the share behind it, a new
 * price that lights up, a click that fills in the order without sending it, and the way to where the price comes from.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class QuotesInTheProgramTest {
    @TempDir Path home;

    @Test void aWarrantOnOneCardAndAClickThatFillsInTheOrder() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            desk.application().workspaces().execute(new WorkspaceCommand.ActivatePerspective("trading")).get(60, TimeUnit.SECONDS);
            FxWorkspace workspace = onFx(() -> desk.application().workspaces().active());
            workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.QUOTE)).get(60, TimeUnit.SECONDS);
            Instrument warrant = desk.context().overview().search("Demo Discount-Call 1").getFirst();
            Listing issuer = desk.context().overview().listings(warrant).stream().filter(listing -> listing.venue().equals("Demo Emittent")).findFirst().orElseThrow();
            workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, warrant, issuer)).get(60, TimeUnit.SECONDS);
            await("the issuer's price", () -> onFx(() -> text("quote-price").endsWith(" €") && text("quote-words").startsWith("Der Emittent stellt gerade Kurse")));
            await("the share behind it", () -> onFx(() -> text("quote-underlying").equals("Demo Industrie") && text("quote-underlying-price").endsWith(" €")));
            await("its year", () -> onFx(() -> !text("quote-year-low").isEmpty()));
            assertEquals(text("quote-price"), onFx(() -> text("quote-bid") + " €"), "it is worth what a sale brings");
            Thread.sleep(400);
            desk.shot("quote-program.png");

            desk.quote(issuer, "2.41", "2.43");
            await("a new price", () -> onFx(() -> text("quote-price").equals("2,41 €")));
            assertTrue(onFx(() -> ((PriceGlow) control("quote-price", Label.class).orElseThrow().getParent()).lit()), "it lights up");
            desk.shot("quote-program-lit.png");

            int bankOrders = desk.application().demoBroker().accountDataPort().orders(new AccountId("DEMO-DEPOT-1")).size();
            onFx(() -> {
                Node ask = card().lookup("#quote-ask");
                ask.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 0, 0, MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, true, null));
                return null;
            });
            await("the limit of a purchase", () -> onFx(() -> control("order-limit", TextField.class).filter(field -> field.getText().equals("2,43")).isPresent()));
            assertEquals(bankOrders, desk.application().demoBroker().accountDataPort().orders(new AccountId("DEMO-DEPOT-1")).size(), "nothing went to the bank");

            onFx(() -> {
                control("quote-origin", Hyperlink.class).orElseThrow().fire();
                return null;
            });
            await("where the price comes from, in a window of its own", () -> onFx(() -> workspace.state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.QUOTE_SOURCES
                    && workspace.selection(panel.selectionGroup()).filter(selection -> selection.instrument().id().equals(warrant.id())).isPresent())));
        }
    }

    private static String text(String id) {
        return control(id, Labeled.class).map(Labeled::getText).orElse("");
    }

    /** The window "Kurse"; other windows show a bid and an ask as well. */
    private static Node card() {
        Node step = control("quote-price", Label.class).orElseThrow();
        while (!step.getStyleClass().contains("quote-panel")) step = step.getParent();
        return step;
    }
}
