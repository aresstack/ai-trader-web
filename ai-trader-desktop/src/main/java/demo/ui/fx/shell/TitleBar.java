package demo.ui.fx.shell;

import demo.ui.fx.header.FxMarketFacts;
import javafx.geometry.HPos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

import java.util.List;

/**
 * The title bar of the main window. From the left edge come the menu and the perspective tabs, from the right
 * edge the window buttons, the clock, the figures beside it and the search; what is free lies between tabs and
 * search. Clock and window buttons hold on to the right edge, so nothing can push them out of a narrow window.
 *
 * <p>When the window gets narrower, room is given in this order: the free middle; the tabs down to a short name
 * each; a search the user made wider, down to its usual width; the figures, whole and the outermost first; the
 * tabs down to the least they can show; the search down to its least. What the tabs then still lack is cut off.
 */
public final class TitleBar extends Region {
    /** The width of the tool rail below: the menu button sits centred over it, the tabs start at its right edge. */
    private static final double RAIL = 34;
    private static final double GAP = 6;
    /** The width a tab keeps, name and close button, before the search and the figures give room instead. */
    private static final double TAB_KEEPS = 95;
    /** Free room the program name needs on each side before it is shown. */
    static final double TITLE_CLEARANCE = 40;

    private final Label title = new Label("AiTrader");
    private final Node menu;
    private final PerspectiveTabs tabs;
    private final Rectangle tabsWindow = new Rectangle();
    private final GlobalSearch search;
    private final FxMarketFacts facts;
    private final List<Node> controls;

    /** @param controls the clock and the window buttons, from left to right */
    public TitleBar(Node menu, PerspectiveTabs tabs, GlobalSearch search, FxMarketFacts facts, Node... controls) {
        this.menu = menu;
        this.tabs = tabs;
        this.search = search;
        this.facts = facts;
        this.controls = List.of(controls);
        getStyleClass().add("title-bar");
        // JavaFX gives the focus to the first part that takes it as soon as nobody has it: at the start, after the
        // focused window closed. The bar is that first part and does nothing with it.
        setFocusTraversable(true);
        // The program name is only a backdrop: centred in the bar, taking no room and no clicks.
        title.getStyleClass().addAll("app-title", "app-title-backdrop");
        title.setManaged(false);
        title.setMouseTransparent(true);
        tabs.setClip(tabsWindow);
        // The search stands after the tabs and with that above them: in use it grows over them.
        getChildren().addAll(title, menu, tabs, search);
        getChildren().addAll(facts.items());
        getChildren().addAll(this.controls);
    }

    @Override protected double computePrefHeight(double width) {
        double height = 0;
        for (Node node : getManagedChildren()) height = Math.max(height, node.prefHeight(-1));
        return snappedTopInset() + snapSizeY(height) + snappedBottomInset();
    }

    @Override protected void layoutChildren() {
        double gap = snapSpaceX(GAP);
        double right = getWidth() - snappedRightInset();
        for (int k = controls.size() - 1; k >= 0; k--) right = placeBefore(right, controls.get(k)) - gap;
        double menuWidth = widthOf(menu);
        place(menu, snapPositionX((RAIL - menuWidth) / 2), menuWidth);

        double start = snapPositionX(RAIL);
        double tabsWant = snapSizeX(tabs.prefWidth(-1));
        double tabsKeep = Math.min(tabsWant, tabs.getChildren().size() * TAB_KEEPS);
        facts.fit(right - start - gap - tabsKeep - SearchFieldWidth.DEFAULT_RESTING, gap);
        List<Node> figures = facts.items();
        for (int k = figures.size() - 1; k >= 0; k--) {
            if (figures.get(k).isManaged()) right = placeBefore(right, figures.get(k)) - gap;
        }

        double room = right - start - gap;
        search.allow(widestSearch(room, tabsKeep, tabs.leastWidth()), right - start);
        double searchAt = snapPositionX(right - search.restingWidth());
        place(search, searchAt, right - searchAt);

        double tabsWidth = Math.max(0, Math.min(tabsWant, searchAt - gap - start));
        place(tabs, start, tabsWidth);
        // Tabs the search covers while it is in use end a little before it, like all others beside it.
        double searchShownAt = right - search.shownWidth();
        tabsWindow.setWidth(Math.max(0, Math.min(tabsWidth, searchShownAt - gap - start)));
        tabsWindow.setHeight(tabs.getHeight());

        title.autosize();
        double titleAt = Math.round((getWidth() - title.getWidth()) / 2);
        title.relocate(titleAt, Math.round((getHeight() - title.getHeight()) / 2));
        // The name shows whole or not at all: it goes as soon as the tabs (with their plus button) or the
        // search come within the clearance, never half covered.
        title.setVisible(titleFits(titleAt, title.getWidth(), start + tabsWidth, searchShownAt));
    }

    /** Puts a part so that it ends at {@code right}, and says where it begins. */
    private double placeBefore(double right, Node node) {
        double width = widthOf(node);
        place(node, right - width, width);
        return right - width;
    }

    /** Buttons have their width as a limit in the style sheet, not as the preferred one. */
    private double widthOf(Node node) {
        return snapSizeX(Math.max(node.minWidth(-1), Math.min(node.prefWidth(-1), node.maxWidth(-1))));
    }

    /** Puts a part of the bar at its place; one that may, such as a tab, fills the height. */
    private void place(Node node, double x, double width) {
        double top = snappedTopInset();
        double height = getHeight() - top - snappedBottomInset();
        layoutInArea(node, x, top, width, height, 0, HPos.LEFT, VPos.CENTER);
    }

    /**
     * The widest place the search may take in the bar.
     *
     * @param room      what tabs and search have together
     * @param tabsKeep  what the tabs keep against a search wider than usual
     * @param tabsLeast what the tabs keep against any search
     */
    static double widestSearch(double room, double tabsKeep, double tabsLeast) {
        double besideTabs = Math.max(SearchFieldWidth.DEFAULT_RESTING, room - tabsKeep);
        return Math.min(besideTabs, Math.max(SearchFieldWidth.LEAST, room - tabsLeast));
    }

    /**
     * Whether the centred program name has room: {@code leftEnd} is where the tabs end and
     * {@code rightStart} where the search on the right begins, both in the bar's coordinates.
     */
    static boolean titleFits(double x, double width, double leftEnd, double rightStart) {
        return leftEnd + TITLE_CLEARANCE <= x && x + width + TITLE_CLEARANCE <= rightStart;
    }
}
