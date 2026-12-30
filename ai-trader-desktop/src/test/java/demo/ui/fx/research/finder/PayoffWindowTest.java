package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductNames;
import com.aresstack.aitrader.domain.trading.derivative.ProductPurchase;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.TreeTableRow;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The picture of gain and loss in the running program: it says the same as the list, and "what if" is in the user's hands. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PayoffWindowTest extends FinderProgram {
    private static void painted(String panel) throws Exception {
        found(panel);
        await("the picture is there", () -> is(panel, view -> view.payoff().settled() && view.payoff().chart().picture() != null));
    }

    private static List<PayoffLegend.Entry> legend(String panel) throws Exception {
        painted(panel);
        return in(panel, view -> view.payoff().legend().entries());
    }

    private static PayoffLegend.Entry chosen(String panel) throws Exception {
        return legend(panel).stream().filter(PayoffLegend.Entry::chosen).findFirst().orElseThrow();
    }

    private static ProductPurchase purchase(String panel, FittingProduct product) throws Exception {
        return in(panel, view -> view.analysis().purchase(product.answer(), view.shown().expectation().stake(), view.shown().inputs()).orElseThrow());
    }

    private static void choose(String panel, String key) throws Exception {
        assertTrue(is(panel, view -> view.table().choose(key)), key);
        painted(panel);
    }

    /** The ring behind a product, scrolled into view. */
    private static Button ring(ProductFinderView view, String key) {
        view.table().applyCss();
        view.table().layout();
        return view.table().lookupAll(".tree-table-row-cell").stream().filter(node -> node instanceof TreeTableRow<?> row && row.getItem() instanceof ProductRow line && line.key().equals(key))
                .map(row -> (Button) row.lookup(".ring-button")).findFirst().orElseThrow();
    }

    private static void ring(String panel, String key) throws Exception {
        in(panel, view -> {
            ring(view, key).fire();
            return null;
        });
        painted(panel);
    }

    @Test void thePictureSaysTheSameAsTheList() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        ProductRow best = found(panel).getFirst();
        List<PayoffLegend.Entry> entries = legend(panel);
        assertEquals(List.of(ProductNames.brief(best.product().answer().terms()).whole(), "Die Aktie selbst"), entries.stream().map(PayoffLegend.Entry::name).toList());
        assertEquals(AnswerText.signed(best.product().answer().atTarget().result()), entries.getFirst().result());
        FittingProduct share = found(panel).getLast().product();
        assertEquals(AnswerText.signed(share.answer().atTarget().result()), entries.getLast().result());
        assertTrue(text(panel, "finder-payoff-question").matches("Aktie am 30\\. März bei \\d+ \\$ \\(\\+\\d+(,\\d)? %\\)"), text(panel, "finder-payoff-question"));
        assertFalse(is(panel, view -> view.lookup("#finder-payoff-back").isVisible()), "nothing to go back from");

        // The other line is the one the user clicks.
        ProductRow other = found(panel).stream().filter(row -> row.buyable() && !row.equals(best)).findFirst().orElseThrow();
        choose(panel, other.key());
        assertEquals(AnswerText.signed(other.product().answer().atTarget().result()), chosen(panel).result());

        // Its key figures stand under the names the glossary explains.
        List<String> figures = in(panel, view -> view.figures().figures().stream().map(figure -> figure.name()).toList());
        assertTrue(figures.containsAll(List.of("Basispreis", "Restlaufzeit", "Bezugsverhältnis", "Innerer Wert", "Zeitwert", "Omega", "Delta")), figures.toString());
    }

    @Test void theUserAsksWhatIf() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        FittingProduct best = found(panel).getFirst().product();
        ProductPurchase purchase = purchase(panel, best);
        painted(panel);
        PayoffLegend.Entry before = chosen(panel);
        double now = in(panel, view -> view.price().doubleValue());
        int days = in(panel, view -> view.payoff().question().day());

        // Another price: a click into the picture.
        onFx(() -> {
            PayoffChart chart = view(panel).payoff().chart();
            mouse(chart, MouseEvent.MOUSE_PRESSED, chart.place(now * 0.93));
            return null;
        });
        double asked = in(panel, view -> view.payoff().question().price());
        assertEquals(0.93, asked / now, 0.01);
        assertEquals(AnswerText.signed(purchase.sell(asked, days, 0).result()), chosen(panel).result());
        assertTrue(chosen(panel).result().startsWith("−"), chosen(panel).result());

        // Today instead of the day of the expectation: nothing of the time value has melted yet.
        onFx(() -> {
            AskLine day = view(panel).payoff().day();
            mouse(day, MouseEvent.MOUSE_PRESSED, day.point(0));
            return null;
        });
        assertEquals(AnswerText.signed(purchase.sell(asked, 0, 0).result()), chosen(panel).result());
        assertTrue(text(panel, "finder-payoff-question").startsWith("Aktie heute bei "), text(panel, "finder-payoff-question"));
        assertTrue(purchase.sell(asked, 0, 0).result().amount().compareTo(purchase.sell(asked, days, 0).result().amount()) > 0);

        // The market expects more movement: the warrant is worth more.
        onFx(() -> {
            AskLine fluctuation = view(panel).payoff().fluctuation();
            mouse(fluctuation, MouseEvent.MOUSE_PRESSED, fluctuation.point(1));
            return null;
        });
        double shift = in(panel, view -> view.payoff().question().volatilityShift());
        assertTrue(shift > 0.05, "moved by " + shift);
        assertEquals(AnswerText.signed(purchase.sell(asked, 0, shift).result()), chosen(panel).result());
        assertTrue(purchase.sell(asked, 0, shift).result().amount().compareTo(purchase.sell(asked, 0, 0).result().amount()) > 0);
        assertTrue(in(panel, view -> view.payoff().fluctuation().words()).matches("\\d+ % statt \\d+ %"));
        desk.shot("finder-what-if.png");

        // The mouse over the picture answers for the price below it, and what was asked for comes back when it leaves.
        String atPrice = chosen(panel).result();
        onFx(() -> {
            PayoffChart chart = view(panel).payoff().chart();
            mouse(chart, MouseEvent.MOUSE_MOVED, chart.place(now * 1.06));
            return null;
        });
        assertNotEquals(atPrice, chosen(panel).result());
        onFx(() -> {
            PayoffChart chart = view(panel).payoff().chart();
            mouse(chart, MouseEvent.MOUSE_EXITED, chart.place(now * 1.06));
            return null;
        });
        assertEquals(atPrice, chosen(panel).result());

        press(panel, "finder-payoff-back");
        assertEquals(before, chosen(panel), "back to the expectation");
        assertFalse(is(panel, view -> view.lookup("#finder-payoff-back").isVisible()));
    }

    @Test void whatIsKeptInThePictureKeepsItsColour() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        List<ProductRow> products = found(panel).stream().filter(ProductRow::buyable).toList();
        assertTrue(products.size() >= 5, "enough to compare: " + products.size());
        Map<String, Integer> colours = new HashMap<>();
        for (ProductRow row : products.subList(0, 4)) {
            choose(panel, row.key());
            int colour = chosen(panel).slot();
            ring(panel, row.key());
            colours.put(row.key(), colour);
            assertTrue(chosen(panel).held());
        }
        assertEquals(4, colours.values().stream().distinct().count(), "each its own: " + colours);

        // The fifth is there while it is chosen, in the colour that is left, and cannot be kept.
        ProductRow fifth = products.get(4);
        choose(panel, fifth.key());
        List<PayoffLegend.Entry> all = legend(panel);
        assertEquals(6, all.size(), "five products and the share: " + all);
        assertEquals(5, all.stream().filter(entry -> !entry.key().equals(ProductFamily.SHARE.name())).map(PayoffLegend.Entry::slot).distinct().count());
        for (PayoffLegend.Entry entry : all) if (colours.containsKey(entry.key())) assertEquals(colours.get(entry.key()), entry.slot(), "its colour stays");
        ring(panel, fifth.key());
        assertFalse(chosen(panel).held(), "one more than that would not be told apart");
        desk.shot("finder-five.png");

        // The other window shows the same ones beside its own.
        String certificates = open(PanelKind.CERTIFICATES, desk.instrument(SHARE));
        List<PayoffLegend.Entry> there = legend(certificates);
        for (Map.Entry<String, Integer> kept : colours.entrySet()) {
            assertTrue(there.stream().anyMatch(entry -> entry.key().equals(kept.getKey()) && entry.slot() == kept.getValue() && entry.held()), "kept in both windows: " + there);
        }

        // Taken out here, it is gone in both; its line in the list says so.
        String gone = products.get(1).key();
        onFx(() -> {
            PayoffLegend legend = view(certificates).payoff().legend();
            int at = legend.entries().stream().map(PayoffLegend.Entry::key).toList().indexOf(gone);
            legend.lookupAll(".away").stream().map(ButtonBase.class::cast).toList().get(at).fire();
            return null;
        });
        assertTrue(legend(certificates).stream().noneMatch(entry -> entry.key().equals(gone)));
        assertTrue(legend(panel).stream().noneMatch(entry -> entry.key().equals(gone)));
        for (ProductRow row : products) onFx(() -> {
            desk.services().find(FinderDesk.class).orElseThrow().letGo(desk.instrument(SHARE), row.key());
            return null;
        });
        assertEquals(2, legend(panel).size());
    }

    @Test void inASmallWindowPictureAndFiguresStandBesideIt() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        found(panel);
        try {
            onFx(() -> {
                desk.stage().setWidth(1366);
                desk.stage().setHeight(768);
                return null;
            });
            desk.run(new WorkspaceCommand.MaximizePanel(panel, false));
            await("no room for the picture", () -> is(panel, view -> view.getHeight() < 500 && view.lookup("#finder-payoff") == null));
            painted(panel);
            press(panel, "finder-more");
            assertTrue(is(panel, view -> view.more().isShowing()));
            List<String> beside = onFx(() -> labels(view(panel).more().getScene().getRoot()));
            assertTrue(beside.containsAll(List.of("Omega", "Tag", "Schwankung", "Die Aktie selbst")), beside.toString());

            // He goes on in the list, and what stands beside it follows.
            ProductRow other = found(panel).stream().filter(ProductRow::buyable).skip(1).findFirst().orElseThrow();
            onFx(() -> {
                Node list = view(panel).table();
                mouse(list, MouseEvent.MOUSE_PRESSED, new javafx.geometry.Point2D(30, 40));
                return null;
            });
            choose(panel, other.key());
            assertTrue(is(panel, view -> view.more().isShowing()), "a click into the window leaves it open");
            assertEquals(other.key(), chosen(panel).key());

            // A click anywhere else closes it.
            onFx(() -> {
                Node elsewhere = desk.stage().getScene().getRoot();
                mouse(elsewhere, MouseEvent.MOUSE_PRESSED, new javafx.geometry.Point2D(400, 5));
                return null;
            });
            assertFalse(is(panel, view -> view.more().isShowing()));

            // Whoever keeps a product in the picture sees it at once. The menu does what the ring does where that has no room.
            in(panel, view -> {
                view.table().getContextMenu().getItems().stream().filter(item -> "finder-keep".equals(item.getId())).findFirst().orElseThrow().fire();
                return null;
            });
            assertTrue(chosen(panel).held());
            assertTrue(is(panel, view -> view.more().isShowing()));
            onFx(() -> {
                view(panel).more().hide();
                desk.services().find(FinderDesk.class).orElseThrow().letGo(desk.instrument(SHARE), other.key());
                return null;
            });
        } finally {
            onFx(() -> {
                desk.stage().setWidth(1920);
                desk.stage().setHeight(1080);
                return null;
            });
        }
    }

    @Test void anAdvisorFindsEveryFigureByItsName() throws Exception {
        String panel = open(PanelKind.CERTIFICATES, desk.instrument(SHARE));
        List<ProductRow> rows = found(panel);
        painted(panel);
        String read = desk.call("view_read", Map.of("panel", panel));
        assertTrue(read.contains("Auszahlungsbild"), read);

        // The bonus certificate is one of the list, not the chosen product: it is chosen, so that its barrier can be framed.
        ProductRow bonus = rows.stream().filter(row -> row.family() == ProductFamily.BONUS && row.buyable()).findFirst().orElseThrow();
        assertNotEquals(bonus.key(), chosen(panel).key());
        String told = desk.call("view_point", Map.of("panel", panel, "target", "Bonusrendite"));
        assertTrue(told.contains("Bonusrendite"), told);
        assertEquals(bonus.family(), found(panel).stream().filter(row -> row.key().equals(keyOf(panel))).findFirst().orElseThrow().family());
        await("the figure is there", () -> is(panel, view -> view.figures().value("Bonusrendite") != null));

        assertTrue(desk.call("view_point", Map.of("panel", panel, "target", "Auszahlungsbild")).contains("Gewinn oder Verlust"));
        desk.call("view_set", Map.of("panel", panel, "setting", "Tag im Auszahlungsbild", "value", "heute"));
        int day = in(panel, view -> view.payoff().question().day());
        assertEquals(0, day);
        desk.call("view_point_end", Map.of());
        assertInstanceOf(Label.class, in(panel, view -> view.figures().value("Bonusrendite")));
    }

    private static String keyOf(String panel) {
        try {
            return chosen(panel).key();
        } catch (Exception gone) {
            throw new AssertionError(gone);
        }
    }
}
