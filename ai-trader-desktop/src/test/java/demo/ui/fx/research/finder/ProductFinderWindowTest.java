package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts.Limits;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.informer.DerivativeFinderView;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The search by expectation in the running program, used like somebody who only knows what he expects of a share. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductFinderWindowTest {
    private static final String SHARE = "DEMO-ARVX";
    @TempDir static Path home;
    private static DemoDesk desk;
    private final List<String> opened = new ArrayList<>();

    @BeforeAll static void start() throws Exception {
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
        onFx(() -> {
            desk.stage().setWidth(1920);
            desk.stage().setHeight(1080);
            return null;
        });
    }

    @AfterAll static void stop() throws Exception {
        desk.close();
    }

    @AfterEach void closeWindows() throws Exception {
        for (String panel : opened) desk.run(new WorkspaceCommand.ClosePanel(panel));
        onFx(() -> {
            FinderDesk shared = desk.services().find(FinderDesk.class).orElseThrow();
            Instrument share = desk.instrument(SHARE);
            shared.endErrand(share);
            shared.say(share, com.aresstack.aitrader.application.finder.Opinion.usual(View.RISES));
            shared.kinds(FinderKind.WARRANTS, share, Kinds.offered(FinderKind.WARRANTS).getFirst());
            shared.kinds(FinderKind.CERTIFICATES, share, Kinds.offered(FinderKind.CERTIFICATES).getFirst());
            return null;
        });
    }

    // ── The user ──────────────────────────────────────────────

    private String open(PanelKind kind, Instrument instrument) throws Exception {
        String panel = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(kind, instrument, null));
        opened.add(panel);
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        return panel;
    }

    private static ProductFinderView view(String panel) {
        return (ProductFinderView) desk.stage().getScene().getRoot().lookup("#finder-" + panel);
    }

    /** Waits until the search has answered what was said last, and gives what the window shows. */
    private static List<ProductRow> found(String panel) throws Exception {
        await("the search has finished", () -> onFx(() -> view(panel) != null && view(panel).settled()));
        return onFx(() -> view(panel).table().lines());
    }

    private static <T> T in(String panel, java.util.function.Function<ProductFinderView, T> question) throws Exception {
        return onFx(() -> question.apply(view(panel)));
    }

    private static void type(String panel, String field, String text) throws Exception {
        onFx(() -> {
            TextField target = (TextField) view(panel).lookup("#" + field);
            target.requestFocus();
            target.setText(text);
            target.fireEvent(new javafx.event.ActionEvent());
            return null;
        });
    }

    private static String text(String panel, String field) throws Exception {
        return onFx(() -> view(panel).lookup("#" + field) instanceof TextField input ? input.getText() : ((Label) view(panel).lookup("#" + field)).getText());
    }

    private static void press(String panel, String button) throws Exception {
        await(button + " can be pressed", () -> onFx(() -> !view(panel).lookup("#" + button).isDisabled()));
        onFx(() -> {
            ((ButtonBase) view(panel).lookup("#" + button)).fire();
            return null;
        });
    }

    private static void mouse(Node node, javafx.event.EventType<MouseEvent> kind, Point2D inside) {
        Point2D at = node.localToScene(inside);
        node.fireEvent(new MouseEvent(kind, at.getX(), at.getY(), at.getX(), at.getY(), MouseButton.PRIMARY, 1, false, false, false, false, kind != MouseEvent.MOUSE_RELEASED, false, false, false, false, false, null));
    }

    // ── What he sees and does ─────────────────────────────────

    @Test void openingTheWindowIsEnough() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        List<ProductRow> lines = found(panel);
        assertEquals(ProductFamily.WARRANT, lines.getFirst().family());
        assertTrue(lines.getFirst().product().recommended(), "the first line can be suggested");
        assertEquals(ProductFamily.SHARE, lines.getLast().family(), "the share itself for comparison");
        assertTrue(lines.stream().anyMatch(row -> row.family() == ProductFamily.DISCOUNT_WARRANT && row.buyable()));
        assertTrue(lines.size() <= 10, "a choice, not a catalogue: " + lines.size());

        assertTrue(text(panel, "finder-target").matches("\\d+ \\$ \\(\\+\\d+(,\\d)? %\\)"), text(panel, "finder-target"));
        assertEquals("in 4 Wochen", text(panel, "finder-term"));
        assertTrue(text(panel, "finder-stop").contains("(−"), text(panel, "finder-stop"));
        String story = text(panel, "finder-story");
        assertTrue(story.matches("(?s).* Stück kosten .* €\\. Steigt die Aktie bis zum 30\\. März auf .* \\$, gewinnst du etwa .* €\\. Fällt sie stattdessen auf .* verlierst du etwa (9\\d|100) €.*"), story);
        assertEquals("Optionsscheine – Arvenix Systems", in(panel, view -> view.titleProperty().getValue()));

        // Every product is named in full: nothing in the first column ends with three dots.
        List<String> cut = onFx(() -> view(panel).table().lookupAll(".product-name").stream().map(Label.class::cast)
                .filter(name -> name.lookup(".text") instanceof javafx.scene.text.Text shown && !shown.getText().equals(name.getText())).map(Label::getText).toList());
        assertEquals(List.of(), cut);
        desk.shot("finder-warrants.png");
    }

    @Test void theRestOfAKindIsOneClickAway() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        List<ProductRow> before = found(panel);
        int at = before.indexOf(before.stream().filter(row -> row.more() > 0).findFirst().orElseThrow());
        int more = before.get(at).more();
        onFx(() -> {
            view(panel).table().getSelectionModel().select(at);
            return null;
        });
        await("all of them", () -> onFx(() -> view(panel).table().lines().size() == before.size() + more - 1));
        ProductRow next = in(panel, view -> view.table().selectedRow().orElseThrow());
        assertTrue(next.buyable() && !before.contains(next), "the list goes on with the next product");
        assertEquals(next, in(panel, view -> view.chosen().row()));
    }

    @Test void whatIsTypedIsSearchedForInBothWindows() throws Exception {
        String warrants = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        found(warrants);
        type(warrants, "finder-target", "+15 %");
        type(warrants, "finder-term", "3 Monate");
        found(warrants);
        assertTrue(text(warrants, "finder-target").endsWith("(+15 %)"), text(warrants, "finder-target"));
        assertEquals("in 3 Monaten", text(warrants, "finder-term"));
        assertTrue(text(warrants, "finder-story").contains("bis zum 2. Juni"), text(warrants, "finder-story"));

        type(warrants, "finder-target", "mehr");
        assertFalse(in(warrants, view -> ((SayField) view.lookup("#finder-target")).refusal()).isEmpty(), "what cannot be read is said beside the field");
        type(warrants, "finder-target", "+15 %");

        String certificates = open(PanelKind.CERTIFICATES, desk.instrument(SHARE));
        List<ProductRow> kinds = found(certificates);
        assertEquals("in 3 Monaten", text(certificates, "finder-term"));
        assertTrue(text(certificates, "finder-target").endsWith("(+15 %)"));
        // One line for every kind the provider's finder knows for a share, and the share.
        assertEquals(List.of(ProductFamily.KNOCK_OUT, ProductFamily.FACTOR, ProductFamily.DISCOUNT, ProductFamily.BONUS, ProductFamily.EXPRESS, ProductFamily.REVERSE_CONVERTIBLE, ProductFamily.RANGE,
                ProductFamily.OUTPERFORMANCE, ProductFamily.CAPITAL_PROTECTION, ProductFamily.SHARE), kinds.stream().map(ProductRow::family).toList());
        desk.shot("finder-certificates.png");
    }

    @Test void theTargetIsDraggedInTheChart() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        found(panel);
        String before = text(panel, "finder-target");
        FittingProduct best = in(panel, view -> view.table().selectedRow().orElseThrow().product());
        double now = in(panel, view -> view.price().doubleValue());
        onFx(() -> {
            TargetChart chart = view(panel).chart();
            mouse(chart, MouseEvent.MOUSE_PRESSED, chart.handle());
            mouse(chart, MouseEvent.MOUSE_DRAGGED, chart.at(now * 1.04, 20));
            return null;
        });
        await("the answers follow while the mouse is down", () -> onFx(() -> view(panel).table().lines().stream().filter(ProductRow::buyable)
                .anyMatch(row -> row.product().product().equals(best.product()) && row.product().answer().atTarget().result().compareTo(best.answer().atTarget().result()) != 0)
                || view(panel).table().lines().stream().noneMatch(row -> row.product() != null && row.product().product().equals(best.product()))));
        assertNotEquals(before, text(panel, "finder-target"));
        onFx(() -> {
            TargetChart chart = view(panel).chart();
            mouse(chart, MouseEvent.MOUSE_RELEASED, chart.at(now * 1.04, 20));
            return null;
        });
        found(panel);
        assertTrue(text(panel, "finder-target").matches(".*\\(\\+(3,9|4|4,1) %\\)"), text(panel, "finder-target"));
        assertEquals("bis 22.03.26", text(panel, "finder-term"));

        // Below the present price it is a falling share, and the calls become puts.
        onFx(() -> {
            TargetChart chart = view(panel).chart();
            mouse(chart, MouseEvent.MOUSE_PRESSED, chart.handle());
            mouse(chart, MouseEvent.MOUSE_DRAGGED, chart.at(now * 0.95, 20));
            mouse(chart, MouseEvent.MOUSE_RELEASED, chart.at(now * 0.95, 20));
            return null;
        });
        List<ProductRow> falling = found(panel);
        assertEquals(View.FALLS, in(panel, ProductFinderView::opinion).view());
        assertFalse(falling.getFirst().product().answer().terms().type().gainsWhenUnderlyingRises());
        assertTrue(text(panel, "finder-stop").contains("(+"), "the stop has changed sides: " + text(panel, "finder-stop"));
    }

    @Test void aProductIsAboutItsShare() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        FittingProduct product = found(panel).getFirst().product();
        Instrument warrant = desk.context().overview().findInstruments(product.product().wkn()).instruments().getFirst();
        String certificates = open(PanelKind.CERTIFICATES, warrant);
        found(certificates);
        assertEquals(desk.instrument(SHARE).name(), in(certificates, view -> view.share().name()));
        assertEquals("Zertifikate – Arvenix Systems", in(certificates, view -> view.titleProperty().getValue()));
    }

    @Test void anIndexHasProductsButNoShareToCompareWith() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.context().overview().search("Demo-Index 12").getFirst());
        List<ProductRow> lines = found(panel);
        assertTrue(lines.getFirst().buyable());
        assertTrue(lines.stream().noneMatch(row -> row.family() == ProductFamily.SHARE));
        List<String> names = onFx(() -> view(panel).table().getRoot().getChildren().stream().flatMap(kind -> kind.getChildren().stream()).filter(item -> item.getValue().buyable())
                .map(item -> String.valueOf(view(panel).table().getColumns().getFirst().getCellData(item))).toList());
        assertEquals(names.stream().distinct().toList(), names, "no two products are called the same");
        assertTrue(text(panel, "finder-target").matches("1\\d\\.\\d{3} \\(\\+\\d+(,\\d)? %\\)"), text(panel, "finder-target"));
        assertTrue(text(panel, "finder-story").matches("(?s).* Steigt der Index bis zum 30\\. März auf 1\\d\\.\\d{3} Pkt\\., .* ab 1\\d\\.\\d{3}(,\\d+)? Pkt\\. Kaufen .*"), text(panel, "finder-story"));
        assertFalse(lines.getFirst().product().product().name().contains("EUR"), lines.getFirst().product().product().name());
        desk.shot("finder-index.png");
    }

    @Test void whatCannotGainIsGreyedOutWithItsReason() throws Exception {
        String panel = open(PanelKind.CERTIFICATES, desk.instrument(SHARE));
        found(panel);
        onFx(() -> {
            desk.services().find(FinderDesk.class).orElseThrow().kinds(FinderKind.CERTIFICATES, desk.instrument(SHARE), Kinds.covering(List.of(ProductFamily.DISCOUNT)).orElseThrow());
            return null;
        });
        List<ProductRow> discounts = found(panel);
        assertTrue(discounts.stream().allMatch(row -> row.family() == ProductFamily.DISCOUNT || row.family() == ProductFamily.SHARE) && discounts.size() > 5, "one kind is a plain list: " + discounts.size());
        onFx(() -> {
            ((javafx.scene.control.ComboBox<View>) (Node) view(panel).lookup("#finder-view")).setValue(View.FALLS);
            return null;
        });
        await("the reason", () -> onFx(() -> labels(view(panel)).contains("Discount-Zertifikate verdienen nicht an fallenden Kursen.")));
        onFx(() -> {
            ((ButtonBase) view(panel).lookup(".empty-action")).fire();
            return null;
        });
        assertFalse(found(panel).isEmpty());
        assertEquals("Alle Arten im Vergleich", in(panel, view -> desk.services().find(FinderDesk.class).orElseThrow().kinds(FinderKind.CERTIFICATES, view.share()).label()));
    }

    @Test void somebodyElseOpensItFilledIn() throws Exception {
        LocalDate end = LocalDate.parse("2026-09-18");
        Instrument share = desk.instrument(SHARE);
        List<String> before = panels();
        onFx(() -> {
            desk.services().find(FinderDesk.class).orElseThrow().open(Request.usual(share, View.FALLS).of(ProductFamily.WARRANT).within(new Limits(end, null, null)));
            return null;
        });
        await("a new window", () -> panels().size() > before.size());
        String panel = panels().stream().filter(id -> !before.contains(id)).findFirst().orElseThrow();
        opened.add(panel);
        List<ProductRow> lines = found(panel);
        for (ProductRow row : lines) {
            if (!row.buyable()) continue;
            assertEquals(ProductFamily.WARRANT, row.family());
            assertTrue(row.product().answer().terms().valuationDate().isAfter(end), row.product().product().name());
            assertFalse(row.product().answer().terms().type().gainsWhenUnderlyingRises());
        }
        assertEquals("nach 18.09.26", onFx(() -> ((ButtonBase) view(panel).lookup("#finder-errand")).getText()));
        press(panel, "finder-errand");
        List<ProductRow> all = found(panel);
        assertTrue(all.stream().filter(ProductRow::buyable).anyMatch(row -> !row.product().answer().terms().valuationDate().isAfter(end)), "without the limit the nearer ones are back");
    }

    /** "Zeig es mir" in the school frames something in these windows; it has to be there. */
    @Test void theSchoolPointsAtWhatIsThere() throws Exception {
        List<String> missing = new ArrayList<>();
        for (PanelKind kind : List.of(PanelKind.WARRANTS, PanelKind.CERTIFICATES)) {
            found(open(kind, desk.instrument(SHARE)));
            String window = kind.name().toLowerCase(java.util.Locale.ROOT);
            String text = java.nio.file.Files.readString(Path.of("src/main/resources/school/howto/suchen.json"));
            var places = java.util.regex.Pattern.compile("\\{\\s*\"window\"\\s*:\\s*\"" + window + "\"\\s*,\\s*\"target\"\\s*:\\s*\"([^\"]+)\"").matcher(text);
            while (places.find()) {
                String target = places.group(1);
                demo.ui.fx.present.Stagehand.get().missing(window, target).ifPresent(why -> missing.add(window + ": " + target));
            }
        }
        assertEquals(List.of(), missing.stream().distinct().toList());
    }

    // ── Where a product goes ────────────────────────────────────

    @Test void aProductIsPractisedWatchedAndGivenAnAlarm() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        ProductRow best = found(panel).getFirst();
        String wkn = best.product().product().wkn();
        press(panel, "finder-watch");
        await("it is in the watchlist", () -> onFx(() -> desk.context().watchlists().all().stream().flatMap(list -> list.entries().stream()).anyMatch(entry -> wkn.equals(entry.wkn()))));

        press(panel, "finder-alarm");
        await("the strip for the alarm", () -> onFx(() -> javafx.stage.Window.getWindows().stream().filter(window -> window instanceof javafx.stage.PopupWindow && window.isShowing())
                .anyMatch(window -> labels(window.getScene().getRoot()).stream().anyMatch(label -> label.contains("Arvenix")))));
        onFx(() -> {
            List.copyOf(javafx.stage.Window.getWindows()).stream().filter(javafx.stage.PopupWindow.class::isInstance).forEach(javafx.stage.Window::hide);
            return null;
        });

        press(panel, "finder-practise");
        await("the ticket", () -> onFx(() -> labels(desk.stage().getScene().getRoot()).stream().anyMatch(label -> label.contains("Übungskonto"))));
        desk.shot("finder-practise.png");
    }

    private static List<String> panels() throws Exception {
        return onFx(() -> desk.stage().getScene().getRoot().lookupAll(".finder").stream().filter(ProductFinderView.class::isInstance).map(node -> node.getId().substring("finder-".length())).toList());
    }

    @Test void everyCriterionOfTheProviderIsStillThere() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        found(panel);
        toggleCriteria();
        await("the provider's form", () -> onFx(() -> view(panel) == null && desk.stage().getScene().getRoot().lookupAll("*").stream().anyMatch(DerivativeFinderView.class::isInstance)));
        toggleCriteria();
        assertFalse(found(panel).isEmpty(), "and back");
    }

    private static void toggleCriteria() throws Exception {
        await("the button", () -> onFx(() -> control("finder-all-criteria", ButtonBase.class).isPresent()));
        onFx(() -> {
            control("finder-all-criteria", ButtonBase.class).orElseThrow().fire();
            return null;
        });
    }

    static List<String> labels(Parent parent) {
        List<String> texts = new ArrayList<>();
        for (Node child : parent.getChildrenUnmodifiable()) {
            if (!child.isVisible()) continue;
            if (child instanceof javafx.scene.control.Labeled label && label.getText() != null && !label.getText().isBlank()) texts.add(label.getText());
            if (child instanceof Parent more) texts.addAll(labels(more));
        }
        return texts;
    }
}
