package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The menus of a watchlist: of its rows, of its groups, and of the lists themselves. */
final class WatchMenus {
    /** What the menus need from their window. */
    interface Owner {
        Watchlist list();

        List<WatchRow> marked();

        /** Whether the rows stand in the user's own order, so that moving one makes sense. */
        boolean ownOrder();

        void chart(WatchRow row);

        void order(WatchRow row);

        void remove();

        void foldAll(boolean folded);

        /** A group that gets members opens. */
        void open(String group);

        /** Bring the list with this id into the window. */
        void show(String listId);

        List<MenuItem> exports();
    }

    private final DesktopContext context;
    private final WatchEdits edits;
    private final Owner owner;

    WatchMenus(DesktopContext context, WatchEdits edits, Owner owner) {
        this.context = context;
        this.edits = edits;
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
        MenuItem up = item("Nach oben", () -> move(one.get(), -1));
        MenuItem down = item("Nach unten", () -> move(one.get(), 1));
        chart.setDisable(!single);
        order.setDisable(!single);
        up.setDisable(!single || !owner.ownOrder());
        down.setDisable(!single || !owner.ownOrder());
        MenuItem remove = item(marked.size() < 2 ? "Entfernen" : marked.size() + " Einträge entfernen", owner::remove);
        ContextMenu menu = new ContextMenu(chart, order, new SeparatorMenuItem(), groups(marked), up, down, new SeparatorMenuItem(), remove, new SeparatorMenuItem());
        menu.getItems().addAll(owner.exports());
        InstrumentActions.attach(context.research(), menu, () -> one.get().map(row -> {
            InstrumentTransfer entry = WatchTransfers.of(row);
            return new InstrumentActions.Target(entry.instrument(), entry.listing(), null, PanelKind.WATCHLIST, at);
        }));
        return menu;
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
        boolean named = !group.isEmpty() && !WatchSection.URGENT.equals(group);
        MenuItem rename = item("Gruppe umbenennen …", () -> ask("Gruppe umbenennen", "Name der Gruppe", group)
                .ifPresent(name -> edits.change(list -> list.renameGroup(group, name))));
        MenuItem up = item("Gruppe nach oben", () -> edits.change(list -> list.moveGroup(group, -1)));
        MenuItem down = item("Gruppe nach unten", () -> edits.change(list -> list.moveGroup(group, 1)));
        MenuItem dissolve = item("Gruppe auflösen", () -> edits.change(list -> list.renameGroup(group, "")));
        for (MenuItem item : List.of(rename, up, down, dissolve)) item.setDisable(!named);
        return new ContextMenu(rename, up, down, dissolve, new SeparatorMenuItem(),
                item("Alle Gruppen einklappen", () -> owner.foldAll(true)), item("Alle Gruppen ausklappen", () -> owner.foldAll(false)));
    }

    // ── Lists ──────────────────────────────────────────────────

    /** What can be done with lists; the entries about index lists follow once they are read. */
    List<MenuItem> ofLists() {
        Watchlist list = owner.list();
        MenuItem rename = item("Umbenennen …", () -> ask("Watchlist umbenennen", "Name der Watchlist", owner.list().name()).ifPresent(edits::rename));
        MenuItem delete = item("Löschen", () -> edits.delete(owner::show));
        rename.setDisable(list == null);
        delete.setDisable(list == null);
        return List.of(item("Neue Watchlist …", () -> create(owner::show)), rename, delete);
    }

    void create(Consumer<String> created) {
        ask("Neue Watchlist", "Name der Watchlist", "").ifPresent(name -> edits.create(name, created));
    }
}
