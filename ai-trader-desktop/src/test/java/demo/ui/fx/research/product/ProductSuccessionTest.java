package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.product.ProductSuccessors.Successor;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.stage.Popup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.*;

/** In the running demo: what takes the place of a warrant, what the change costs and how both halves of it are prepared. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductSuccessionTest {
    @TempDir Path home;

    private static void both(String name, Popup card) throws Exception {
        for (Theme theme : List.of(Theme.DARK, Theme.METAL)) onFx(() -> {
            ThemeManager.get().preview(theme);
            Node root = card.getScene().getRoot();
            root.applyCss();
            UiPreview.write(root, name + "-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
            return null;
        });
    }

    private static Popup card(DemoDesk desk, Instrument product) throws Exception {
        Popup card = onFx(() -> ProductCard.open(desk.services(), product, desk.stage().getScene().getRoot(), 300, 60));
        await("the card", () -> onFx(card::isShowing));
        return card;
    }

    @SuppressWarnings("unchecked") private static Optional<TableView<Successor>> table() {
        return control("product-successor-table", TableView.class).map(table -> (TableView<Successor>) table);
    }

    private static String comparison() {
        return control("product-comparison", Label.class).map(label -> label.getText().replace('\u00a0', ' ')).orElse("");
    }

    private static String typed(String field) {
        return control(field, TextField.class).map(TextField::getText).orElse("");
    }

    private static String selected(DemoDesk desk) {
        return desk.workspace().selection(WorkspaceState.DEFAULT_GROUP).map(selection -> selection.instrument().wkn()).orElse("");
    }

    @Test void theWarrantInItsLastWeeksHasSuccessors() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            List<Notice> told = new CopyOnWriteArrayList<>();
            desk.services().find(Notifications.class).orElseThrow().listen(told::add);
            Instrument ending = desk.instrument("DEMO-OC1");
            Popup card = card(desk, ending);
            await("three successors", () -> onFx(() -> table().filter(table -> table.getItems().size() == 3).isPresent()));
            await("the comparison in the table", () -> onFx(() -> card.getScene().getRoot().lookupAll(".label").stream()
                    .anyMatch(node -> ((Label) node).getText().equals("mit Wechsel"))));
            both("product-succession", card);
            Successor second = onFx(() -> {
                assertTrue(comparison().matches("Der Wechsel kostet etwa .* €: .* € Gebühren und .* € Spanne\\. .*"), comparison());
                assertTrue(comparison().contains("Halten bringt nur mehr, wenn die Aktie am 20. März über "), comparison());
                String first = comparison();
                Successor other = table().orElseThrow().getItems().get(1);
                table().orElseThrow().getSelectionModel().select(other);
                assertNotEquals(first, comparison());
                assertTrue(other.situation().lastDay().orElseThrow().isAfter(LocalDate.of(2026, 4, 18)));
                return other;
            });

            // The first half fills the ticket with everything the depot holds.
            press("product-sell");
            await("the sale", () -> onFx(() -> typed("order-quantity").equals("400")));
            onFx(() -> {
                assertEquals("DEMO06", selected(desk));
                assertTrue(control("order-sell", ToggleButton.class).orElseThrow().isSelected());
                card.hide();
                return null;
            });
            assertTrue(told.stream().noneMatch(notice -> notice.title().startsWith("Verkauft")));

            // Once it is sold, the other half is one press away.
            desk.account().position(desk.account().accounts().getFirst(), "DEMO-OC1", "0", "0");
            await("the reminder", () -> told.stream().anyMatch(notice -> notice.title().equals("Verkauft: Call auf Demo Chemie AG")));
            Notice sold = told.stream().filter(notice -> notice.title().startsWith("Verkauft")).findFirst().orElseThrow();
            String pieces = ProductOrders.pieces(second).orElseThrow().toPlainString();
            assertTrue(sold.text().startsWith("Fehlt noch der Nachfolger: " + pieces + " Stück Call "), sold.text());
            sold.actions().getFirst().run().run();
            await("the purchase", () -> onFx(() -> typed("order-quantity").equals(pieces) && selected(desk).equals(second.product().product().wkn())));
            onFx(() -> {
                assertTrue(control("order-buy", ToggleButton.class).orElseThrow().isSelected());
                assertFalse(typed("order-limit").isEmpty());
                return null;
            });

            // Three are not enough: the window of the search has all of them, limited the same way.
            card(desk, ending);
            await("the way to the search", () -> onFx(() -> control("product-more", Button.class).isPresent()));
            press("product-more");
            await("the window of the search", () -> onFx(() -> desk.workspace().state().panelOfKind(PanelKind.WARRANTS).isPresent()));
            String window = onFx(() -> desk.workspace().state().panelOfKind(PanelKind.WARRANTS).orElseThrow().panelId());
            await("it looks for the same", () -> {
                String read = desk.call("view_read", Map.of("panel", window));
                return read.contains("Instrument = Demo Chemie AG") && read.matches("(?s).*(Ersatz|Nachfolger) für Demo Call.*");
            });
            assertTrue(onFx(() -> control("product-more", Button.class).isEmpty()), "the card gives way");
            onFx(() -> {
                UiPreview.write(desk.stage().getScene().getRoot(), "product-succession-more.png");
                return null;
            });
        }
    }

    @Test void whoAsksEarlierSeesThemTooAndBuysInThePracticeAccount() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            AccountOverviewController accounts = desk.context().accountOverview();
            await("the accounts", () -> onFx(() -> accounts.selectedProperty().get() != null));
            onFx(() -> {
                accounts.select(accounts.accounts().filtered(PracticeAccounts::isPractice).getFirst());
                return null;
            });
            Popup card = card(desk, desk.instrument("DEMO-TL1"));
            await("the fold", () -> onFx(() -> control("product-successors", Button.class).isPresent()));
            onFx(() -> {
                assertTrue(table().isEmpty(), "the barrier is far away, nobody has to change");
                return null;
            });
            press("product-successors");
            await("successors", () -> onFx(() -> table().filter(table -> !table.getItems().isEmpty()).isPresent()));
            both("product-succession-turbo", card);
            Successor first = onFx(() -> {
                assertTrue(control("product-sell", Button.class).isEmpty(), "nothing of it lies in the practice account");
                assertTrue(comparison().contains("der Schein wertlos"), comparison());
                return table().orElseThrow().getSelectionModel().getSelectedItem();
            });
            press("product-buy");
            await("the ticket", () -> onFx(() -> control("order-buy", ToggleButton.class).filter(ToggleButton::isSelected).isPresent() && selected(desk).equals(first.product().product().wkn())));
            press("product-successors");
            await("folded again", () -> onFx(() -> table().isEmpty()));
            onFx(() -> {
                card.hide();
                return null;
            });
        }
    }
}
