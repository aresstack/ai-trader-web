package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.StarLists;
import com.aresstack.aitrader.application.watchlist.StarLists.Standing;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.WatchlistPlace;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The way of a security onto the lists of the user and off them again: one for the star of a window, the stars in rows and every
 * menu that offers the watchlist. {@link StarLists} says which lists are meant.
 *
 * <p>Where one list is meant, a click puts the security on it or takes it off. Where several are, a menu opens below the star with
 * a tick for each list; it stays open, so that several can be ticked. A right click opens that menu always. Whatever is done goes
 * through the workspace, which offers the way back. There is one for the whole program; it lives on the FX thread.
 */
public final class Stars {
    /** The menu with the ticks among other entries, so that a window can put something of its own beside it. */
    static final String TICKS = "watchlist-ticks";
    private static final String STYLE = "watch-ticks";
    private static final double PICTURE = 12;

    private final DesktopContext context;
    /** Null in a program without watchlists. */
    private final StarLists lists;
    private final BrokerEntries broker;

    Stars(DesktopContext context, StarLists.Store standard) {
        this.context = context;
        lists = context.watchlists() == null ? null : new StarLists(context.watchlists(), standard);
        broker = new BrokerEntries(context);
    }

    /** The ones of this program; without the feature they remember no standard list beyond its end. */
    public static Stars of(DesktopContext context) {
        return context.research().find(Stars.class).orElseGet(() -> {
            Stars stars = new Stars(context, StarLists.Store.inMemory());
            context.research().provide(Stars.class, stars);
            return stars;
        });
    }

    public boolean available() {
        return lists != null;
    }

    /** Which lists a star speaks of; only where they are {@link #available}. */
    StarLists lists() {
        return lists;
    }

    /** Told on the FX thread when a star may look different. */
    public Subscription onChange(Runnable listener) {
        return lists == null ? () -> { } : lists.onChange(() -> Platform.runLater(listener));
    }

    /** What the star of a security says. */
    public Standing standing(InstrumentTransfer value) {
        return lists.of(value.instrumentId(), value.resolved() ? value.instrument().isin() : value.instrumentId());
    }

    // ── What a click does ──────────────────────────────────────

    /** A click on a star: onto the one list that is meant, or off it; the lists to choose from where several are. */
    public void click(Node star, FxWorkspace workspace, InstrumentTransfer value) {
        if (lists == null) return;
        Standing standing = standing(value);
        if (standing.counted().size() > 1) open(star, workspace, value);
        else put(workspace, standing.only().map(Watchlist::id).orElse(null), value, standing.look() == StarLists.Look.EMPTY, null);
    }

    /** Onto a list without ever taking the security off one, e.g. by a key. */
    public void add(Node at, FxWorkspace workspace, InstrumentTransfer value) {
        if (lists == null) return;
        Standing standing = standing(value);
        if (standing.counted().size() > 1) open(at, workspace, value);
        else if (standing.look() == StarLists.Look.FULL) workspace.reportFailure("„" + value.label() + "“ steht schon auf „" + standing.counted().getFirst().name() + "“.");
        else put(workspace, standing.only().map(Watchlist::id).orElse(null), value, true, null);
    }

    /** All lists of the user below a star, each with its tick. */
    public void open(Node star, FxWorkspace workspace, InstrumentTransfer value) {
        if (lists == null || star.getScene() == null) return;
        Ticks ticks = new Ticks(workspace, value);
        ContextMenu menu = new ContextMenu(ticks.items().toArray(MenuItem[]::new));
        menu.getStyleClass().add(STYLE);
        menu.setOnShown(event -> ticks.follow());
        // The keys begin at the first list, not at the first entry that is no tick.
        menu.focusedProperty().addListener((observable, before, focused) -> {
            if (focused) Platform.runLater(() -> {
                Node first = menu.getItems().getFirst().getStyleableNode();
                if (first != null) first.requestFocus();
            });
        });
        menu.setOnHidden(event -> ticks.rest());
        menu.show(star, Side.BOTTOM, 0, 2);
    }

    /** For a right-click menu: one entry where the user has one list, else a menu with a tick for each. */
    public MenuItem entry(FxWorkspace workspace, InstrumentTransfer value) {
        Standing standing = lists == null ? null : standing(value);
        if (standing == null || standing.counted().size() + standing.others().size() <= 1) {
            MenuItem item = new MenuItem(standing == null ? "Zur Watchlist hinzufügen" : standing.action());
            item.setDisable(standing == null);
            item.setMnemonicParsing(false);
            if (standing != null) item.setOnAction(event -> put(workspace, standing.only().map(Watchlist::id).orElse(null), value, standing.look() == StarLists.Look.EMPTY, null));
            item.setId(TICKS);
            return item;
        }
        Ticks ticks = new Ticks(workspace, value);
        Menu menu = new Menu("Watchlist");
        menu.setId(TICKS);
        menu.getItems().setAll(ticks.items());
        menu.setOnShown(event -> ticks.follow());
        menu.setOnHidden(event -> ticks.rest());
        return menu;
    }

    /** The lists as a menu: those that count first, then the others. A tick takes effect at once. */
    private final class Ticks {
        private final FxWorkspace workspace;
        private final InstrumentTransfer value;
        private final Map<String, CheckBox> boxes = new LinkedHashMap<>();
        private Subscription following = () -> { };

        private Ticks(FxWorkspace workspace, InstrumentTransfer value) {
            this.workspace = workspace;
            this.value = value;
        }

        private List<MenuItem> items() {
            Standing standing = standing(value);
            String standard = lists.standard().map(Watchlist::id).orElse(null);
            List<MenuItem> items = new ArrayList<>();
            for (Watchlist list : standing.counted()) items.add(tick(list, standing.on(list), list.id().equals(standard)));
            if (!standing.others().isEmpty() && !items.isEmpty()) items.add(new SeparatorMenuItem());
            for (Watchlist list : standing.others()) items.add(tick(list, standing.on(list), false));
            if (!items.isEmpty()) items.add(new SeparatorMenuItem());
            MenuItem create = new MenuItem("Neue Watchlist …");
            create.setOnAction(event -> WatchMenus.ask("Neue Watchlist", "Name der Watchlist", "")
                    .ifPresent(name -> new WatchEdits(context, workspace, () -> null).create(name, id -> put(workspace, id, value, true, null))));
            items.add(create);
            return items;
        }

        private MenuItem tick(Watchlist list, boolean on, boolean standard) {
            CheckBox box = new CheckBox(list.name());
            box.setMnemonicParsing(false);
            box.setSelected(on);
            if (standard) {
                box.setGraphic(standardStar());
                box.setAccessibleText(list.name() + ", Standardliste");
            }
            boxes.put(list.id(), box);
            // The box only shows. A click anywhere on the entry and the Enter key reach the entry, which ticks; a box that ticked
            // by itself would tell its entry as well, and the two would never come to an end.
            box.setMouseTransparent(true);
            box.setFocusTraversable(false);
            StackPane line = new StackPane(box);
            line.setAlignment(Pos.CENTER_LEFT);
            CustomMenuItem item = new CustomMenuItem(line, false);
            item.setText(list.name());
            item.setOnAction(event -> {
                box.setSelected(!box.isSelected());
                put(workspace, list.id(), value, box.isSelected(), this::look);
            });
            return item;
        }

        private void follow() {
            following.close();
            following = onChange(this::look);
        }

        private void rest() {
            following.close();
            following = () -> { };
        }

        /** What a list really holds, also when something did not work or was done elsewhere. */
        private void look() {
            Standing standing = standing(value);
            boxes.forEach((id, box) -> box.setSelected(standing.on().contains(id)));
        }
    }

    /** The mark of the standard list; it only shows which one it is. */
    static Node standardStar() {
        Node star = Icons.of(Icons.STAR, PICTURE);
        star.getStyleClass().add("standard-star");
        return star;
    }

    // ── Onto a list and off it ─────────────────────────────────

    /**
     * @param list null for the list that is meant where none is named; the user gets one when there is none at all
     * @param done told on the FX thread when it is done or did not work; null for nobody
     */
    private void put(FxWorkspace workspace, String list, InstrumentTransfer value, boolean on, Runnable done) {
        if (on) {
            add(workspace, list, value, null, done);
            return;
        }
        String isin = value.resolved() ? value.instrument().isin() : value.instrumentId();
        List<WatchlistEntry> there = context.watchlists().target(list).entriesOf(value.instrumentId(), isin);
        for (WatchlistEntry entry : there) after(workspace.execute(new WorkspaceCommand.RemoveFromWatchlist(list, entry.listing().id().value())), done);
    }

    /**
     * Put a security on a list, on the venue it came with or else on the preferred one. What the broker calls it is only its name
     * where nobody knows a better one.
     *
     * @param place where on the list; null for behind everything else
     */
    void add(FxWorkspace workspace, String list, InstrumentTransfer value, WatchlistPlace place, Runnable done) {
        context.worker().execute(() -> {
            Optional<WatchlistEntry> found;
            try {
                found = broker.find(value);
            } catch (RuntimeException failure) {
                workspace.reportFailure("„" + value.label() + "“ konnte nicht hinzugefügt werden: " + InstrumentText.failure(failure));
                tell(done);
                return;
            }
            if (found.isEmpty()) {
                workspace.reportFailure("Für „" + value.label() + "“ gibt es beim Broker keinen Handelsplatz.");
                tell(done);
                return;
            }
            WatchlistEntry entry = found.get();
            Platform.runLater(() -> after(workspace.execute(new WorkspaceCommand.AddToWatchlist(list, entry.instrumentName(), entry.listing(),
                    entry.isin(), entry.wkn(), place)), done));
        });
    }

    private static void after(java.util.concurrent.CompletableFuture<?> command, Runnable done) {
        if (done != null) command.whenComplete((result, failure) -> tell(done));
    }

    private static void tell(Runnable done) {
        if (done != null) Platform.runLater(done);
    }
}
