package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.application.watchlist.smart.SmartLists;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.stage.WindowEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The menus of a watchlist: of its rows, of its groups, and of the lists themselves. */
final class WatchMenus {
    /** What the menus need from their window. */
    interface Owner {
        Watchlist list();

        /** The list in the window when it fills itself, so that nobody can change it; else null. */
        SmartList automatic();

        List<WatchRow> marked();

        /** Whether the rows stand in the user's own order, so that moving one makes sense. */
        boolean ownOrder();

        void chart(WatchRow row);

        void order(WatchRow row);

        /** Let the user write down what he wants to remember about a value. */
        void note(WatchRow row);

        void remove();

        void foldAll(boolean folded);

        /** A group that gets members opens. */
        void open(String group);

        /** Whether the user can put something on this list. */
        boolean takes();

        /** Let the user type a value for this group. */
        void add(String group);

        /** The other lists of the user, for a value that is to go there. */
        List<Watchlist> others();

        /** Bring the list with this id into the window. */
        void show(String listId);

        /** Many values at once, from the clipboard or a file. */
        void paste();

        List<MenuItem> exports();
    }

    private final DesktopContext context;
    private final WatchEdits edits;
    private final SmartLists automatic;
    private final Stars stars;
    private final Owner owner;

    WatchMenus(DesktopContext context, WatchEdits edits, SmartLists automatic, Stars stars, Owner owner) {
        this.context = context;
        this.edits = edits;
        this.automatic = automatic;
        this.stars = stars;
        this.owner = owner;
    }

    static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }

    /** @param prompt stands in the empty field */
    static Optional<String> ask(String title, String prompt, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        Dialogs.decorate(dialog);
        dialog.setTitle(title);
        dialog.setGraphic(null);
        dialog.getEditor().setPromptText(prompt);
        dialog.getEditor().setPrefColumnCount(22);
        return dialog.showAndWait().map(String::trim).filter(value -> !value.isEmpty());
    }

    // ── Rows ───────────────────────────────────────────────────

    ContextMenu ofRows(Node at) {
        List<WatchRow> marked = owner.marked();
        boolean single = marked.size() == 1;
        Supplier<Optional<WatchRow>> one = () -> owner.marked().size() == 1 ? Optional.of(owner.marked().getFirst()) : Optional.empty();
        MenuItem chart = item("Im neuen Chart zeigen", () -> one.get().ifPresent(owner::chart));
        MenuItem order = item("Order vorbereiten", () -> one.get().ifPresent(owner::order));
        MenuItem note = item("Notiz und Wunschkurs …", () -> one.get().ifPresent(owner::note));
        // Only to be read here: the window itself listens to the key.
        note.setAccelerator(new KeyCodeCombination(KeyCode.F2));
        for (MenuItem each : List.of(chart, order, note)) each.setDisable(!single);
        ContextMenu menu = new ContextMenu(chart, order, note, InstrumentActions.place());
        Menu elsewhere = owner.automatic() == null ? moving(marked) : null;
        if (elsewhere != null) {
            menu.getItems().add(elsewhere);
            menu.getItems().addAll(changes(marked, () -> one.get()));
        }
        menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().addAll(owner.exports());
        InstrumentActions.attach(context.research(), menu, () -> one.get().map(row -> {
            InstrumentTransfer entry = WatchTransfers.of(row);
            return new InstrumentActions.Target(entry.instrument(), entry.listing(), null, PanelKind.WATCHLIST, at);
        }));
        if (elsewhere != null) menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> besideTheTicks(menu, elsewhere));
        return menu;
    }

    /** Whoever wants a value on another list looks where the lists with their ticks are. */
    private static void besideTheTicks(ContextMenu menu, MenuItem elsewhere) {
        MenuItem ticks = menu.getItems().stream().filter(item -> Stars.TICKS.equals(item.getId())).findFirst().orElse(null);
        if (ticks == null) return;
        List<MenuItem> items = new ArrayList<>(menu.getItems());
        items.remove(elsewhere);
        items.add(items.indexOf(ticks) + 1, elsewhere);
        menu.getItems().setAll(items);
    }

    /** One click takes the marked values to another list and off this one. */
    private Menu moving(List<WatchRow> marked) {
        Menu menu = new Menu("Verschieben nach");
        if (owner.list() != null && owner.list().index().isPresent()) {
            menu.setDisable(true);
            return MenuTips.tip(menu, "„" + owner.list().name() + "“ folgt dem Index und behält seine Werte. Über „Watchlist“ kommt ein Wert zusätzlich auf eine eigene Liste.");
        }
        List<ListingId> ids = marked.stream().map(WatchRow::listingId).toList();
        for (Watchlist other : owner.others()) {
            MenuItem item = item(other.name(), () -> edits.move(ids, other.id()));
            item.setMnemonicParsing(false);
            menu.getItems().add(item);
        }
        if (!menu.getItems().isEmpty()) menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().add(item("Neue Watchlist …", () -> create(id -> edits.move(ids, id))));
        return menu;
    }

    /** What can be done with entries of a list that belongs to the user. */
    private List<MenuItem> changes(List<WatchRow> marked, Supplier<Optional<WatchRow>> one) {
        boolean movable = marked.size() == 1 && owner.ownOrder();
        MenuItem up = item("Nach oben", () -> move(one.get(), -1));
        MenuItem down = item("Nach unten", () -> move(one.get(), 1));
        up.setDisable(!movable);
        down.setDisable(!movable);
        MenuItem remove = item(marked.size() < 2 ? "Entfernen" : marked.size() + " Einträge entfernen", owner::remove);
        return List.of(groups(marked), up, down, new SeparatorMenuItem(), remove);
    }

    private void move(Optional<WatchRow> row, int offset) {
        row.ifPresent(found -> edits.change(list -> list.moveWithinGroup(found.listingId(), offset)));
    }

    private Menu groups(List<WatchRow> marked) {
        Menu menu = new Menu("Gruppe zuweisen");
        List<ListingId> ids = marked.stream().map(WatchRow::listingId).toList();
        Watchlist list = owner.list();
        if (list != null) for (String group : list.groups()) menu.getItems().add(item(group, () -> regroup(ids, group)));
        if (!menu.getItems().isEmpty()) menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().add(item("Neue Gruppe …", () -> ask("Neue Gruppe", "Name der Gruppe", "").ifPresent(name -> regroup(ids, name))));
        MenuItem none = item(WatchRow.UNGROUPED, () -> regroup(ids, ""));
        none.setDisable(marked.stream().noneMatch(row -> row.entry().grouped()));
        menu.getItems().add(none);
        return menu;
    }

    private void regroup(List<ListingId> ids, String group) {
        if (ids.isEmpty()) return;
        if (!group.isBlank()) owner.open(group.trim());
        edits.change(list -> list.regroup(ids, group));
    }

    // ── Groups ─────────────────────────────────────────────────

    ContextMenu ofGroup(String group) {
        MenuItem fold = item("Alle Gruppen einklappen", () -> owner.foldAll(true)), unfold = item("Alle Gruppen ausklappen", () -> owner.foldAll(false));
        if (owner.automatic() != null) return new ContextMenu(fold, unfold);
        MenuItem add = item("Wert hinzufügen …", () -> owner.add(group));
        add.setDisable(!owner.takes() || WatchSection.URGENT.equals(group));
        boolean named = !group.isEmpty() && !WatchSection.URGENT.equals(group);
        MenuItem rename = item("Gruppe umbenennen …", () -> ask("Gruppe umbenennen", "Name der Gruppe", group)
                .ifPresent(name -> edits.change(list -> list.renameGroup(group, name))));
        MenuItem up = item("Gruppe nach oben", () -> edits.change(list -> list.moveGroup(group, -1)));
        MenuItem down = item("Gruppe nach unten", () -> edits.change(list -> list.moveGroup(group, 1)));
        MenuItem dissolve = item("Gruppe auflösen", () -> edits.change(list -> list.renameGroup(group, "")));
        for (MenuItem item : List.of(rename, up, down, dissolve)) item.setDisable(!named);
        return new ContextMenu(add, new SeparatorMenuItem(), rename, up, down, dissolve, new SeparatorMenuItem(), fold, unfold);
    }

    // ── Lists ──────────────────────────────────────────────────

    /** What can be done with lists; the entries about index lists follow once they are read. */
    List<MenuItem> ofLists() {
        List<MenuItem> items = new ArrayList<>(List.of(item("Neue Watchlist …", () -> create(owner::show)),
                MenuTips.tip(item("Werte einfügen …", owner::paste), "Mehrere auf einmal: eine kopierte Liste mit Namen, WKN oder ISIN, oder eine CSV-Datei")));
        SmartList filled = owner.automatic();
        if (filled == null) {
            MenuItem rename = item("Umbenennen …", () -> ask("Watchlist umbenennen", "Name der Watchlist", owner.list().name()).ifPresent(edits::rename));
            MenuItem delete = item("Löschen", edits::delete);
            rename.setDisable(owner.list() == null);
            delete.setDisable(owner.list() == null);
            items.addAll(List.of(rename, standard(), delete));
        } else {
            items.addAll(List.of(standard(), item("„" + filled.name() + "“ ausblenden", () -> see(filled, false))));
        }
        if (!automatic.all().isEmpty()) items.addAll(List.of(new SeparatorMenuItem(), ofAutomaticLists()));
        return items;
    }

    /** The list every star of the program means; there is one at most, and naming it takes that away from another one. */
    private MenuItem standard() {
        Watchlist list = owner.list();
        String now = stars.lists().standard().map(Watchlist::id).orElse(null);
        if (list != null && list.id().equals(now)) {
            return MenuTips.tip(item("Nicht mehr Standard", () -> name(null)), "Der Stern richtet sich dann wieder nach den Listen, die gerade offen sind.");
        }
        MenuItem item = item("Als Standard festlegen", () -> name(list.id()));
        String not = list == null ? "Es ist keine Watchlist gewählt."
                : owner.automatic() != null ? "„" + list.name() + "“ füllt sich selbst. Standard kann nur eine eigene Liste sein."
                : list.index().isPresent() ? "„" + list.name() + "“ folgt dem Index. Standard kann nur eine eigene Liste sein." : null;
        item.setDisable(not != null);
        return MenuTips.tip(item, not != null ? not : "Jeder Stern im Programm legt einen Wert dann auf diese Liste, auch wenn sie nirgends offen ist.");
    }

    private void name(String list) {
        context.worker().execute(() -> stars.lists().standard(list));
    }

    /** Which of the lists that fill themselves are offered; a tick for each. */
    private Menu ofAutomaticLists() {
        Menu menu = new Menu("Automatische Listen");
        for (SmartList each : automatic.all()) {
            CheckMenuItem item = new CheckMenuItem(each.name());
            item.setSelected(automatic.visible(each.id()));
            item.setOnAction(event -> see(each, item.isSelected()));
            menu.getItems().add(item);
        }
        return menu;
    }

    private void see(SmartList list, boolean visible) {
        context.worker().execute(() -> automatic.show(list.id(), visible));
    }

    void create(Consumer<String> created) {
        ask("Neue Watchlist", "Name der Watchlist", "").ifPresent(name -> edits.create(name, created));
    }
}
