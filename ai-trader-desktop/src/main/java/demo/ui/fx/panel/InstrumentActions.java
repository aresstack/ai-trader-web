package demo.ui.fx.panel;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.stage.WindowEvent;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What can be done with a security, wherever the program shows one: the common entries of its right-click menu.
 *
 * <p>A feature registers its entries once (set an alarm, buy in the practice account, ask an advisor). Every
 * window that lists or paints securities puts them into its own menu with {@link #attach}. So a new action
 * is there everywhere at once, and no window has to know any feature.
 *
 * <p>The entries are asked for each time a menu opens, so they always fit the security under the pointer. The menu
 * reads the same everywhere: what the window is for, then trading, looking and asking, each behind a divider, and
 * at the end what only concerns the window's list ({@link #place}).
 */
public final class InstrumentActions {
    private static final Logger LOG = Logger.getLogger(InstrumentActions.class.getName());
    /** Marks the entries this class has put into a menu, so the next opening replaces them. */
    private static final String CONTRIBUTED = InstrumentActions.class.getName();
    /** Marks the divider in front of which a window wants the common entries. */
    private static final String PLACE = CONTRIBUTED + ".place";
    /** The orders at which a new block begins: trading, looking, asking. Below the first a product leads to its share. */
    private static final int[] BLOCKS = {100, 300, 500};

    /**
     * What was clicked.
     *
     * @param instrument the security, never null
     * @param listing    its venue there, or null where the window names none
     * @param price      the price under the pointer, e.g. in a chart, or null
     * @param from       the kind of window it was clicked in
     * @param owner      the node to open a dialog or popup at
     */
    public record Target(Instrument instrument, Listing listing, BigDecimal price, PanelKind from, Node owner) {
        public Target {
            Objects.requireNonNull(instrument, "instrument");
        }

        /** A line in the search for warrants and certificates: that window has an order and a plan of its own to offer. */
        public boolean product() {
            return from == PanelKind.WARRANTS || from == PanelKind.CERTIFICATES || from == PanelKind.PRODUCT_COMPARISON;
        }
    }

    @FunctionalInterface
    public interface Contributor {
        /** The entries for this target; an empty list when there is nothing to offer for it. */
        List<MenuItem> items(Target target);
    }

    private record Entry(String id, int order, Contributor contributor) {
    }

    private final List<Entry> entries = new CopyOnWriteArrayList<>();

    /**
     * @param id    names the feature; registering the same id again replaces its entries
     * @param order position in the menu, lower comes first (a product's share 50, order 100, search for products 110,
     *              practice account 120, alarm 200, windows 300, watchlist 400, notes 500, advisor 600); a divider stands
     *              before 100, 300 and 500
     */
    public void register(String id, int order, Contributor contributor) {
        entries.removeIf(entry -> entry.id().equals(id));
        entries.add(new Entry(id, order, Objects.requireNonNull(contributor, "contributor")));
    }

    /** Everything the features offer for this target, in order and in blocks; a feature that fails is left out. */
    public List<MenuItem> items(Target target) {
        List<Entry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparingInt(Entry::order).thenComparing(Entry::id));
        List<MenuItem> items = new ArrayList<>();
        int block = 0;
        for (Entry entry : sorted) {
            List<MenuItem> offered;
            try {
                offered = entry.contributor().items(target);
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Menüeinträge „" + entry.id() + "“ fehlen.", failure);
                continue;
            }
            if (offered.isEmpty()) continue;
            int own = block(entry.order());
            if (!items.isEmpty() && own != block) items.add(new SeparatorMenuItem());
            block = own;
            items.addAll(offered);
        }
        return items;
    }

    private static int block(int order) {
        int block = 0;
        while (block < BLOCKS.length && order >= BLOCKS[block]) block++;
        return block;
    }

    /**
     * Where a window's own menu wants the common entries: a divider below what the window is for and above what
     * only concerns its list, such as moving, removing or printing. Without it they stand at the end.
     */
    public static MenuItem place() {
        MenuItem divider = new SeparatorMenuItem();
        divider.getProperties().put(PLACE, true);
        return divider;
    }

    /**
     * Puts the common entries into a window's own menu every time it opens.
     *
     * @param target what the menu is for right now; empty when it is for no single security
     */
    public static void attach(ResearchServices services, ContextMenu menu, Supplier<Optional<Target>> target) {
        menu.getProperties().put(CONTRIBUTED, true);
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> {
            List<MenuItem> there = new ArrayList<>(menu.getItems());
            there.removeIf(item -> item.getProperties().containsKey(CONTRIBUTED));
            List<MenuItem> added = new ArrayList<>(target.get().map(clicked -> of(services).map(actions -> actions.items(clicked))
                    .orElse(List.of())).orElse(List.of()));
            int at = 0;
            while (at < there.size() && !there.get(at).getProperties().containsKey(PLACE)) at++;
            if (at < there.size()) there.get(at).setVisible(at > 0 || !added.isEmpty());
            if (!added.isEmpty() && at > 0 && !(there.get(at - 1) instanceof SeparatorMenuItem)) added.addFirst(new SeparatorMenuItem());
            added.forEach(item -> item.getProperties().put(CONTRIBUTED, true));
            there.addAll(at, added);
            menu.getItems().setAll(there);
        });
    }

    /** Whether the common entries join this menu when it opens, so that it has more to choose from than it holds before. */
    public static boolean join(ContextMenu menu) {
        return menu.getProperties().containsKey(CONTRIBUTED);
    }

    /** Opens a menu of the common entries alone, for a window that has none of its own. */
    public static void show(ResearchServices services, Target target, double screenX, double screenY) {
        List<MenuItem> items = of(services).map(actions -> actions.items(target)).orElse(List.of());
        if (items.isEmpty() || target.owner() == null) return;
        ContextMenu menu = new ContextMenu(items.toArray(MenuItem[]::new));
        menu.setAutoHide(true);
        menu.show(target.owner(), screenX, screenY);
    }

    private static Optional<InstrumentActions> of(ResearchServices services) {
        return services == null ? Optional.empty() : services.find(InstrumentActions.class);
    }
}
