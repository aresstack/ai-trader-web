package demo.ui.fx;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentCode;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import demo.ui.fx.practice.Numbers;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.present.Stagehand;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.*;

/** The ticket never shows another security than the windows around it, and an order begun is there again on the way back. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class OrderTicketFocusTest {
    private static final String BANK = "Demo Bank AG", INDUSTRY = "Demo Industrie AG", CHEMISTRY = "Demo Chemie AG";
    /** Not deleted: a program just closed may still write its caches for a moment. */
    @TempDir(cleanup = CleanupMode.NEVER) Path home;
    private DemoDesk desk;

    @AfterEach void stop() throws Exception {
        if (desk != null) desk.close();
    }

    @Test void followsTheWindowInFocusAndKeepsWhatWasBegun() throws Exception {
        desk = DemoDesk.open(home);
        practise();
        desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, named(CHEMISTRY), null));
        await("the last pick in a list", () -> CHEMISTRY.equals(security()));
        String bank = Stagehand.get().open("chart", BANK), industry = Stagehand.get().open("chart", INDUSTRY);
        await("a chart with a security of its own", () -> INDUSTRY.equals(security()) && venue() != null);
        assertFalse(unfinished(), "nothing was entered yet");

        focus(bank);
        await("the other chart", () -> BANK.equals(security()) && onFx(() -> venues().getItems().size() > 1));
        Listing elsewhere = onFx(() -> venues().getItems().stream().filter(listing -> !listing.equals(venues().getValue())).findFirst().orElseThrow());
        onFx(() -> {
            venues().setValue(elsewhere);
            type().setValue(OrderDraft.Type.LIMIT);
            number("order-quantity").setText("100");
            number("order-limit").setText("19,50");
            return null;
        });
        focus(industry);
        await("another security starts with an empty ticket", () -> INDUSTRY.equals(security()) && unfinished());
        assertEquals("", entered("order-quantity"));
        assertEquals("", entered("order-limit"));
        assertEquals("Angefangene Order: " + BANK, onFx(() -> link().getText()));
        desk.shot("order-unfinished.png");

        focus(bank);
        await("the order is there again", () -> BANK.equals(security()) && "100".equals(entered("order-quantity")));
        assertBegun(elsewhere);

        focus(industry);
        await("the way back", () -> INDUSTRY.equals(security()) && unfinished());
        press("order-unfinished");
        await("the link leads back", () -> BANK.equals(security()) && "100".equals(entered("order-quantity")));
        assertBegun(elsewhere);
        assertEquals(BANK, desk.workspace().selection(WorkspaceState.FOCUS_GROUP).orElseThrow().instrument().name(), "and the windows around it go along");

        // A security picked once more in the list it came from is still the same order.
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, named(BANK), elsewhere));
        assertEquals("100", entered("order-quantity"));
        press("order-send");
        press("order-confirm-send");
        await("sent", () -> entered("order-quantity").isEmpty());
        focus(industry);
        await("another security", () -> INDUSTRY.equals(security()));
        assertFalse(unfinished(), "an order that went out is not begun");

        // Another window comes to the front while the last question is still open.
        enter("order-quantity", "5");
        focus(bank);
        await("the bank again", () -> BANK.equals(security()) && unfinished());
        onFx(() -> {
            type().setValue(OrderDraft.Type.MARKET);
            number("order-quantity").setText("3");
            return null;
        });
        press("order-send");
        await("the question", () -> onFx(() -> control("order-confirm-send", ButtonBase.class).isPresent()));
        focus(industry);
        await("its own entries", () -> INDUSTRY.equals(security()) && "5".equals(entered("order-quantity")) && unfinished());
        press("order-confirm-send");
        await("what went out is not offered once more", () -> !unfinished());
        assertEquals("5", entered("order-quantity"), "the other order is untouched");
    }

    @Test void anOrderPreparedElsewhereGoesToItsOwnSecurityAndVenue() throws Exception {
        desk = DemoDesk.open(home);
        practise();
        desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        String chart = Stagehand.get().open("chart", CHEMISTRY);
        await("the chart leads", () -> CHEMISTRY.equals(security()) && onFx(() -> venues().getItems().size() > 1));
        enter("order-quantity", "7");
        Instrument bank = named(BANK);
        Listing venue = desk.context().overview().listings(bank).getLast();
        onFx(() -> {
            desk.services().find(PracticeDesk.class).orElseThrow().prepare(new PracticeTicket(bank, venue, OrderDraft.Side.BUY,
                    new BigDecimal("30"), new BigDecimal("19.00"), null, null, "Test"));
            return null;
        });
        await("the prepared order", () -> BANK.equals(security()) && "30".equals(entered("order-quantity")));
        assertEquals(venue.id(), venue().id());
        assertEquals("19,00", entered("order-limit"));

        // The one begun before is waiting, and one prepared for it takes its place with the venue it names.
        focus(chart);
        await("back at the chart", () -> CHEMISTRY.equals(security()) && "7".equals(entered("order-quantity")));
        Listing other = desk.context().overview().listings(bank).getFirst();
        assertNotEquals(other.id(), venue.id());
        desk.run(WorkspaceCommand.PrepareOrder.of(bank, other).with(OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, null, new BigDecimal("21.00")));
        await("the price somebody clicked", () -> BANK.equals(security()) && "21,00".equals(entered("order-limit")));
        assertEquals(other.id(), venue().id(), "the price is of this venue");
        assertTrue(onFx(() -> control("order-sell", ToggleButton.class).orElseThrow().isSelected()));

        // An advisor who takes the price of a share for that of its warrant hears it at once, and the ticket stays as it is.
        DeskTool.Handler advisor = desk.services().find(DeskToolbox.class).orElseThrow().find("practice_order_prepare").orElseThrow().handler();
        BigDecimal price = onFx(() -> desk.price(named(INDUSTRY)));
        Map<String, Object> mixedUp = Map.of("instrument", INDUSTRY, "pieces", 5, "stop", part(price, "1.5"), "target", part(price, "2"));
        assertEquals("Der Stopp muss unter dem Einstieg liegen.", assertThrows(IllegalArgumentException.class, () -> advisor.call(mixedUp)).getMessage());
        String done = ((DeskToolResult.Text) advisor.call(Map.of("instrument", INDUSTRY, "pieces", 5, "limit", part(price, "0.9"), "stop", part(price, "0.8"),
                "target", part(price, "1.2"), "reason", "Test"))).text();
        assertTrue(done.contains("Gesendet ist noch nichts"), done);
        await("what the advisor prepared", () -> INDUSTRY.equals(security()) && "5".equals(entered("order-quantity")));
        assertEquals(part(price, "0.8"), Numbers.positive(entered("order-follow-up-stop")).orElseThrow().setScale(2));

        // One that is to wait for a rise has the money for the higher price, and a price already passed is no reason to wait.
        BigDecimal higher = part(price, "1.5");
        advisor.call(Map.of("instrument", CHEMISTRY, "amount", 500, "rises_to", part(onFx(() -> desk.price(named(CHEMISTRY))), "1.5")));
        await("the breakout", () -> CHEMISTRY.equals(security()) && !entered("order-stop").isEmpty());
        assertEquals(OrderDraft.Type.STOP, onFx(() -> type().getValue()));
        assertTrue(Numbers.positive(entered("order-stop")).orElseThrow().multiply(new BigDecimal(entered("order-quantity"))).compareTo(new BigDecimal("500")) <= 0);
        assertThrows(IllegalArgumentException.class, () -> advisor.call(Map.of("instrument", INDUSTRY, "rises_to", higher, "limit", price)));
        String passed = assertThrows(IllegalArgumentException.class, () -> advisor.call(Map.of("instrument", INDUSTRY, "pieces", 1, "rises_to", part(price, "0.5")))).getMessage();
        assertTrue(passed.startsWith("Der Stopp muss über dem Kurs von ") && passed.endsWith(" liegen, sonst wird sofort gekauft."), passed);
    }

    /** Whatever the chain says, the title, the form and the way back are about one and the same security. */
    @Test void aTicketWithAnotherChainShowsWhatItsOrderIsFor() throws Exception {
        desk = DemoDesk.open(home);
        practise();
        desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, named(CHEMISTRY), null));
        String ticket = desk.workspace().state().panelOfKind(PanelKind.ORDER).orElseThrow().panelId();
        await("linked like any other window", () -> isFor(ticket, CHEMISTRY) && venue() != null && chain(ticket).startsWith("Verknüpft"));
        desk.run(new WorkspaceCommand.LinkPanel(ticket, null));
        await("crossed out", () -> chain(ticket).startsWith("Unverknüpft"));
        enter("order-quantity", "7");

        String chart = Stagehand.get().open("chart", BANK);
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, named(INDUSTRY), null));
        Thread.sleep(500);
        assertTrue(isFor(ticket, CHEMISTRY), "neither a chart nor a list turns it");
        assertEquals("7", entered("order-quantity"));
        desk.shot("order-unlinked.png");

        Instrument bank = named(BANK);
        onFx(() -> {
            desk.services().find(PracticeDesk.class).orElseThrow().prepare(new PracticeTicket(bank, null, OrderDraft.Side.BUY,
                    new BigDecimal("30"), new BigDecimal("19.00"), null, null, "Test"));
            return null;
        });
        await("an order prepared for another security does", () -> isFor(ticket, BANK) && "30".equals(entered("order-quantity")));
        assertTrue(chain(ticket).startsWith("Unverknüpft"));
        press("order-unfinished");
        await("the way back", () -> isFor(ticket, CHEMISTRY) && "7".equals(entered("order-quantity")));

        desk.run(WorkspaceCommand.PrepareOrder.of(named(INDUSTRY), null).with(OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, null, new BigDecimal("21.00")));
        await("a price clicked in another window", () -> isFor(ticket, INDUSTRY) && "21,00".equals(entered("order-limit")));
        assertEquals("", entered("order-quantity"), "the pieces are those of the other order");

        for (String window : List.of(chart, ticket)) desk.run(new WorkspaceCommand.LinkPanel(window, ColourGroup.YELLOW.id()));
        await("in a colour it shows what the colour shows", () -> isFor(ticket, BANK) && "30".equals(entered("order-quantity")));
        desk.run(WorkspaceCommand.AssignInstrument.of(chart, named(CHEMISTRY), null));
        await("and goes along with it", () -> isFor(ticket, CHEMISTRY) && "7".equals(entered("order-quantity")));
        desk.run(WorkspaceCommand.PrepareOrder.of(bank, null));
        await("the colour goes along with an order as well", () -> isFor(ticket, BANK)
                && BANK.equals(desk.workspace().state().selectionOf(chart).orElseThrow().instrument().name()));
    }

    /** The code in the title and the security in the form are the same. */
    private boolean isFor(String ticket, String name) throws Exception {
        String code = InstrumentCode.of(named(name));
        return name.equals(security()) && onFx(() -> control("instrument-code-" + ticket, Labeled.class).filter(label -> code.equals(label.getText())).isPresent());
    }

    private static String chain(String panelId) throws Exception {
        return onFx(() -> control("window-link-" + panelId, ButtonBase.class).map(Node::getAccessibleHelp).orElse(""));
    }

    private static BigDecimal part(BigDecimal price, String factor) {
        return price.multiply(new BigDecimal(factor)).setScale(2, RoundingMode.HALF_UP);
    }

    @Test void theButtonStaysInReachInALowWindow() throws Exception {
        desk = DemoDesk.open(home);
        practise();
        height(720);
        desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, named(BANK), null));
        await("the button at the lower edge", () -> BANK.equals(security()) && inReach());
        press("order-send-in-reach");
        await("what is missing", () -> "Menge angeben.".equals(message()));
        enter("order-quantity", "10");
        assertEquals("", message(), "it is not missing any more");
        await("what it comes to", () -> onFx(() -> control("order-total-in-reach", Label.class).filter(label -> label.getText().endsWith(" €")).isPresent()));
        desk.shot("order-send-in-reach.png");
        Stagehand.get().point("order", "Übungsorder senden", "");
        assertEquals("order-send-in-reach", onFx(() -> Spotlight.get().target().getId()), "a lesson points at the button in sight");
        await("framed", () -> onFx(() -> Spotlight.get().bounds() != null));
        Stagehand.get().unpoint();
        onFx(() -> {
            number("order-quantity").requestFocus();
            Robot robot = new Robot();
            for (int field = 0; field < 4; field++) robot.keyType(KeyCode.TAB);
            return null;
        });
        await("a field reached with the keyboard is not behind the button", () -> onFx(() -> {
            Node field = control("order-restriction", ComboBox.class).orElseThrow(), bar = desk.stage().getScene().getRoot().lookup(".send-bar");
            return field.isFocused() && bar.isVisible() && field.localToScene(field.getLayoutBounds()).getMaxY() <= bar.localToScene(bar.getLayoutBounds()).getMinY();
        }));
        press("order-send-in-reach");
        press("order-confirm-send");
        await("sent", () -> entered("order-quantity").isEmpty());
        assertFalse(message().isEmpty(), "what became of the order stays, although the quantity is gone");
        enter("order-quantity", "5");
        assertEquals("", message(), "until the next order begins");

        height(1150);
        desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.NEWS, false));
        await("the ticket fits and shows its own button only", () -> !inReach() && onFx(() -> control("order-send", ButtonBase.class).isPresent()));
        Stagehand.get().point("order", "Übungsorder senden", "");
        assertEquals("order-send", onFx(() -> Spotlight.get().target().getId()));
    }

    private void height(double value) throws Exception {
        onFx(() -> {
            desk.stage().setHeight(value);
            return null;
        });
    }

    /** What the bar at the lower edge says besides the button. */
    private String message() throws Exception {
        return onFx(() -> ((Label) desk.stage().getScene().getRoot().lookup(".send-bar .caption")).getText());
    }

    private static boolean inReach() throws Exception {
        return onFx(() -> control("order-send-in-reach", ButtonBase.class).isPresent());
    }

    @Test void anIndexOffersTheProductsOnItInstead() throws Exception {
        desk = DemoDesk.open(home);
        practise();
        desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, named(BANK), null));
        await("a share has the form", () -> BANK.equals(security()) && onFx(() -> control("order-quantity", TextField.class).isPresent()));
        Instrument index = desk.context().overview().search("Demo-Index").stream().filter(Instrument::isIndex).findFirst().orElseThrow();
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, index, null));
        await("nobody can buy an index", () -> index.name().equals(security()) && onFx(() -> control("order-quantity", TextField.class).isEmpty()
                && control("order-send", ButtonBase.class).isEmpty() && control("order-send-in-reach", ButtonBase.class).isEmpty()));

        MenuButton offers = onFx(() -> control("practice-offers", MenuButton.class).orElseThrow());
        onFx(() -> {
            offers.show();
            return null;
        });
        await("the best products", () -> onFx(() -> offers.getItems().stream().noneMatch(item -> item.getText().startsWith("Sucht"))));
        assertTrue(onFx(() -> offers.getItems().getFirst().getText().matches("Steigt Demo-Index 12 bis .* auf [0-9.]+,\\d\\d Pkt\\.")), onFx(() -> offers.getItems().getFirst().getText()));
        MenuItem first = onFx(() -> offers.getItems().stream().filter(item -> item.getId() != null).findFirst().orElseThrow());
        onFx(() -> {
            first.fire();
            offers.hide();
            return null;
        });
        await("the ticket is filled in for the product", () -> !index.name().equals(security()) && !entered("order-quantity").isEmpty());
        assertTrue(first.getText().contains(desk.workspace().selection(WorkspaceState.FOCUS_GROUP).orElseThrow().instrument().wkn()), first.getText());

        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, index, null));
        press("order-index-warrants");
        await("the search for warrants on it", () -> desk.workspace().state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.WARRANTS));
        assertEquals(index, desk.workspace().selection(WorkspaceState.DEFAULT_GROUP).orElseThrow().instrument());
        onFx(() -> {
            desk.context().accountOverview().select(new AccountId("DEMO-DEPOT-1"));
            return null;
        });
        await("the offers are for practising", () -> onFx(() -> control("practice-offers", MenuButton.class).isEmpty() && control("order-index-certificates", ButtonBase.class).isPresent()));
    }

    @Test void aShareLeadsToTheWarrantOnIt() throws Exception {
        desk = DemoDesk.open(home);
        practise();
        PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
        AccountId account = practice.broker().ownAccounts().getFirst();
        int orders = practice.broker().practiceOrders(account).size();
        desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        Instrument share = desk.instrument("DEMO-ARVX");
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, share, null));
        await("the share with the way to its products", () -> share.name().equals(security()) && venue() != null
                && onFx(() -> control("order-products", MenuButton.class).isPresent()));

        // Where the share is to be sold again says what the warrant has to do.
        // The order begins in euros, the share itself is followed in dollars.
        BigDecimal dollars = new BigDecimal("1.25");
        BigDecimal target = onFx(() -> desk.price(share).multiply(new BigDecimal("1.1")).divide(dollars, 0, RoundingMode.HALF_UP));
        String followed = String.format(java.util.Locale.GERMANY, "%.2f", target.multiply(dollars));
        onFx(() -> {
            control("order-follow-up", CheckBox.class).orElseThrow().fire();
            number("order-follow-up-limit").setText(target.toPlainString());
            return null;
        });
        List<MenuItem> offers = offers();
        assertTrue(offers.getFirst().getText().matches("Steigt " + share.name() + " bis .* auf " + followed + " \\$"), offers.getFirst().getText());
        assertEquals(List.of("Alle Optionsscheine", "Alle Zertifikate"), offers.subList(offers.size() - 2, offers.size()).stream().map(MenuItem::getText).toList());
        MenuItem best = offers.stream().filter(item -> item.getId() != null).findFirst().orElseThrow();
        desk.shot("order-share-to-warrant.png");
        onFx(() -> {
            best.fire();
            control("order-products", MenuButton.class).orElseThrow().hide();
            return null;
        });
        await("the ticket is filled in for the warrant", () -> !share.name().equals(security()) && !entered("order-quantity").isEmpty() && !entered("order-follow-up-limit").isEmpty());
        assertTrue(best.getText().contains(desk.workspace().selection(WorkspaceState.FOCUS_GROUP).orElseThrow().instrument().wkn()), best.getText());
        assertTrue(onFx(() -> control("order-products", MenuButton.class).isEmpty()), "a warrant has no products on it");
        assertEquals(orders, practice.broker().practiceOrders(account).size(), "nothing is sent by that");

        // A stop above the price would sell at once. The ticket says so while it is typed and asks nobody.
        onFx(() -> {
            exitType().setValue(OrderDraft.Type.OCO);
            number("order-follow-up-stop").setText(entered("order-follow-up-limit"));
            return null;
        });
        await("what is wrong with it", () -> onFx(() -> control("order-practice-costs", Label.class)
                .filter(label -> label.getText().endsWith("\nDer Stopp muss unter dem Einstieg liegen.")).isPresent()));
        desk.shot("order-stop-too-high.png");
        press("order-send");
        await("refused", () -> onFx(() -> control("order-status", Label.class).filter(label -> label.getText().equals("Der Stopp muss unter dem Einstieg liegen.")).isPresent()));
        assertTrue(onFx(() -> control("order-confirm-send", ButtonBase.class).isEmpty()));
        assertEquals(orders, practice.broker().practiceOrders(account).size());

        // In a depot of the bank nothing is offered for practising, the searches are.
        onFx(() -> {
            desk.context().accountOverview().select(new AccountId("DEMO-DEPOT-1"));
            return null;
        });
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, share, null));
        await("the share again", () -> share.name().equals(security()) && onFx(() -> control("order-products", MenuButton.class).filter(button -> button.getItems().size() == 2).isPresent()));
        onFx(() -> {
            control("order-products", MenuButton.class).orElseThrow().getItems().getFirst().fire();
            return null;
        });
        await("the search for warrants on it", () -> desk.workspace().state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.WARRANTS));
        assertEquals(share, desk.workspace().selection(WorkspaceState.DEFAULT_GROUP).orElseThrow().instrument());
    }

    @Test void aShareOfTheMoneyBecomesPiecesOfTheSecurityItWasChosenFor() throws Exception {
        desk = DemoDesk.open(home);
        practise();
        PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
        AccountId account = practice.broker().ownAccounts().getFirst();
        desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, named(CHEMISTRY), null));
        await("a share with a price", () -> CHEMISTRY.equals(security()) && priced());
        part("50 % des Guthabens");
        await("as many as half of the money buys", () -> !entered("order-quantity").isEmpty());
        BigDecimal half = practice.broker().available(account).multiply(new BigDecimal("0.5")), pieces = new BigDecimal(entered("order-quantity"));
        Listing venue = venue();
        assertTrue(cost(account, venue, pieces).compareTo(half) <= 0, pieces + " cost too much");
        assertTrue(cost(account, venue, pieces.add(BigDecimal.ONE)).compareTo(half) > 0, pieces + " could be more");

        // A purchase that waits for a higher price has to pay that one.
        BigDecimal higher = part(onFx(() -> desk.price(named(CHEMISTRY))), "1.5");
        for (OrderDraft.Type waiting : List.of(OrderDraft.Type.STOP, OrderDraft.Type.OCO)) {
            onFx(() -> {
                type().setValue(waiting);
                number("order-stop").setText(Numbers.price(higher));
                if (waiting.requiresLimit()) number("order-limit").setText("1");
                number("order-quantity").clear();
                return null;
            });
            part("Ganzes Guthaben");
            await("as many as the money buys at the stop", () -> !entered("order-quantity").isEmpty());
            BigDecimal all = new BigDecimal(entered("order-quantity"));
            assertEquals("", refusal(account, venue, waiting, all, higher), waiting + " of " + all);
            assertNotEquals("", refusal(account, venue, waiting, all.add(BigDecimal.ONE), higher), waiting + ": " + all + " could be more");
        }

        // A double click is one order.
        List<String> asked = new ArrayList<>();
        int orders = practice.broker().practiceOrders(account).size();
        onFx(() -> {
            ticket().setOrderAsker(new OrderFlow.Asker() {
                @Override public boolean confirm(String title, String text) {
                    return asked.add(text);
                }

                @Override public Optional<OrderChange> change(BrokerOrder order) {
                    return Optional.empty();
                }
            });
            type().setValue(OrderDraft.Type.MARKET);
            number("order-quantity").setText("1");
            ButtonBase send = control("order-send", ButtonBase.class).orElseThrow();
            send.fire();
            send.fire();
            return null;
        });
        await("sent", () -> entered("order-quantity").isEmpty());
        assertEquals(1, asked.size(), asked.toString());
        assertEquals(orders + 1, practice.broker().practiceOrders(account).size());
        press("order-send");
        await("the button works again", () -> onFx(() -> "Menge angeben.".equals(control("order-status", Label.class).map(Label::getText).orElse(""))));

        // Somebody is faster than the answer.
        Instrument other = named(INDUSTRY);
        Listing elsewhere = desk.context().overview().listings(other).getFirst();
        onFx(() -> {
            choice("50 % des Guthabens").fire();
            ticket().showSelection(other, elsewhere);
            number("order-quantity").setText("1");
            return null;
        });
        await("what the other one costs", () -> INDUSTRY.equals(security()) && onFx(() -> control("order-practice-costs", Label.class).isPresent()));
        assertEquals("1", entered("order-quantity"), "the pieces were meant for " + CHEMISTRY);

        onFx(() -> {
            control("order-sell", ToggleButton.class).orElseThrow().fire();
            return null;
        });
        part("Alles verkaufen");
        await("there is nothing to sell", () -> onFx(() -> "Davon liegt nichts im Übungskonto.".equals(control("order-status", Label.class).map(Label::getText).orElse(""))));
        Instrument held = practice.positions().getFirst().instrument();
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, held, null));
        await("one of the depot", () -> held.name().equals(security()));
        onFx(() -> {
            control("order-sell", ToggleButton.class).orElseThrow().fire();
            return null;
        });
        part("Alles verkaufen");
        assertEquals(practice.broker().held(account, held.id()).stripTrailingZeros().toPlainString(), entered("order-quantity"));
    }

    private static boolean priced() throws Exception {
        return onFx(() -> control("order-ask", ButtonBase.class).filter(button -> !button.isDisabled()).isPresent());
    }

    private BigDecimal cost(AccountId account, Listing venue, BigDecimal pieces) {
        return desk.services().find(PracticeDesk.class).orElseThrow().broker()
                .check(account, OrderDraft.builder(venue, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, pieces).build()).costs().orElseThrow().total();
    }

    private String refusal(AccountId account, Listing venue, OrderDraft.Type type, BigDecimal pieces, BigDecimal stop) {
        OrderDraft draft = OrderDraft.builder(venue, OrderDraft.Side.BUY, type, pieces).stop(stop).limit(type.requiresLimit() ? BigDecimal.ONE : null).build();
        return desk.services().find(PracticeDesk.class).orElseThrow().broker().check(account, draft).refusal();
    }

    /** Takes a share of what there is, from the menu behind the quantity. */
    private static void part(String text) throws Exception {
        onFx(() -> {
            choice(text).fire();
            return null;
        });
    }

    private static MenuItem choice(String text) {
        MenuButton unit = control("order-quantity-unit", MenuButton.class).orElseThrow();
        unit.show();
        unit.hide();
        return unit.getItems().stream().filter(item -> text.equals(item.getText())).findFirst().orElseThrow();
    }

    private static OrderPreparationView ticket() {
        for (Node step = number("order-quantity"); step != null; step = step.getParent()) if (step instanceof OrderPreparationView view) return view;
        throw new AssertionError("no ticket");
    }

    /** What stands in the menu beside the share once everything is found. */
    private List<MenuItem> offers() throws Exception {
        MenuButton button = onFx(() -> control("order-products", MenuButton.class).orElseThrow());
        onFx(() -> {
            button.show();
            return null;
        });
        await("the best products", () -> onFx(() -> button.getItems().size() > 4 && button.getItems().stream().noneMatch(item -> item.getText() != null && item.getText().startsWith("Sucht"))));
        return onFx(() -> List.copyOf(button.getItems()));
    }

    private void assertBegun(Listing venue) throws Exception {
        assertEquals("19,50", entered("order-limit"));
        assertEquals(OrderDraft.Type.LIMIT, onFx(() -> type().getValue()));
        assertEquals(venue.id(), venue().id(), "at the venue chosen for it");
        assertFalse(unfinished());
    }

    private void practise() throws Exception {
        PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
        onFx(() -> {
            desk.context().accountOverview().select(practice.broker().ownAccounts().getFirst());
            practice.settings(practice.settingsProperty().get().keepingTicketOpen(true));
            return null;
        });
    }

    private Instrument named(String name) {
        return desk.context().overview().search(name).getFirst();
    }

    private void focus(String panel) throws Exception {
        desk.run(new WorkspaceCommand.FocusPanel(panel));
    }

    private static String security() throws Exception {
        return onFx(() -> control("order-instruments", ComboBox.class).map(box -> box.getValue() instanceof Instrument shown ? shown.name() : "").orElse(""));
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<Listing> venues() {
        return control("order-listings", ComboBox.class).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<OrderDraft.Type> type() {
        return control("order-type", ComboBox.class).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<OrderDraft.Type> exitType() {
        return control("order-follow-up-type", ComboBox.class).orElseThrow();
    }

    private static Listing venue() throws Exception {
        return onFx(() -> venues().getValue());
    }

    private static TextField number(String id) {
        return control(id, TextField.class).orElseThrow();
    }

    private static void enter(String id, String text) throws Exception {
        onFx(() -> {
            number(id).setText(text);
            return null;
        });
    }

    private static String entered(String id) throws Exception {
        return onFx(() -> control(id, TextField.class).map(TextField::getText).orElse(""));
    }

    private static Hyperlink link() {
        return control("order-unfinished", Hyperlink.class).orElseThrow();
    }

    private static boolean unfinished() throws Exception {
        return onFx(() -> control("order-unfinished", ButtonBase.class).isPresent());
    }
}
