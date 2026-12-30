package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.product.ProductSituation;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.practice.Numbers;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** An order for a warrant, thought in prices of the share behind it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class UnderlyingPricesTest {
    private static final String LIMIT = "order-limit", SHARE = "order-limit-underlying";
    @TempDir(cleanup = CleanupMode.NEVER) Path home;
    private DemoDesk desk;

    @AfterEach void stop() throws Exception {
        if (desk != null) desk.close();
    }

    @Test void anOrderForAWarrantIsThoughtInPricesOfItsShare() throws Exception {
        desk = DemoDesk.open(home);
        PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
        onFx(() -> {
            practice.choose(practice.broker().ownAccounts().getFirst());
            return null;
        });
        desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        Instrument warrant = desk.instrument("DEMO-OC1");
        look(warrant);
        choose(OrderDraft.Type.LIMIT);
        await("the share's price can be typed", () -> onFx(() -> control(SHARE, TextField.class).filter(field -> !field.isDisabled()).isPresent()));
        ProductSituation now = desk.services().find(ProductSituations.class).orElseThrow().now(warrant);
        LocalDate today = now.today();

        // The price of an order says where the share stands then.
        type("order-quantity", "500");
        type(LIMIT, Numbers.price(now.prices().ask()));
        assertEquals(now.underlying().orElseThrow().doubleValue(), number(SHARE), now.underlying().orElseThrow().doubleValue() * 0.005, "it costs that now");
        String told = tip(SHARE);
        assertTrue(told.startsWith("Der Schein kostet etwa " + Numbers.price(now.prices().ask()) + " €, wenn die Aktie heute bei "), told);
        assertTrue(told.endsWith("Tippst du hier einen Kurs ein, folgt der Preis des Scheins."), told);

        // The other way round: bought when the share has fallen by three percent.
        double lower = Math.round(now.underlying().orElseThrow().doubleValue() * 97) / 100.0;
        String wanted = String.valueOf(lower).replace('.', ',');
        type(SHARE, wanted);
        double cost = now.costAt(java.math.BigDecimal.valueOf(lower), today).orElseThrow().doubleValue();
        assertEquals(cost, number(LIMIT), 0.006);
        assertTrue(cost < now.prices().ask().doubleValue());
        // It stays as it was typed while the prices run.
        Thread.sleep(2500);
        assertEquals(wanted, text(SHARE));
        assertEquals(cost, number(LIMIT), 0.006);
        picture("order-underlying");

        // Sold at the same price of the share it brings a little less than it cost.
        onFx(() -> {
            control("order-sell", ToggleButton.class).orElseThrow().fire();
            return null;
        });
        assertEquals(wanted, text(SHARE));
        double sale = now.priceAt(java.math.BigDecimal.valueOf(lower), today).orElseThrow().doubleValue();
        assertEquals(sale, number(LIMIT), 0.006);
        assertTrue(number(LIMIT) < cost);
        assertTrue(tip(SHARE).startsWith("Der Schein bringt etwa "), tip(SHARE));

        // A share has nothing behind it, and an order begun comes back with both prices.
        String limit = text(LIMIT);
        look(desk.instrument("DEMO-A"));
        await("nothing is left of it", () -> onFx(() -> control(LIMIT, TextField.class).isPresent() && control(SHARE, TextField.class).isEmpty()));
        assertEquals("", text(LIMIT));
        look(warrant);
        await("the order is there again", () -> onFx(() -> control(SHARE, TextField.class).filter(field -> !field.getText().isEmpty()).isPresent()));
        assertEquals(limit, text(LIMIT));
        assertEquals(lower, number(SHARE), lower * 0.01);

        // Where to get out again is thought in the share's prices as well.
        onFx(() -> {
            control("order-buy", ToggleButton.class).orElseThrow().fire();
            control("order-follow-up", CheckBox.class).orElseThrow().setSelected(true);
            return null;
        });
        await("target and stop have the share below them", () -> onFx(() -> control("order-follow-up-limit-underlying", TextField.class).isPresent()
                && control("order-follow-up-stop-underlying", TextField.class).isPresent()));
        double target = Math.round(now.underlying().orElseThrow().doubleValue() * 105) / 100.0, stop = Math.round(now.underlying().orElseThrow().doubleValue() * 95) / 100.0;
        type("order-follow-up-limit-underlying", String.valueOf(target).replace('.', ','));
        type("order-follow-up-stop-underlying", String.valueOf(stop).replace('.', ','));
        assertEquals(now.priceAt(java.math.BigDecimal.valueOf(target), today).orElseThrow().doubleValue(), number("order-follow-up-limit"), 0.006);
        assertEquals(now.priceAt(java.math.BigDecimal.valueOf(stop), today).orElseThrow().doubleValue(), number("order-follow-up-stop"), 0.006);
        picture("order-underlying-exit");

        // Nobody knows what moves this one: the field says so instead of taking a price.
        look(desk.instrument("DEMO-DC5"));
        await("it says why not", () -> onFx(() -> control(SHARE, TextField.class).filter(TextField::isDisabled).isPresent())
                && tip(SHARE).equals("Mehrere Basiswerte kommen in Frage."));
        desk.shot("order-underlying-unknown.png");
    }

    /** What a click in a list does. */
    private void look(Instrument instrument) throws Exception {
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument));
        await("the ticket is for " + instrument.name(), () -> onFx(() -> desk.stage().getScene().getRoot().lookup("#order-send") != null
                && control("order-ask", ButtonBase.class).filter(ask -> !ask.isDisabled()).isPresent()
                && desk.workspace().selection(WorkspaceState.DEFAULT_GROUP).orElseThrow().instrument().id().equals(instrument.id())));
        Thread.sleep(300);
    }

    @SuppressWarnings("unchecked")
    private static void choose(OrderDraft.Type type) throws Exception {
        onFx(() -> {
            ((ComboBox<OrderDraft.Type>) control("order-type", ComboBox.class).orElseThrow()).setValue(type);
            return null;
        });
    }

    private static void type(String field, String text) throws Exception {
        onFx(() -> {
            control(field, TextField.class).orElseThrow().setText(text);
            return null;
        });
    }

    private static String text(String field) throws Exception {
        return onFx(() -> control(field, TextField.class).orElseThrow().getText());
    }

    private static double number(String field) throws Exception {
        return Numbers.positive(text(field)).orElseThrow(() -> new AssertionError(field + " is empty")).doubleValue();
    }

    private static String tip(String field) throws Exception {
        return onFx(() -> control(field, TextField.class).orElseThrow().getTooltip().getText());
    }

    /** At both sizes a window has to work with, in both themes; nothing of the ticket is cut. */
    private void picture(String name) throws Exception {
        for (int width : new int[] {1366, 1920}) {
            onFx(() -> {
                desk.stage().setWidth(width);
                desk.stage().setHeight(width == 1366 ? 768 : 1080);
                return null;
            });
            for (Theme theme : new Theme[] {Theme.DARK, Theme.METAL}) {
                onFx(() -> {
                    ThemeManager.get().preview(theme);
                    window().setVvalue(name.endsWith("exit") ? 0.6 : 0);
                    return null;
                });
                Thread.sleep(500);
                desk.shot(name + "-" + width + "-" + theme.name().toLowerCase() + ".png");
            }
            onFx(() -> {
                fits(window().getContent(), window());
                return null;
            });
        }
    }

    private static ScrollPane window() {
        Node step = control(LIMIT, TextField.class).orElseThrow();
        while (!(step instanceof ScrollPane)) step = step.getParent();
        return (ScrollPane) step;
    }

    private static void fits(Node node, ScrollPane window) {
        if (!node.isVisible()) return;
        double right = window.localToScene(window.getViewportBounds()).getMaxX();
        if (node instanceof ButtonBase || node instanceof ComboBoxBase<?> || node instanceof TextInputControl || node instanceof Label) {
            assertTrue(node.localToScene(node.getLayoutBounds()).getMaxX() <= right + 1, node + " ends at "
                    + node.localToScene(node.getLayoutBounds()).getMaxX() + ", the window at " + right);
        }
        if (node instanceof Labeled words && !words.getText().isEmpty() && words.lookup(".text") instanceof Text drawn && !words.isWrapText()) {
            assertEquals(words.getText(), drawn.getText(), "cut");
        }
        if (node instanceof ComboBoxBase<?>) return;
        if (node instanceof javafx.scene.Parent parent) parent.getChildrenUnmodifiable().forEach(child -> fits(child, window));
    }
}
