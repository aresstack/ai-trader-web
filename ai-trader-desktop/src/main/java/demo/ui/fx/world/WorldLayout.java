package demo.ui.fx.world;

import javafx.application.Platform;
import javafx.scene.Cursor;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.function.Consumer;

/**
 * Places the three parts of the window, the events, the globe and what an event does, for the room there is. A wide
 * window shows them side by side; a narrower one puts the globe above the detail, or below the events when it is low;
 * a very narrow one shows the globe above the events and opens the detail in their place, and when it is low as well
 * one of the three at a time. The user can give the whole window to the globe; the detail then opens beside or below it
 * when something is chosen, and closes again. The parts themselves stay the same nodes, so nothing they show is lost
 * when the window changes its size.
 */
final class WorldLayout extends Region {
    /** From these widths on there is room for three columns, and for two. */
    static final double THREE_COLUMNS = 1400, TWO_COLUMNS = 640;
    /** Below this height the globe leaves the detail its whole column. */
    static final double HIGH = 720;
    /** In one column the globe stands above the events only when three or four of these keep their place. */
    static final double HIGH_FOR_GLOBE = 380;
    private static final double BAR = 5;
    private static final double LEAST_LIST = 230, MOST_LIST = 460, LEAST_GLOBE = 320, LEAST_DETAIL = 360, LEAST_HEIGHT = 150;

    enum Arrangement {
        /** Events, globe and detail side by side. */
        COLUMNS,
        /** Events on the left, the globe above the detail on the right. */
        GLOBE_ON_TOP,
        /** Events above the globe on the left, the detail on the right. */
        GLOBE_BELOW,
        /** Events on the left, the detail on the right, no globe. */
        NO_GLOBE,
        /** One column: the globe above the events, or the detail in their place. */
        SINGLE,
        /** One column that is too low for two parts: the globe, the events or the detail. */
        ONE_AT_A_TIME;

        /** True where the detail stands in place of the events, so there has to be a way back. */
        boolean narrow() {
            return this == SINGLE || this == ONE_AT_A_TIME;
        }
    }

    /**
     * Where the user has put the borders.
     *
     * @param list   width of the events
     * @param detail part of the width the detail takes beside the globe
     * @param top    part of the height the globe takes above the detail
     * @param below  part of the height the globe takes below the events
     */
    record Borders(double list, double detail, double top, double below) {
        static final Borders STANDARD = new Borders(310, 0.42, 0.42, 0.4);
    }

    private final Region list;
    private final Region globe;
    private final Region detail;
    private final Region first = border();
    private final Region second = border();
    private Borders borders = Borders.STANDARD;
    private Arrangement arrangement = Arrangement.COLUMNS;
    private boolean globeWanted = true;
    private boolean globeAlone;
    private boolean detailOpen;
    private boolean listWanted;
    private Consumer<Arrangement> arranged = value -> {
    };
    private Consumer<Borders> moved = value -> {
    };

    WorldLayout(Region list, Region globe, Region detail) {
        this.list = list;
        this.globe = globe;
        this.detail = detail;
        setMinSize(0, 0);
        getChildren().addAll(list, globe, detail, first, second);
        first.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> drag(first, event));
        second.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> drag(second, event));
        for (Region bar : List.of(first, second)) bar.addEventHandler(MouseEvent.MOUSE_RELEASED, event -> moved.accept(borders));
    }

    private static Region border() {
        Region bar = new Region();
        bar.getStyleClass().add("world-border");
        bar.setManaged(false);
        return bar;
    }

    Arrangement arrangement() {
        return arrangement;
    }

    /** Told on the next turn of the interface thread when another arrangement has taken place. */
    void onArranged(Consumer<Arrangement> listener) {
        arranged = listener;
    }

    /** Told after the user has moved a border. */
    void onMoved(Consumer<Borders> listener) {
        moved = listener;
    }

    void setBorders(Borders value) {
        borders = value;
        requestLayout();
    }

    void showGlobe(boolean wanted) {
        if (globeWanted == wanted) return;
        globeWanted = wanted;
        requestLayout();
    }

    /** The globe has the window to itself where the events and the detail would otherwise stand beside it. */
    void showAlone(boolean wanted) {
        if (globeAlone == wanted) return;
        globeAlone = wanted;
        requestLayout();
    }

    /** True while the user has given the window to the globe; a window with room for one part only knows no difference. */
    boolean alone() {
        return globeAlone && globeWanted && arrangement != Arrangement.ONE_AT_A_TIME;
    }

    /** True where the detail is there only after something was chosen, so there has to be a way to close it. */
    boolean closable() {
        return arrangement.narrow() || alone();
    }

    /** In one column, and with the globe alone: the detail is there, or not. Elsewhere it always is. */
    void openDetail(boolean open) {
        if (detailOpen == open) return;
        detailOpen = open;
        requestLayout();
    }

    boolean detailOpen() {
        return detailOpen;
    }

    /** Where only one part fits: the events instead of the globe. Elsewhere both are there anyway. */
    void showList(boolean wanted) {
        if (listWanted == wanted) return;
        listWanted = wanted;
        requestLayout();
    }

    boolean listWanted() {
        return listWanted;
    }

    static Arrangement arrangement(double width, double height, boolean globe) {
        if (width < TWO_COLUMNS) return globe && height < HIGH_FOR_GLOBE ? Arrangement.ONE_AT_A_TIME : Arrangement.SINGLE;
        if (!globe) return Arrangement.NO_GLOBE;
        if (width >= THREE_COLUMNS) return Arrangement.COLUMNS;
        return height >= HIGH ? Arrangement.GLOBE_ON_TOP : Arrangement.GLOBE_BELOW;
    }

    @Override protected double computePrefWidth(double height) {
        return 1100;
    }

    @Override protected double computePrefHeight(double width) {
        return 760;
    }

    @Override protected void layoutChildren() {
        double width = getWidth();
        double height = getHeight();
        if (width <= 0 || height <= 0) return;
        Arrangement next = arrangement(width, height, globeWanted);
        double left = snap(clamp(borders.list(), LEAST_LIST, Math.min(MOST_LIST, width * 0.45)));
        boolean before = alone();
        if (globeAlone && globeWanted && next != Arrangement.ONE_AT_A_TIME) alone(next, width, height);
        else switch (next) {
            case COLUMNS -> {
                double right = snap(clamp(width * borders.detail(), LEAST_DETAIL, width - left - 2 * BAR - LEAST_GLOBE));
                double middle = width - left - right - 2 * BAR;
                place(list, 0, 0, left, height);
                place(first, left, 0, BAR, height);
                place(globe, left + BAR, 0, middle, height);
                place(second, left + BAR + middle, 0, BAR, height);
                place(detail, width - right, 0, right, height);
            }
            case GLOBE_ON_TOP -> {
                double top = snap(clamp(height * borders.top(), LEAST_HEIGHT, height - BAR - LEAST_HEIGHT));
                double x = left + BAR;
                place(list, 0, 0, left, height);
                place(first, left, 0, BAR, height);
                place(globe, x, 0, width - x, top);
                place(second, x, top, width - x, BAR);
                place(detail, x, top + BAR, width - x, height - top - BAR);
            }
            case GLOBE_BELOW -> {
                double below = snap(clamp(height * borders.below(), LEAST_HEIGHT, height - BAR - LEAST_HEIGHT));
                double x = left + BAR;
                place(list, 0, 0, left, height - below - BAR);
                place(second, 0, height - below - BAR, left, BAR);
                place(globe, 0, height - below, left, below);
                place(first, left, 0, BAR, height);
                place(detail, x, 0, width - x, height);
            }
            case NO_GLOBE -> {
                double x = left + BAR;
                place(list, 0, 0, left, height);
                place(first, left, 0, BAR, height);
                place(detail, x, 0, width - x, height);
                hide(globe, second);
            }
            case SINGLE -> {
                hide(first);
                if (detailOpen) {
                    place(detail, 0, 0, width, height);
                    hide(list, globe, second);
                } else if (globeWanted) {
                    double top = snap(clamp(height * borders.top(), LEAST_HEIGHT, height - BAR - LEAST_HEIGHT));
                    place(globe, 0, 0, width, top);
                    place(second, 0, top, width, BAR);
                    place(list, 0, top + BAR, width, height - top - BAR);
                    hide(detail);
                } else {
                    place(list, 0, 0, width, height);
                    hide(detail, globe, second);
                }
            }
            case ONE_AT_A_TIME -> {
                Region shown = detailOpen ? detail : listWanted ? list : globe;
                place(shown, 0, 0, width, height);
                hide(first, second);
                for (Region part : List.of(list, globe, detail)) if (part != shown) hide(part);
            }
        }
        boolean other = next != arrangement;
        arrangement = next;
        first.setCursor(Cursor.H_RESIZE);
        second.setCursor(upright() ? Cursor.H_RESIZE : Cursor.V_RESIZE);
        // Whoever listens changes its controls, which must not happen while they are being placed.
        if (other || before != alone()) Platform.runLater(() -> arranged.accept(next));
    }

    /** The globe has everything; the detail stands to the right of it, below it in a high window, or in its place in a narrow one. */
    private void alone(Arrangement next, double width, double height) {
        hide(list, first);
        if (!detailOpen) {
            place(globe, 0, 0, width, height);
            hide(detail, second);
        } else if (next == Arrangement.SINGLE) {
            place(detail, 0, 0, width, height);
            hide(globe, second);
        } else if (next == Arrangement.GLOBE_ON_TOP) {
            double top = snap(clamp(height * borders.top(), LEAST_HEIGHT, height - BAR - LEAST_HEIGHT));
            place(globe, 0, 0, width, top);
            place(second, 0, top, width, BAR);
            place(detail, 0, top + BAR, width, height - top - BAR);
        } else {
            double right = snap(clamp(width * borders.detail(), LEAST_DETAIL, width - BAR - LEAST_HEIGHT));
            place(globe, 0, 0, width - right - BAR, height);
            place(second, width - right - BAR, 0, BAR, height);
            place(detail, width - right, 0, right, height);
        }
    }

    /** The border of the detail runs from top to bottom, between two parts side by side. */
    private boolean upright() {
        return arrangement == Arrangement.COLUMNS || arrangement == Arrangement.GLOBE_BELOW && alone();
    }

    private void drag(Region bar, MouseEvent event) {
        double x = sceneToLocal(event.getSceneX(), event.getSceneY()).getX();
        double y = sceneToLocal(event.getSceneX(), event.getSceneY()).getY();
        double width = getWidth();
        double height = getHeight();
        if (bar == first) {
            borders = new Borders(clamp(x, LEAST_LIST, Math.min(MOST_LIST, width * 0.45)), borders.detail(), borders.top(), borders.below());
        } else if (upright()) {
            borders = new Borders(borders.list(), clamp((width - x) / width, 0.15, 0.75), borders.top(), borders.below());
        } else if (arrangement == Arrangement.GLOBE_BELOW) {
            borders = new Borders(borders.list(), borders.detail(), borders.top(), clamp((height - y) / height, 0.15, 0.85));
        } else {
            borders = new Borders(borders.list(), borders.detail(), clamp(y / height, 0.15, 0.85), borders.below());
        }
        requestLayout();
        event.consume();
    }

    private void place(Region part, double x, double y, double width, double height) {
        part.setVisible(true);
        part.resizeRelocate(x, y, Math.max(0, width), Math.max(0, height));
    }

    private static void hide(Region... parts) {
        for (Region part : parts) part.setVisible(false);
    }

    private static double snap(double value) {
        return Math.round(value);
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(Math.max(low, high), value));
    }
}
