package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.informer.FinderDefaults;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The whole list in the running program: the provider's own form, whose list is there without anybody asking for it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CriteriaWindowTest extends FinderProgram {
    private Runnable back;

    /** Every test begins as on the first day; what one of them sets does not concern the next. */
    @BeforeEach void afresh() throws Exception {
        back = onFx(() -> shared().rehearse(true));
    }

    @AfterEach void backToTheUsersOwn() throws Exception {
        onFx(() -> {
            back.run();
            return null;
        });
    }

    private static FinderDesk shared() {
        return desk.services().find(FinderDesk.class).orElseThrow();
    }

    // ── The user ────────────────────────────────────────────────

    private String openEverything(PanelKind kind, String share) throws Exception {
        onFx(() -> {
            shared().criteria(kind == PanelKind.WARRANTS ? FinderKind.WARRANTS : FinderKind.CERTIFICATES, true);
            return null;
        });
        return open(kind, desk.instrument(share));
    }

    private static CriteriaView criteria() {
        return (CriteriaView) desk.stage().getScene().getRoot().lookupAll(".criteria").stream().filter(CriteriaView.class::isInstance).findFirst().orElse(null);
    }

    private static <T> T now(Function<CriteriaView, T> question) throws Exception {
        return onFx(() -> question.apply(criteria()));
    }

    private static boolean such(Predicate<CriteriaView> question) throws Exception {
        return onFx(() -> question.test(criteria()));
    }

    /** Waits until nothing is under way any more, and gives the list. */
    private static List<DerivativeHit> hits() throws Exception {
        await("the list is there", () -> onFx(() -> criteria() != null && !criteria().isBusy() && criteria().shown() != null));
        return now(view -> view.shown().hits());
    }

    private static Node field(String name) {
        return criteria().form().lookupAll("*").stream().filter(node -> name.equals(node.getAccessibleText())).findFirst().orElseThrow(() -> new AssertionError(name));
    }

    private static void write(String field, String text) throws Exception {
        onFx(() -> {
            TextField target = (TextField) field(field);
            target.requestFocus();
            target.setText(text);
            target.fireEvent(new javafx.event.ActionEvent());
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static void choose(String field, String entry) throws Exception {
        onFx(() -> {
            ComboBox<Object> box = (ComboBox<Object>) field(field);
            box.setValue(box.getItems().stream().filter(item -> item.toString().startsWith(entry)).findFirst().orElseThrow(() -> new AssertionError(entry + " in " + box.getItems())));
            return null;
        });
    }

    private static void pressIn(String button) throws Exception {
        onFx(() -> {
            ((ButtonBase) criteria().lookup("#" + button)).fire();
            return null;
        });
    }

    /** What stands in the field: the chosen entry or the text. */
    private static String set(String field) throws Exception {
        return onFx(() -> field(field) instanceof ComboBox<?> box ? String.valueOf(box.getValue()) : ((TextField) field(field)).getText());
    }

    private static String sent(String name) throws Exception {
        return now(view -> view.shown().query().values().getOrDefault(name, ""));
    }

    private static List<Double> numbers(String column) throws Exception {
        return hits().stream().map(hit -> hit.amount(column).orElseThrow().doubleValue()).toList();
    }

    // ── What he sees ────────────────────────────────────────────

    @Test void theListIsThereByItselfAndFollowsEveryChange() throws Exception {
        openEverything(PanelKind.WARRANTS, "DEMO-QNDL");
        List<DerivativeHit> all = hits();
        assertFalse(all.isEmpty(), "nothing had to be pressed");
        assertTrue(now(CriteriaView::stateText).matches("[\\d.]+ Treffer · \\d\\d:\\d\\d"), now(CriteriaView::stateText));
        desk.shot("criteria-warrants.png");

        choose("Vorauswahl", "Put");
        await("only puts", () -> now(view -> view.shown() != null && view.shown().query().values().getOrDefault("PRESELECTION", "").equals("PUT")));
        assertFalse(hits().isEmpty() || hits().equals(all));
        assertTrue(onFx(() -> criteria().lookup("#criteria-reset").isVisible()));

        pressIn("criteria-reset");
        await("everything again", () -> now(view -> view.shown() != null && view.shown().hits().equals(all)));
        assertFalse(onFx(() -> criteria().lookup("#criteria-reset").isVisible()));
    }

    @Test void aFieldCountsAsSoonAsItIsReadAndSaysWhyItIsNot() throws Exception {
        openEverything(PanelKind.WARRANTS, "DEMO-NBSC");
        double middle = numbers("Basispreis").getFirst();
        write("Basispreis", String.valueOf(middle).replace('.', ','));
        write("Basispreis bis", String.valueOf(middle * 1.1).replace('.', ','));
        await("only these strikes", () -> now(view -> view.shown() != null && view.shown().query().values().containsKey("STRIKE_ABS_TO") && !view.isBusy()));
        assertTrue(numbers("Basispreis").stream().allMatch(strike -> strike >= middle - 0.01 && strike <= middle * 1.1 + 0.01), numbers("Basispreis").toString());

        write("Basispreis", "viel");
        assertTrue(onFx(() -> field("Basispreis").getStyleClass().contains("refused")), "what cannot be read is marked");
        await("and not looked for", () -> now(view -> !view.isBusy() && !view.shown().query().values().containsKey("STRIKE_ABS_FROM")));
        write("Basispreis", "");
        assertFalse(onFx(() -> field("Basispreis").getStyleClass().contains("refused")));

        // A day of one's own is said in words as well, and the choice beside it steps back for it.
        write("Fällig", "6 Monate");
        assertEquals("02.09.2026", set("Fällig"));
        await("only later ones", () -> now(view -> !view.isBusy() && view.shown().query().values().getOrDefault("DATE_TIME_MATURITY_FROM_CAL", "").equals("02.09.2026")));
        assertEquals("Range_CHOOSE_DATE", sent("DATE_TIME_MATURITY_FROM"));
        assertTrue(hits().stream().noneMatch(hit -> hit.cell("Fälligkeit").endsWith(".06.2026")), "nothing ends before");
        choose("Restlaufzeit", "3 Monate");
        assertEquals("", set("Fällig"), "one of the two counts");
    }

    @Test void whoComesBackSeesTheListAtOnceAndOnlyWhereHeStaysSomethingIsAsked() throws Exception {
        openEverything(PanelKind.WARRANTS, SHARE);
        List<DerivativeHit> first = hits();
        String state = now(CriteriaView::stateText);
        List<Instrument> watched = new ArrayList<>();
        for (String id : List.of("DEMO-DTMR", "DEMO-KSTN", "DEMO-CYGR")) watched.add(desk.instrument(id));
        Instrument one = desk.instrument(SHARE);
        // As fast as the arrow keys go; in one turn, so that a busy machine makes no stop of its own on the way.
        onFx(() -> {
            watched.forEach(criteria()::follow);
            return null;
        });
        await("the last one", () -> now(view -> view.shown() != null && !view.isBusy() && view.shown().query().values().get("UNDERLYING_NAME_SEARCH").equals(watched.getLast().name())));
        List<Boolean> asked = onFx(() -> watched.stream().map(share -> shared().named(FinderKind.WARRANTS, share) != null).toList());
        assertEquals(List.of(false, false, true), asked, "nobody asked about a share he only passed");

        List<DerivativeHit> back = now(view -> {
            view.follow(one);
            return view.shown() == null ? List.<DerivativeHit>of() : view.shown().hits();
        });
        assertEquals(first, back, "the list is there with the click");
        assertEquals(state, now(CriteriaView::stateText), "with the time of its prices");
        assertFalse(such(CriteriaView::isBusy), "and nobody is asked");
    }

    @Test void everyTypeOfCertificateHasItsOwnFieldsAndKeepsWhatWasSet() throws Exception {
        String panel = openEverything(PanelKind.CERTIFICATES, "DEMO-HLVX");
        hits();
        assertEquals("Hebel (Knock-Out)", set("Art"));
        write("Knock-Out bis", "100000");
        choose("Art", "Discount");
        await("another form", () -> now(view -> view.shown() != null && !view.isBusy() && view.shown().query().productType().equals("DISCOUNT")));
        assertTrue(onFx(() -> criteria().form().lookupAll("*").stream().anyMatch(node -> "Cap".equals(node.getAccessibleText()))));
        assertFalse(hits().isEmpty());
        desk.shot("criteria-discount.png");
        choose("Art", "Hebel");
        await("the first form", () -> now(view -> view.shown() != null && !view.isBusy() && view.shown().query().productType().equals("HEBEL")));
        assertEquals("100000", set("Knock-Out bis"), "what was set there is set again");

        // The next window begins where this one stood.
        desk.run(new WorkspaceCommand.ClosePanel(panel));
        openEverything(PanelKind.CERTIFICATES, "DEMO-HLVX");
        hits();
        assertEquals("100000", set("Knock-Out bis"));
        pressIn("criteria-reset");
    }

    @Test void whatIsKeptAsStandardIsWhereASearchBegins() throws Exception {
        String panel = openEverything(PanelKind.WARRANTS, "DEMO-CYGR");
        hits();
        choose("Vorauswahl", "Call");
        choose("Restlaufzeit", "3 Monate");
        try {
            fromTheMenu("Kriterien als Standard merken");
            assertEquals("Optionsscheine: Call · ab 3 Monate", FinderDefaults.get().line("WARRANTS/"), "in the words of the settings");
            choose("Vorauswahl", "Put");
            pressIn("criteria-reset");
            assertEquals("Call", set("Vorauswahl"), "this is what is gone back to");

            desk.run(new WorkspaceCommand.ClosePanel(panel));
            Runnable tomorrow = onFx(() -> shared().rehearse(true));
            openEverything(PanelKind.WARRANTS, "DEMO-HLVX");
            hits();
            assertEquals("Call", set("Vorauswahl"), "where nothing was said about a share it begins with the standard");
            assertEquals("CALL", sent("PRESELECTION"));

            fromTheMenu("Standard vergessen");
            pressIn("criteria-reset");
            assertTrue("alle".equalsIgnoreCase(set("Vorauswahl")), set("Vorauswahl"));
            assertTrue(FinderDefaults.get().all().isEmpty());
            onFx(() -> {
                tomorrow.run();
                return null;
            });
        } finally {
            FinderDefaults.get().clearAll();
        }
    }

    private static void fromTheMenu(String entry) throws Exception {
        onFx(() -> {
            criteria().options().stream().filter(item -> entry.equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    @Test void theIssuerIsSaidOnceForAllSearches() throws Exception {
        String panel = openEverything(PanelKind.WARRANTS, "DEMO-STLK");
        hits();
        choose("Emittent", "Musterbank");
        await("only his", () -> now(view -> view.shown() != null && !view.isBusy() && !view.shown().query().values().getOrDefault("ID_GROUP_ISSUER", "").isEmpty()));
        assertTrue(hits().stream().allMatch(hit -> hit.cell("Emittent").equals("Musterbank")));
        assertEquals("Musterbank", onFx(() -> shared().issuer()));
        assertTrue(onFx(() -> !criteria().lookup("#criteria-reset").isVisible()), "whose products he buys is no criterion to reset");
        desk.run(new WorkspaceCommand.ClosePanel(panel));
        openEverything(PanelKind.CERTIFICATES, "DEMO-STLK");
        await("his in the other window too", () -> now(view -> view != null && view.shown() != null && !view.isBusy() && view.shown().query().kind() == FinderKind.CERTIFICATES));
        assertEquals("Musterbank", set("Emittent"));
    }

    @Test void theProviderSortsAndTurnsThePage() throws Exception {
        openEverything(PanelKind.WARRANTS, "DEMO-TLBK");
        List<DerivativeHit> first = hits();
        onFx(() -> {
            var table = criteria().hits().table();
            var omega = table.getColumns().stream().filter(column -> column.getText().equals("Omega")).findFirst().orElseThrow();
            omega.setSortType(javafx.scene.control.TableColumn.SortType.DESCENDING);
            table.getSortOrder().setAll(List.of(omega));
            return null;
        });
        await("in this order", () -> now(view -> view.shown() != null && !view.isBusy() && view.shown().query().sort().endsWith(":DESCENDING")));
        List<Double> sorted = numbers("Omega");
        assertEquals(sorted.stream().sorted(java.util.Comparator.reverseOrder()).toList(), sorted);
        assertNotEquals(first, hits());
        assertEquals(List.of("Omega"), onFx(() -> criteria().hits().table().getSortOrder().stream().map(javafx.scene.control.TableColumnBase::getText).toList()), "the arrow stays");

        pressIn("criteria-next");
        await("the second page", () -> now(view -> view.shown() != null && !view.isBusy() && view.shown().page() == 2));
        assertTrue(numbers("Omega").getFirst() <= sorted.getLast(), "goes on in the same order");
        pressIn("criteria-previous");
        assertTrue(such(view -> view.shown().page() == 1), "back is there at once");
    }

    @Test void theCriteriaCanBeFoldedAwayAndTheLineSaysWhatIsSet() throws Exception {
        openEverything(PanelKind.WARRANTS, "DEMO-SCTA");
        hits();
        choose("Vorauswahl", "Call");
        pressIn("criteria-more");
        write("Spread", "2");
        await("both", () -> now(view -> !view.isBusy() && view.shown().query().values().getOrDefault("SPREAD_ASK_PCT_VALUE", "").equals("2")));
        double open = onFx(() -> criteria().hits().getHeight());
        pressIn("criteria-fold");
        await("folded", () -> onFx(() -> criteria().hits().getHeight() > open));
        assertEquals("Call · Spread < 2 %", onFx(() -> ((javafx.scene.control.Label) criteria().lookup("#criteria-says")).getText()));
        assertFalse(onFx(() -> criteria().lookup("#criteria-more").isVisible()));
        desk.shot("criteria-folded.png");
        // A click on the line opens them again.
        onFx(() -> {
            mouse(criteria().lookup("#criteria-says"), javafx.scene.input.MouseEvent.MOUSE_CLICKED, new javafx.geometry.Point2D(5, 5));
            return null;
        });
        await("open", () -> onFx(() -> criteria().hits().getHeight() <= open));
        pressIn("criteria-more");
        pressIn("criteria-reset");
    }

    @Test void aHitGoesOnIntoTheChartAndIntoAnOrderThatNobodySends() throws Exception {
        openEverything(PanelKind.WARRANTS, "DEMO-PXMR");
        DerivativeHit hit = hits().getFirst();
        ContextMenu menu = onFx(() -> {
            criteria().hits().table().getSelectionModel().clearAndSelect(0);
            ContextMenu rows = criteria().hits().table().getContextMenu();
            rows.show(criteria().hits().table(), 300, 300);
            return rows;
        });
        List<String> entries = onFx(() -> menu.getItems().stream().map(javafx.scene.control.MenuItem::getText).filter(java.util.Objects::nonNull).toList());
        assertTrue(entries.containsAll(List.of("Kaufen …", "Chart öffnen", "Vergleichen", "In den Handelsplan", "Seite bei comdirect öffnen")), entries.toString());
        onFx(() -> {
            menu.getItems().stream().filter(item -> "Kaufen …".equals(item.getText())).findFirst().orElseThrow().fire();
            menu.hide();
            return null;
        });
        await("the order window", () -> onFx(() -> labels(desk.stage().getScene().getRoot()).stream().anyMatch(label -> label.contains(hit.wkn()))));
        desk.shot("criteria-order.png");
    }

    // ── Every product can be found (ticket 631) ─────────────────

    @Test void aNewWindowBeginsWithTheWholeListAndKeepsTheViewTheUserTurnsTo() throws Exception {
        back.run();
        try {
            onFx(() -> {
                assertFalse(shared().rehearsed());
                return null;
            });
            suggestions(false);
            String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
            assertFalse(hits().isEmpty(), "every warrant on the share, whatever is expected of it");
            // Whoever shows how the suggestions work finds them in front, and the user's own view is back afterwards.
            Runnable lesson = onFx(() -> shared().rehearse(false));
            await("the suggestions", () -> onFx(() -> view(panel) != null && criteria() == null));
            onFx(() -> {
                lesson.run();
                return null;
            });
            await("the list", () -> onFx(() -> criteria() != null && view(panel) == null));
        } finally {
            suggestions(true);
            back = onFx(() -> shared().rehearse(true));
        }
    }

    /** A call of an issuer that runs for almost two years: no expectation of some weeks ever leads to it. */
    private static DerivativeHit longRunning(Instrument share) throws Exception {
        FittingProducts products = onFx(() -> shared().products());
        for (char quarter : "FEDCBA98".toCharArray()) for (char level : "GHJKLM".toCharArray()) {
            for (String issuer : List.of("MO", "MI")) for (char letter : "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray()) {
                var found = products.numbered(com.aresstack.aitrader.domain.trading.InstrumentRef.ofWkn(issuer + letter + "C" + level + quarter, ""));
                if (found.hit() != null && found.underlying() != null && found.underlying().wkn().equals(share.wkn())) return found.hit();
            }
        }
        throw new AssertionError("no such call");
    }

    @Test void aProductIsFoundByItsNumberWhateverElseIsSet() throws Exception {
        Instrument share = desk.instrument("DEMO-ARVX");
        DerivativeHit wanted = longRunning(share);
        openEverything(PanelKind.WARRANTS, "DEMO-ARVX");
        List<DerivativeHit> all = hits();
        choose("Vorauswahl", "Put");
        await("only puts", () -> now(view -> view.shown() != null && !view.isBusy() && view.shown().query().values().getOrDefault("PRESELECTION", "").equals("PUT")));

        write("WKN, ISIN", wanted.wkn().toLowerCase(java.util.Locale.ROOT));
        await("the call", () -> now(view -> !view.isBusy() && view.shown() != null && view.shown().hits().size() == 1));
        assertEquals(wanted.isin(), hits().getFirst().isin());
        assertEquals(wanted.wkn(), set("WKN, ISIN"));
        assertTrue(onFx(() -> field("Vorauswahl").getStyleClass().contains("aside")), "what does not count now steps back");
        assertEquals(wanted, onFx(() -> criteria().hits().selected().orElseThrow()), "it can be opened and bought at once");
        desk.shot("criteria-number.png");

        write("WKN, ISIN", "abc");
        assertTrue(onFx(() -> field("WKN, ISIN").getStyleClass().contains("refused")));
        write("WKN, ISIN", "ZZZZZZ");
        await("nothing", () -> now(view -> !view.isBusy() && labels(view).stream().anyMatch(text -> text.contains("„ZZZZZZ“ wurde nicht gefunden"))));
        write("WKN, ISIN", "");
        await("the puts again", () -> now(view -> !view.isBusy() && view.shown() != null && view.shown().hits().size() > 1));
        assertEquals("PUT", sent("PRESELECTION"));
        pressIn("criteria-reset");
        await("everything", () -> now(view -> view.shown() != null && !view.isBusy() && view.shown().hits().equals(all)));
    }

    @Test void aStrikeBelongsToOneShareAndIsBackWithIt() throws Exception {
        openEverything(PanelKind.WARRANTS, "DEMO-LMOD");
        hits();
        write("Basispreis", "100000");
        await("nothing that dear", () -> now(view -> !view.isBusy() && view.shown() != null && view.shown().hits().isEmpty()));
        assertTrue(such(view -> labels(view).stream().anyMatch(text -> text.contains("Basispreis ab 100000"))), "it says what limits the list: " + now(FinderProgram::labels));
        desk.shot("criteria-nothing.png");

        Instrument first = desk.instrument("DEMO-LMOD"), other = desk.instrument("DEMO-VTRY");
        now(view -> {
            view.follow(other);
            return null;
        });
        await("the other share", () -> now(view -> !view.isBusy() && view.shown() != null && view.shown().query().values().get("UNDERLYING_NAME_SEARCH").equals(other.name())));
        assertEquals("", set("Basispreis"));
        assertFalse(hits().isEmpty());
        now(view -> {
            view.follow(first);
            return null;
        });
        assertEquals("100000", set("Basispreis"));
        await("still nothing", () -> now(view -> !view.isBusy() && view.shown() != null && view.shown().hits().isEmpty()));
        onFx(() -> {
            criteria().lookupAll(".button").stream().map(ButtonBase.class::cast).filter(button -> "Zurücksetzen".equals(button.getText())).findFirst().orElseThrow().fire();
            return null;
        });
        await("everything", () -> now(view -> !view.isBusy() && view.shown() != null && !view.shown().hits().isEmpty()));
        assertEquals("", set("Basispreis"));
    }
}
