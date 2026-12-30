package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.watchlist.Personal;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishPrice;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.View;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.ui.TableColumns;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.stage.Screen;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A note and the price the user waits for are written right at their row, with the real mouse and real keys. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WatchNotesTest {
    private static final List<String> USUAL = List.of("Name", "Verlauf", "Kurs", "%");

    @TempDir Path home;
    private DemoDesk desk;
    private WatchStage watch;
    private List<WatchlistEntry> values;
    /** What each cost when somebody first asked: prices go on. */
    private final Map<Integer, BigDecimal> prices = new HashMap<>();

    @Test void whatTheUserWantsToRememberStandsInTheRow() throws Exception {
        try (DemoDesk opened = DemoDesk.open(home)) {
            desk = opened;
            values = desk.context().watchlists().all().getFirst().entries().stream().filter(entry -> entry.instrumentName().endsWith(" AG")).limit(5).toList();
            WatchlistSettings settings = WatchOrder.OWN.in(WatchlistSettings.defaults());
            try (WatchStage table = new WatchStage(desk, settings.withView(View.TABLE), 860, 520)) {
                watch = table;
                watch.put(values);
                await("the prices", () -> onFx(() -> watch.rows().stream().allMatch(row -> ((WatchRow) row.getItem()).value().last().isPresent())));
                writtenWithTheKeyboard();
                aClickIntoACellGoesOn();
                escapeForgets();
                aPriceNobodyCanRead();
                theBellIsAnAlarm();
                onPaper();
                whatIsDeletedComesBack();
                theColumnsAreTheUsersChoice();
            }
            try (WatchStage lines = new WatchStage(desk, settings.withView(View.LINES), 330, 520)) {
                watch = lines;
                watch.put(values);
                inTheNarrowList();
            }
        }
    }

    private void writtenWithTheKeyboard() throws Exception {
        assertEquals(USUAL, onFx(watch::titles), "what nobody has written takes no room");
        assertTrue(cannotSortByWish());
        watch.click(onFx(() -> watch.cell(name(0), QuoteColumn.NAME)));
        watch.press(KeyCode.F2);
        opened("note-text");
        assertEquals("", field("note-text").getText());
        Bounds row = onFx(() -> place(watch.row(name(0)))), slip = onFx(() -> place(slip()));
        assertEquals(row.getMaxY() + 2, slip.getMinY(), 1.5, "right below the row");
        assertTrue(slip.getMinX() >= row.getMinX() && slip.getMaxX() <= row.getMaxX(), slip + " within " + row);

        watch.type("zahlen abwarten");
        watch.press(KeyCode.SHIFT, KeyCode.ENTER);
        watch.type("dann kaufen");
        watch.press(KeyCode.TAB);
        assertTrue(onFx(() -> field("note-wish").isFocused()));
        watch.type(AlertText.price(lower(0)).replace(".", ""));
        assertEquals("10 % tiefer", onFx(() -> ((Label) WatchStage.popup("#note-way")).getText()));
        watch.press(KeyCode.ENTER);
        gone();
        await("both are kept", () -> own(0).wish() != null && own(0).note().equals("zahlen abwarten\ndann kaufen"));
        assertEquals(0, own(0).wish().price().compareTo(lower(0)));
        assertFalse(own(0).alarm(), "nobody asked for one");
        await("each has its column now", () -> onFx(watch::titles).equals(List.of("Name", "Verlauf", "Kurs", "%", "Wunschkurs", "Notiz")));
        await("and stands in its row", () -> said(0, QuoteColumn.NOTE).equals(List.of("zahlen abwarten dann kaufen"))
                && said(0, QuoteColumn.WISH).equals(List.of("−10 %", AlertText.price(lower(0)))));
        // It is the very note other windows show.
        assertEquals(List.of("zahlen abwarten\ndann kaufen"), desk.services().find(SecurityNotes.class).orElseThrow().of(Watched.key(values.get(0))).stream()
                .filter(SecurityNote::own).map(SecurityNote::text).toList());
        assertFalse(cannotSortByWish());
    }

    private void aClickIntoACellGoesOn() throws Exception {
        watch.click(onFx(() -> watch.cell(name(0), QuoteColumn.NOTE)));
        opened("note-text");
        assertEquals("zahlen abwarten\ndann kaufen", field("note-text").getText());
        watch.type(" oder nicht");
        // A click elsewhere is no reason to lose anything, and does what it is meant for.
        watch.click(onFx(() -> watch.cell(name(3), QuoteColumn.NAME)));
        gone();
        await("kept", () -> own(0).note().equals("zahlen abwarten\ndann kaufen oder nicht"));
        assertTrue(onFx(() -> watch.row(name(3)).isSelected()));
    }

    private void escapeForgets() throws Exception {
        Personal before = own(0);
        watch.click(onFx(() -> watch.cell(name(0), QuoteColumn.WISH)));
        opened("note-wish");
        assertEquals(AlertText.price(lower(0)), onFx(() -> field("note-wish").getSelectedText()), "the next digit takes its place");
        watch.type("1");
        watch.press(KeyCode.ESCAPE);
        gone();
        Thread.sleep(200);
        assertEquals(before, own(0));
    }

    private void aPriceNobodyCanRead() throws Exception {
        watch.click(onFx(() -> watch.cell(name(1), QuoteColumn.WISH)));
        opened("note-wish");
        watch.type("0");
        assertFalse(hinted(), "he may still be typing");
        watch.press(KeyCode.ENTER);
        await("it is said", this::hinted);
        assertEquals("Der Wunschkurs muss größer als null sein.", onFx(() -> ((Label) WatchStage.popup("#note-hint")).getText()));
        watch.type("x");
        watch.click(onFx(() -> field("note-text")));
        watch.type("trotzdem");
        watch.click(onFx(() -> watch.cell(name(3), QuoteColumn.NAME)));
        gone();
        await("the note is kept all the same", () -> own(1).note().equals("trotzdem"));
        assertNull(own(1).wish());
        assertEquals("Der Wunschkurs fehlt oder ist keine Zahl. Er bleibt, wie er war.", onFx(() -> ((WatchFooter) watch.window().node().lookup(".watch-footer")).text()));
    }

    private void theBellIsAnAlarm() throws Exception {
        assertEquals(List.of(), alarms());
        watch.click(onFx(() -> bell(0)));
        await("one click sets it", () -> alarms().size() == 1 && own(0).alarm());
        assertNull(onFx(WatchNotesTest::slip), "the bell is no way to the slip");
        assertTrue(alarms().getFirst().contains(AlertText.price(lower(0))), alarms().toString());
        await("the bell says so", () -> onFx(() -> bell(0).getAccessibleText()).startsWith("Alarm bei "));
        watch.click(onFx(() -> bell(0)));
        await("another one lifts it", () -> alarms().isEmpty() && !own(0).alarm());

        // Without a price the bell leads to where it is entered, and rings for it then.
        watch.click(onFx(() -> watch.cell(name(2), QuoteColumn.NOTE)));
        opened("note-text");
        watch.click(onFx(() -> WatchStage.popup("#note-alarm")));
        assertTrue(onFx(() -> field("note-wish").isFocused()));
        assertFalse(onFx(() -> ((ToggleButton) WatchStage.popup("#note-alarm")).isSelected()));
        watch.type(AlertText.price(lower(2)).replace(".", ""));
        assertTrue(onFx(() -> ((ToggleButton) WatchStage.popup("#note-alarm")).isSelected()));
        watch.click(onFx(() -> WatchStage.popup("#note-save")));
        gone();
        await("price and alarm", () -> own(2).alarm() && alarms().size() == 1);
    }

    private void onPaper() throws Exception {
        CsvTable table = onFx(() -> watch.window().exportTable(false));
        assertTrue(table.headers().containsAll(List.of("Wunschkurs", "Notiz")), table.headers().toString());
        List<String> first = table.rows().getFirst();
        assertEquals("zahlen abwarten\ndann kaufen oder nicht", first.get(table.headers().indexOf("Notiz")));
        assertEquals(0, new BigDecimal(first.get(table.headers().indexOf("Wunschkurs"))).compareTo(lower(0)));
    }

    private void whatIsDeletedComesBack() throws Exception {
        for (int value : new int[]{0, 1, 2}) {
            Personal before = own(value);
            watch.click(onFx(() -> watch.cell(name(value), QuoteColumn.NAME)));
            watch.press(KeyCode.F2);
            opened("note-text");
            watch.press(KeyCode.CONTROL, KeyCode.A);
            watch.press(KeyCode.DELETE);
            watch.press(KeyCode.TAB);
            watch.press(KeyCode.DELETE);
            watch.press(KeyCode.ENTER);
            gone();
            await("nothing is left", () -> own(value).equals(Personal.NOTHING));
            if (value != 2) continue;
            assertEquals(List.of(), alarms(), "nor its alarm");
            await("nor a column", () -> onFx(watch::titles).equals(USUAL));
            onFx(() -> {
                action("Wunschkurs gelöscht").fire();
                return null;
            });
            await("one click brings it back", () -> own(value).equals(before) && alarms().size() == 1);
            await("with its column", () -> onFx(watch::titles).equals(List.of("Name", "Verlauf", "Kurs", "%", "Wunschkurs")));
        }
    }

    /** Who does not want a column switches it off for good; who wants an empty one to write into has it. */
    private void theColumnsAreTheUsersChoice() throws Exception {
        columns("Notiz");
        await("empty, but there", () -> onFx(watch::titles).equals(List.of("Name", "Verlauf", "Kurs", "%", "Wunschkurs", "Notiz")));
        columns("Wunschkurs");
        await("written, but not wanted", () -> onFx(watch::titles).equals(List.of("Name", "Verlauf", "Kurs", "%", "Notiz")));
        write(3, new Personal("noch eine", null, false));
        write(4, new Personal("", wish(4), false));
        await("the rows know both", () -> onFx(() -> watch.rows().stream().filter(row -> ((WatchRow) row.getItem()).value().wish().isPresent()).count() == 2));
        assertEquals(List.of("Name", "Verlauf", "Kurs", "%", "Notiz"), onFx(watch::titles));
        columns("Notiz");
        await("that one off, too", () -> onFx(watch::titles).equals(USUAL));
        for (int value : new int[]{2, 3, 4}) write(value, Personal.NOTHING);
    }

    private void inTheNarrowList() throws Exception {
        int plain = onFx(() -> {
            for (int k = 0; k < values.size(); k++) if (((WatchRow) watch.row(name(k)).getItem()).value().hint().isEmpty()) return k;
            return -1;
        });
        assertTrue(plain >= 0, "one of the values has no hint");
        write(plain, new Personal("Erst nach den Zahlen", null, false));
        await("the note stands below the name", () -> onFx(() -> watch.row(name(plain)).lookup(".watch-note") instanceof Label note && note.isVisible()
                && note.getText().equals("Erst nach den Zahlen")));
        watch.click(onFx(() -> watch.row(name(plain)).lookup(".watch-note")));
        opened("note-text");
        assertTrue(onFx(() -> place(slip()).getMinY() >= place(watch.row(name(plain))).getMaxY()), "below the row");
        watch.press(KeyCode.ESCAPE);
        gone();

        // The way for everybody who does not know the key.
        watch.click(onFx(() -> watch.row(name(plain))), MouseButton.SECONDARY);
        await("the menu", () -> onFx(() -> menu() != null));
        onFx(() -> {
            MenuItem item = menu().getItems().stream().filter(each -> "Notiz und Wunschkurs …".equals(each.getText())).findFirst().orElseThrow();
            menu().hide();
            item.fire();
            return null;
        });
        opened("note-text");
        assertEquals("Erst nach den Zahlen", field("note-text").getText());
        watch.press(KeyCode.ESCAPE);
        gone();

        // At the lower edge of the screen there is no room below.
        onFx(() -> {
            watch.stage().setY(watch.stage().getY() + Screen.getPrimary().getVisualBounds().getMaxY() - place(watch.row(name(plain))).getMaxY() - 40);
            return null;
        });
        watch.press(KeyCode.F2);
        opened("note-text");
        assertTrue(onFx(() -> place(slip()).getMaxY() <= place(watch.row(name(plain))).getMinY()), "above the row");
        assertTrue(onFx(() -> place(slip()).getMinY() >= 0 && place(slip()).getMinY() > place(watch.row(name(plain))).getMinY() - 320), "and close to it");
        watch.press(KeyCode.ESCAPE);
        gone();
    }

    // ── What is there ──────────────────────────────────────────

    private String name(int value) {
        return values.get(value).instrumentName();
    }

    private Personal own(int value) {
        return WatchDesk.of(desk.context()).book().of(values.get(value));
    }

    private void write(int value, Personal own) {
        WatchDesk.of(desk.context()).book().write(Watched.of(values.get(value), null), own.note(), own.wish(), own.alarm());
    }

    private WishPrice wish(int value) throws Exception {
        return WatchDesk.of(desk.context()).book().wish(Watched.of(values.get(value), null), lower(value));
    }

    /** A price ten percent below the one of now. */
    private BigDecimal lower(int value) throws Exception {
        return last(value).multiply(new BigDecimal("0.9")).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal last(int value) throws Exception {
        if (!prices.containsKey(value)) prices.put(value, onFx(() -> ((WatchRow) watch.row(name(value)).getItem()).value().last().orElseThrow()));
        return prices.get(value);
    }

    /** The alarms on wish prices, in words. */
    private List<String> alarms() {
        return desk.services().find(AlertDesk.class).orElseThrow().all().stream().filter(alert -> alert.on() && alert.key().startsWith("wish:")).map(Alert::line).toList();
    }

    /** The words of a cell, from left to right. */
    private List<String> said(int value, QuoteColumn column) throws Exception {
        return onFx(() -> {
            Node cell = watch.cell(name(value), column);
            return cell == null ? List.<String>of() : cell.lookupAll(".label").stream().filter(Node::isVisible).map(node -> ((Labeled) node).getText())
                    .filter(text -> text != null && !text.isEmpty()).toList();
        });
    }

    private WishBell bell(int value) {
        return (WishBell) watch.cell(name(value), QuoteColumn.WISH).lookup(".wish-bell");
    }

    private static Bounds place(Node node) {
        return node.localToScreen(node.getLayoutBounds());
    }

    private static Node slip() {
        return WatchStage.popup(".note-slip");
    }

    private static TextInputControl field(String id) {
        return (TextInputControl) Objects.requireNonNull(WatchStage.popup("#" + id), id);
    }

    private boolean hinted() throws Exception {
        return onFx(() -> WatchStage.popup("#note-hint") != null);
    }

    private void opened(String focused) throws Exception {
        await("the slip with the keyboard in " + focused, () -> onFx(() -> slip() != null && field(focused).isFocused()));
        Thread.sleep(80);
    }

    private void gone() throws Exception {
        await("the slip has gone", () -> onFx(() -> slip() == null));
    }

    private static ContextMenu menu() {
        return Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).filter(ContextMenu::isShowing).findFirst().orElse(null);
    }

    /** The button on the card with this title. */
    private ButtonBase action(String title) {
        return desk.stage().getScene().getRoot().lookupAll(".notice-card").stream()
                .filter(card -> card.lookupAll(".label").stream().anyMatch(label -> title.equals(((Labeled) label).getText())))
                .map(card -> (ButtonBase) card.lookup(".notice-action")).findFirst().orElseThrow();
    }

    /** Ticks a column in the menu, or takes its tick away. */
    private void columns(String title) throws Exception {
        onFx(() -> {
            TableColumns columns = TableColumns.on((TreeTableView<?>) watch.window().node().lookup("#watchlist-entries"));
            CheckMenuItem item = columns.items().stream().filter(CheckMenuItem.class::isInstance).map(CheckMenuItem.class::cast)
                    .filter(each -> words(each).startsWith(title)).findFirst().orElseThrow();
            item.setSelected(!item.isSelected());
            item.fire();
            return null;
        });
    }

    private static String words(MenuItem item) {
        return item.getText() != null ? item.getText() : item.getGraphic() instanceof Labeled label ? label.getText() : "";
    }

    /** Whether the order by the wish price is greyed out. */
    private boolean cannotSortByWish() throws Exception {
        return onFx(() -> {
            MenuButton order = watch.window().node().lookupAll(".icon-choice").stream().map(MenuButton.class::cast)
                    .filter(each -> "Reihenfolge".equals(each.getAccessibleText())).findFirst().orElseThrow();
            order.show();
            boolean off = order.getItems().stream().filter(item -> "Nächster Wunschkurs".equals(item.getText())).findFirst().orElseThrow().isDisable();
            order.hide();
            return off;
        });
    }
}
