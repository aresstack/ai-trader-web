package demo.ui.fx;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.practice.PracticeDesk;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From a share to the warrant on it: a right click at the price it is expected to reach, one entry, the ticket is filled in. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PracticeProductsTest {
    private static final String ENTRY = "practice-product";
    @TempDir Path home;

    @Test void aRightClickOnAShareFillsTheTicketWithAFittingWarrant() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            AccountId account = practice.broker().ownAccounts().getFirst();
            practice.broker().startOver(account, new BigDecimal("10000"));
            Instrument share = desk.instrument("DEMO-B");
            Listing venue = desk.context().overview().listings(share).getFirst();
            desk.quote(venue, "63.34", "63.36");

            // Pointed at in the chart: where the share is expected to go.
            List<MenuItem> offered = open(menu(desk, share, venue, new BigDecimal("68.43")));
            assertEquals("Steigt Demo Technologie AG bis 30. März auf 68,40 €", offered.getFirst().getText());
            assertEquals(List.of("practice-product-warrant", "practice-product-discount_warrant", "practice-product-knock_out"),
                    offered.stream().map(MenuItem::getId).filter(Objects::nonNull).toList());
            MenuItem warrant = offered.get(1);
            assertTrue(warrant.getText().startsWith("Call "), warrant.getText());

            // A click fills the ticket in; nothing is sent.
            onFx(() -> {
                warrant.fire();
                return null;
            });
            await("the ticket is for the practice account", () -> onFx(() -> control("order-practice", Label.class).isPresent()
                    && control("order-quantity", TextField.class).filter(field -> !field.getText().isEmpty()).isPresent()));
            Instrument chosen = onFx(() -> desk.application().workspaces().active().selection(WorkspaceState.DEFAULT_GROUP).orElseThrow().instrument());
            assertTrue(warrant.getText().contains(chosen.wkn()), chosen + " / " + warrant.getText());
            assertEquals(share.id(), desk.services().find(ProductLinks.class).orElseThrow().find(chosen).underlying().map(Instrument::id).orElse(""),
                    "the program knows at once what moves it");
            onFx(() -> {
                assertTrue(control("order-follow-up", CheckBox.class).orElseThrow().isSelected(), "target and stop go along");
                double target = number("order-follow-up-limit"), stop = number("order-follow-up-stop");
                assertTrue(target > stop && stop > 0, target + " / " + stop);
                return null;
            });
            assertTrue(practice.broker().practiceOrders(account).isEmpty());

            // Sent by the user, it is bought, and both exits wait.
            press("order-send");
            press("order-confirm-send");
            await("the warrant is in the account", () -> practice.broker().positions(account).size() == 1);
            assertEquals(chosen.id(), practice.broker().positions(account).getFirst().instrument().id());
            await("target and stop wait", () -> practice.broker().practiceOrders(account).stream().anyMatch(PracticeOrder::working));

            // Neither a warrant nor somebody who buys shares only needs a warrant; an index has nothing but products.
            assertTrue(entries(desk, chosen, null).stream().noneMatch(item -> ENTRY.equals(item.getId())));
            Instrument index = desk.context().overview().search("Demo-Index").stream().filter(Instrument::isIndex).findFirst().orElseThrow();
            assertEquals(List.of(ENTRY), entries(desk, index, null).stream().map(MenuItem::getId).filter(id -> id != null && id.startsWith("practice-")).toList());
            TraderProfiles profiles = desk.services().find(TraderProfiles.class).orElseThrow();
            profiles.change(mine -> mine.withRisingOnly(false));
            List<MenuItem> both = open(menu(desk, share, venue, null));
            assertTrue(both.getFirst().getText().startsWith("Steigt "), both.getFirst().getText());
            assertEquals(1, both.stream().filter(item -> item.getText().startsWith("Fällt ")).count());
            assertTrue(both.stream().anyMatch(item -> item.getText().startsWith("Put ")));
            profiles.change(mine -> mine.withProducts(Set.of(Product.SHARE)));
            assertFalse(entries(desk, share, null).stream().anyMatch(item -> ENTRY.equals(item.getId())));
        }
    }

    private static double number(String field) {
        return Double.parseDouble(control(field, TextField.class).orElseThrow().getText().replace(".", "").replace(',', '.'));
    }

    private static List<MenuItem> entries(DemoDesk desk, Instrument instrument, BigDecimal price) throws Exception {
        Listing venue = desk.context().overview().listings(instrument).getFirst();
        return onFx(() -> desk.services().find(InstrumentActions.class).orElseThrow()
                .items(new InstrumentActions.Target(instrument, venue, price, PanelKind.CHART, desk.stage().getScene().getRoot())));
    }

    private static Menu menu(DemoDesk desk, Instrument instrument, Listing venue, BigDecimal price) throws Exception {
        return (Menu) entries(desk, instrument, price).stream().filter(item -> ENTRY.equals(item.getId())).findFirst().orElseThrow();
    }

    /** Opens the entry the way the mouse does and waits until the search is over. */
    private static List<MenuItem> open(Menu menu) throws Exception {
        onFx(() -> {
            menu.show();
            return null;
        });
        await("the products are there", () -> onFx(() -> menu.getItems().stream().noneMatch(item -> item.getText().startsWith("Sucht"))));
        List<MenuItem> found = onFx(() -> List.copyOf(menu.getItems()));
        onFx(() -> {
            menu.hide();
            return null;
        });
        return found;
    }
}
