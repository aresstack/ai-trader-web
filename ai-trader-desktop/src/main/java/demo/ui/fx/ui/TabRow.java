package demo.ui.fx.ui;

import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import javafx.css.PseudoClass;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Tabs that are opened and closed, at the top of a window: as flat as the views of "Unternehmen" and without an edge
 * towards what is below them. Every window with such tabs takes this row, so that they look and behave the same
 * everywhere. For tabs that are always the same a {@link javafx.scene.control.TabPane} looks alike by itself.
 *
 * <p>Where it is narrow the names are written shorter, those behind first and the one in front last; what then still
 * has no room is in a list at the end. The tab in front always stays.</p>
 */
public final class TabRow extends TabStrip {
    public static final double HEIGHT = Ui.TOOLBAR_HEIGHT;
    /** The measures of the views in "Unternehmen"; the cross of a tab and the buttons behind the tabs stand closer. */
    private static final double PILL = Ui.CONTROL_HEIGHT, SIDE = Ui.PADDING, GAP = 6, INSIDE = 9, BETWEEN = 3, CLOSE = 16, BUTTON = Ui.CONTROL_HEIGHT;
    /** A longer name ends in dots; its tooltip has all of it. */
    private static final double LONGEST = 200;
    private static final PseudoClass FRONT = PseudoClass.getPseudoClass("front");

    /**
     * @param id    what the owner knows it by
     * @param name  its name, e.g. "Arvenix Systems"
     * @param brief the name where there is little room, e.g. "ARVX"; empty for none
     * @param lead  what stands before the name, e.g. the chain, or null; the same node for as long as the tab is there
     */
    public record Tab(String id, String name, String brief, Region lead) {
        public Tab {
            Objects.requireNonNull(id, "id");
            name = name == null || name.isBlank() ? "Neuer Reiter" : name;
            brief = brief == null || brief.isBlank() ? name : brief;
        }
    }

    private final ToggleGroup group;
    private final Map<String, Cell> cells = new HashMap<>();
    private final IconButton rest = new IconButton(Icons.CHEVRON_DOWN, "Weitere Reiter"), add = new IconButton(Icons.PLUS, "Neuer Reiter");
    private final ContextMenu menu = new ContextMenu();
    private List<Tab> tabs = List.of();
    private List<Cell> hidden = List.of();
    private String front = "";
    private Consumer<String> shown = id -> { }, closed = id -> { };
    private Function<String, List<MenuItem>> more = id -> List.of();

    /** @param name what an advisor calls the choice, e.g. "Reiter" */
    public TabRow(String name) {
        group = AdvisorMay.name(new ToggleGroup(), name);
        rest.setId("tab-rest");
        rest.setOnAction(event -> {
            menu.getItems().setAll(others());
            menu.show(rest, Side.BOTTOM, 0, 0);
        });
        rest.setVisible(false);
        AdvisorMay.open(rest, this::others);
        add.setId("tab-new");
        add.setVisible(false);
        AdvisorMay.press(add);
        getChildren().addAll(rest, add);
        setMinSize(0, HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);
    }

    /** Told which tab the user wants in front. */
    public TabRow setOnShow(Consumer<String> listener) {
        shown = listener;
        return this;
    }

    /** Told which tab the user closes; the last one cannot be closed. */
    public TabRow setOnClose(Consumer<String> listener) {
        closed = listener;
        return this;
    }

    /** Where there is somebody to open one, a plus stands behind the tabs. */
    public TabRow setOnNew(Runnable opener) {
        add.setOnAction(event -> opener.run());
        add.setVisible(true);
        return this;
    }

    /** What a right-click on a tab offers besides closing and moving it. */
    public TabRow setMore(Function<String, List<MenuItem>> entries) {
        more = entries;
        return this;
    }

    // ── What it shows ───────────────────────────────────────────

    /** @param next the tab in front */
    public void show(List<Tab> wanted, String next) {
        tabs = List.copyOf(wanted);
        front = next == null ? "" : next;
        List<Node> nodes = new ArrayList<>();
        for (Tab tab : tabs) {
            Cell cell = cells.computeIfAbsent(tab.id(), Cell::new);
            cell.show(tab);
            nodes.add(cell);
        }
        cells.keySet().retainAll(tabs.stream().map(Tab::id).toList());
        nodes.add(rest);
        nodes.add(add);
        if (!nodes.equals(getChildren())) getChildren().setAll(nodes);
        requestLayout();
    }

    public List<Tab> tabs() {
        return tabs;
    }

    public String front() {
        return front;
    }

    private boolean several() {
        return tabs.size() > 1;
    }

    @Override public List<String> order() {
        return tabs.stream().map(Tab::id).toList();
    }

    @Override public String label(String id) {
        return cells.get(id).tab.name();
    }

    @Override protected Region place(String id) {
        Cell cell = cells.get(id);
        return cell == null || !cell.isVisible() ? null : cell;
    }

    @Override protected List<MenuItem> entries(String id) {
        List<List<MenuItem>> parts = new ArrayList<>(List.of(more.apply(id), moves(id)));
        if (several()) {
            MenuItem away = new MenuItem("Reiter schließen"), alone = new MenuItem("Andere schließen");
            away.setOnAction(event -> closed.accept(id));
            alone.setOnAction(event -> order().stream().filter(other -> !other.equals(id)).forEach(closed));
            parts.add(List.of(away, alone));
        }
        List<MenuItem> items = new ArrayList<>();
        for (List<MenuItem> part : parts) {
            if (!part.isEmpty() && !items.isEmpty()) items.add(new SeparatorMenuItem());
            items.addAll(part);
        }
        return items;
    }

    /** The tabs there is no room for. */
    private List<MenuItem> others() {
        return hidden.stream().map(cell -> {
            MenuItem item = new MenuItem(cell.tab.name());
            item.setOnAction(event -> shown.accept(cell.tab.id()));
            return item;
        }).toList();
    }

    // ── Room ────────────────────────────────────────────────────

    @Override protected void layoutChildren() {
        double room = getWidth() - 2 * SIDE - (add.isVisible() ? BUTTON + GAP : 0);
        List<Cell> row = tabs.stream().map(tab -> cells.get(tab.id())).toList();
        row.forEach(cell -> cell.brief = false);
        for (int at = row.size() - 1; at >= 0 && needed(row) > room; at--) if (!row.get(at).front()) row.get(at).brief = true;
        if (needed(row) > room) row.stream().filter(Cell::front).forEach(cell -> cell.brief = true);
        List<Cell> left = new ArrayList<>(row);
        if (needed(row) > room) {
            for (int at = row.size() - 1; at >= 0 && needed(left) > room - BUTTON - GAP; at--) if (!row.get(at).front()) left.remove(row.get(at));
        }
        hidden = row.stream().filter(cell -> !left.contains(cell)).toList();
        double x = SIDE, middle = Math.round((getHeight() - PILL) / 2), end = SIDE + room - (hidden.isEmpty() ? 0 : BUTTON + GAP);
        for (Cell cell : row) {
            boolean stays = left.contains(cell);
            cell.setVisible(stays);
            if (!stays) continue;
            cell.write();
            double width = Math.max(0, Math.min(cell.wanted(), end - x));
            cell.resizeRelocate(x, middle, width, PILL);
            x += width + GAP;
        }
        rest.setVisible(!hidden.isEmpty());
        double button = Math.round((getHeight() - BUTTON) / 2);
        if (rest.isVisible()) {
            rest.resizeRelocate(x, button, BUTTON, BUTTON);
            x += BUTTON + GAP;
        }
        add.resizeRelocate(x, button, BUTTON, BUTTON);
    }

    private static double needed(List<Cell> row) {
        return row.stream().mapToDouble(Cell::wanted).sum() + GAP * Math.max(0, row.size() - 1);
    }

    @Override protected double computePrefWidth(double height) {
        return tabs.stream().map(tab -> cells.get(tab.id())).mapToDouble(cell -> cell.width(cell.tab.name()) + GAP).sum() + 2 * SIDE + (add.isVisible() ? BUTTON : 0);
    }

    // ── One tab ─────────────────────────────────────────────────

    /** The whole tab is the button; its name, what stands before it and the cross lie on top of it. */
    private final class Cell extends Region {
        private final ToggleButton button = new ToggleButton();
        private final Label name = new Label();
        private final Button close = new Button(null, Icons.of(Icons.CLOSE, 8));
        private final Tooltip tip = new Tooltip();
        private Tab tab;
        private boolean brief;

        Cell(String id) {
            getStyleClass().add("tab-cell");
            setId("tab-" + id);
            button.getStyleClass().add("pill");
            button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            button.setToggleGroup(group);
            button.setFocusTraversable(false);
            button.setTooltip(tip);
            button.setOnAction(event -> {
                // The tab in front stays in front when it is clicked again.
                button.setSelected(true);
                if (!front()) shown.accept(id);
            });
            name.getStyleClass().add("tab-name");
            name.setMouseTransparent(true);
            name.setMinWidth(0);
            close.getStyleClass().add("tab-close");
            close.setId("tab-close-" + id);
            close.setFocusTraversable(false);
            close.setTooltip(new Tooltip("Reiter schließen"));
            close.setOnAction(event -> closed.accept(id));
            getChildren().addAll(button, name, close);
            addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
                if (event.getButton() == MouseButton.MIDDLE && several()) closed.accept(id);
            });
        }

        void show(Tab next) {
            if (tab != null && tab.lead() != null && tab.lead() != next.lead()) getChildren().remove(tab.lead());
            if (next.lead() != null && !getChildren().contains(next.lead())) getChildren().add(next.lead());
            tab = next;
            // An advisor reads the whole name, whatever there is room for.
            button.setText(tab.name());
            button.setSelected(front());
            // One tab is no choice; it says what the window is about.
            button.setVisible(several());
            tip.setText(tab.name());
            close.setVisible(several());
            pseudoClassStateChanged(FRONT, front());
            requestLayout();
        }

        boolean front() {
            return tab.id().equals(front);
        }

        /** Once it is decided how much room there is; a text that changed back and forth would never come to rest. */
        void write() {
            String text = brief ? tab.brief() : tab.name();
            if (!text.equals(name.getText())) name.setText(text);
        }

        double wanted() {
            return width(brief ? tab.brief() : tab.name());
        }

        double width(String text) {
            double lead = tab.lead() == null ? 0 : tab.lead().prefWidth(-1) + BETWEEN;
            return Math.ceil(INSIDE + lead + Math.min(LONGEST, TextWidths.of(text, name.getFont()) + 1) + (close.isVisible() ? BETWEEN + CLOSE + 2 : INSIDE));
        }

        @Override protected void layoutChildren() {
            button.resizeRelocate(0, 0, getWidth(), getHeight());
            double x = INSIDE, end = getWidth() - INSIDE;
            if (close.isVisible()) {
                end = getWidth() - CLOSE - 2;
                close.resizeRelocate(end, Math.round((getHeight() - CLOSE) / 2), CLOSE, CLOSE);
                end -= BETWEEN;
            }
            if (tab.lead() != null) {
                double width = tab.lead().prefWidth(-1), height = tab.lead().prefHeight(-1);
                tab.lead().resizeRelocate(x, Math.round((getHeight() - height) / 2), width, height);
                x += width + BETWEEN;
            }
            name.resizeRelocate(x, 0, Math.max(0, end - x), getHeight());
        }
    }
}
