package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The order book in the running program: a click on a price fills in the order with it as the limit and sends nothing. A
 * warrant has no order book, there the issuer's prices stand instead of an empty table.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DepthInTheProgramTest {
    @TempDir Path home;

    @Test void aClickOnAPriceIsTheLimitAndAWarrantShowsItsIssuer() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            desk.application().workspaces().execute(new WorkspaceCommand.ActivatePerspective("trading")).get(10, TimeUnit.SECONDS);
            FxWorkspace workspace = onFx(() -> desk.application().workspaces().active());
            select(workspace, desk.context().overview().search("Demo Industrie AG").getFirst(), null);
            await("the order book", () -> onFx(() -> prices().size() >= 10));
            onFx(() -> {
                control("depth-unit", MenuButton.class).orElseThrow().getItems().stream().filter(item -> "Stück".equals(item.getText())).findFirst().orElseThrow().fire();
                return null;
            });
            onFx(() -> {
                control("depth-amount", TextField.class).orElseThrow().setText("40");
                return null;
            });
            await("the order is about 40 pieces", () -> onFx(() -> text("depth-answer").startsWith("40 Stück ")));
            // An advisor reads the same book without the window, for the same order.
            String book = desk.call("venue_book", Map.of("security", "Demo Industrie AG"));
            assertTrue(book.contains("\nOrderbuch bei Demo Xetra, Stand ") && book.contains("eingestellt): " + onFx(() -> text("depth-answer"))), book);
            assertTrue(onFx(DepthInTheProgramTest::prices).stream().allMatch(price -> book.contains(" " + price + " €: ")), book);

            int bankOrders = desk.application().demoBroker().accountDataPort().orders(new AccountId("DEMO-DEPOT-1")).size();
            int practiceOrders = practice.broker().practiceOrders(practice.account()).size();
            // The third price of the buyers: whoever wants to pay less than now waits there.
            String price = onFx(() -> prices().get(2));
            onFx(() -> {
                click(lines().get(2));
                return null;
            });
            await("the limit is in the order window", () -> onFx(() -> control("order-limit", TextField.class)
                    .filter(field -> field.getText().equals(price.replaceAll("0+$", "").replaceAll(",$", ""))).isPresent()));
            assertEquals("40", onFx(() -> control("order-quantity", TextField.class).orElseThrow().getText()));
            desk.shot("depth-program.png");
            assertEquals(bankOrders, desk.application().demoBroker().accountDataPort().orders(new AccountId("DEMO-DEPOT-1")).size(), "nothing went to the bank");
            assertEquals(practiceOrders, practice.broker().practiceOrders(practice.account()).size(), "nor to the practice account");

            // A warrant: the issuer alone makes the price.
            Instrument warrant = desk.context().overview().search("Demo Discount-Call 1").getFirst();
            Listing issuer = desk.context().overview().listings(warrant).stream().filter(listing -> listing.venue().equals("Demo Emittent")).findFirst().orElseThrow();
            select(workspace, warrant, issuer);
            await("the issuer's price", () -> onFx(() -> text("depth-words").startsWith("Der Emittent stellt gerade Kurse")));
            assertTrue(onFx(() -> text("quote-spread")).endsWith(" Cent"));
            assertEquals("Kein Orderbuch: Hier gilt allein der Kurs des Emittenten.", onFx(() -> text("depth-bookless")));
            assertTrue(onFx(() -> text("depth-answer")).startsWith("40 Stück kosten "), () -> text("depth-answer"));
            desk.shot("depth-program-warrant.png");
            String without = desk.call("venue_book", Map.of("security", "DEMO01"));
            assertTrue(without.contains("Kein Orderbuch: Hier gilt allein der Kurs des Emittenten.") && without.contains(onFx(() -> text("depth-answer"))), without);
            assertTrue(without.endsWith("Gehandelt wird die Aktie dahinter: venue_book mit security=DEMOA1 (Demo Industrie AG)."), without);

            // The book is that of the share, and it is one click away in a window of its own.
            Hyperlink way = onFx(() -> control("underlying-depth", Hyperlink.class).orElseThrow());
            assertEquals("Orderbuch von Demo Industrie zeigen", onFx(way::getText));
            onFx(() -> {
                way.fire();
                return null;
            });
            await("a window about the share", () -> onFx(() -> workspace.state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.DEPTH && panel.group() == null
                    && workspace.selection(panel.selectionGroup()).filter(selection -> selection.instrument().wkn().equals("DEMOA1")).isPresent())));
        }
    }

    private static void select(FxWorkspace workspace, Instrument instrument, Listing listing) throws Exception {
        workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, listing)).get(10, TimeUnit.SECONDS);
    }

    private static String text(String id) {
        return control(id, Label.class).map(Label::getText).orElse("");
    }

    private static List<Node> lines() {
        return control("market-depth", Region.class).map(ladder -> ladder.lookupAll(".depth-line").stream().filter(Node::isVisible).toList()).orElse(List.of());
    }

    private static List<String> prices() {
        return lines().stream().map(line -> ((Label) line.lookup(".depth-price")).getText()).toList();
    }

    private static void click(Node line) {
        line.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 0, 0, MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, true, null));
    }
}
