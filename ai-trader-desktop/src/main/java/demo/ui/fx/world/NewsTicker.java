package demo.ui.fx.world;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.window.DockWidget;
import javafx.animation.Animation;
import javafx.animation.AnimationTimer;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Headlines that run along the top of the window, as a news channel shows them. The mouse on it stops it, a click opens
 * what runs there.
 *
 * <p>It must cost the globe below nothing: a headline is built and measured once, when it comes in at the right, and
 * from then on the whole belt is only shifted. Nothing runs while the window is hidden, minimized or covered, nor when
 * everything fits on the strip anyway.
 */
final class NewsTicker extends Region {
    /**
     * One headline.
     *
     * @param key   stays the same when only the words change, e.g. because the German version has arrived
     * @param place the country or region it is about; empty for none
     * @param tip   the whole of it with its source, for the tooltip
     */
    record Item(String key, String time, String place, String headline, String tip) {
    }

    static final double HEIGHT = 24;
    private static final double GAP = 44, EDGE = 9, ICON = 13;

    private final Pane belt = new Pane();
    private final Rectangle opening = new Rectangle();
    private final Pane window = new Pane(belt);
    private final Node sign = Icons.of(Icons.NEWS, ICON);
    private final Label quiet = new Label();
    private final Consumer<String> open;
    private final Consumer<List<Item>> coming;
    /** The headlines on the belt, from left to right, each with its place on it. */
    private final Deque<Headline> running = new ArrayDeque<>();
    private final AnimationTimer shift = new AnimationTimer() {
        @Override public void handle(long now) {
            step(now);
        }
    };
    private final Timeline look = new Timeline(new KeyFrame(Duration.seconds(1), event -> run()));
    private List<Item> items = List.of();
    private String about = "";
    private int next;
    private double shifted;
    private long before;
    private boolean moving;
    private boolean held;

    /** A headline on the belt. */
    private final class Headline extends HBox {
        private final Item item;

        Headline(Item item) {
            super(7);
            this.item = item;
            setManaged(false);
            setAlignment(Pos.CENTER_LEFT);
            getStyleClass().add("ticker-item");
            word(item.time(), "ticker-time");
            word(item.place(), "ticker-place");
            word(item.headline(), "ticker-headline");
            setCursor(Cursor.HAND);
            Tooltip tip = new Tooltip(item.tip());
            tip.setWrapText(true);
            tip.setMaxWidth(460);
            Tooltip.install(this, tip);
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY) open.accept(item.key());
            });
        }

        private void word(String text, String style) {
            if (text.isEmpty()) return;
            Label label = new Label(text);
            label.getStyleClass().add(style);
            label.setMinWidth(USE_PREF_SIZE);
            getChildren().add(label);
        }

        double end() {
            return getLayoutX() + getWidth();
        }
    }

    /**
     * @param open   told the key of a headline that was clicked
     * @param coming told which headlines come next, before they are to be seen
     */
    NewsTicker(Consumer<String> open, Consumer<List<Item>> coming) {
        this.open = open;
        this.coming = coming;
        setId("world-ticker");
        getStyleClass().add("world-ticker");
        setMinSize(0, HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);
        belt.setManaged(false);
        window.setClip(opening);
        quiet.getStyleClass().add("ticker-time");
        quiet.setVisible(false);
        getChildren().addAll(sign, window, quiet);
        setOnMouseEntered(event -> held = true);
        setOnMouseExited(event -> held = false);
        look.setCycleCount(Animation.INDEFINITE);
        look.play();
    }

    /**
     * @param subject what the headlines are narrowed to; another one starts anew at once, new headlines of the same one
     *                only join at the end, so nobody loses the line they are reading
     * @param none    what stands there when there is no headline
     */
    void show(String subject, List<Item> wanted, String none) {
        boolean other = !subject.equals(about);
        about = subject;
        if (!none.equals(quiet.getText())) quiet.setText(none);
        quiet.setVisible(wanted.isEmpty());
        if (!other && wanted.equals(items)) return;
        String last = running.isEmpty() ? "" : running.getLast().item.key();
        Set<String> known = new HashSet<>();
        items.forEach(item -> known.add(item.key()));
        items = List.copyOf(wanted);
        if (other || items.isEmpty() || !filled()) {
            restart();
            return;
        }
        // What nobody has seen yet comes next, otherwise it goes on behind the headline that came in last.
        next = 0;
        for (int index = 0; index < items.size(); index++) {
            if (!known.contains(items.get(index).key())) {
                next = index;
                break;
            }
            if (items.get(index).key().equals(last)) next = (index + 1) % items.size();
        }
        ask();
    }

    /** The headlines are longer than the strip, so they run. */
    private boolean filled() {
        return moving;
    }

    private void restart() {
        belt.getChildren().clear();
        running.clear();
        shifted = 0;
        next = 0;
        moving = false;
        belt.setTranslateX(0);
        ask();
        requestLayout();
    }

    private void ask() {
        if (items.isEmpty()) return;
        List<Item> soon = new ArrayList<>();
        for (int ahead = 0; ahead < Math.min(6, items.size()); ahead++) soon.add(items.get((next + ahead) % items.size()));
        coming.accept(soon);
    }

    @Override protected void layoutChildren() {
        double height = getHeight();
        double left = EDGE + ICON + EDGE;
        sign.resizeRelocate(EDGE, Math.round((height - ICON) / 2), ICON, ICON);
        window.resizeRelocate(left, 0, Math.max(0, getWidth() - left), height);
        opening.setWidth(window.getWidth());
        opening.setHeight(height);
        quiet.autosize();
        quiet.relocate(left, Math.round((height - quiet.getHeight()) / 2));
        fill();
        run();
    }

    /** Brings in headlines at the right until the strip is full; with fewer than that all of them stand still. */
    private void fill() {
        if (items.isEmpty() || getScene() == null || window.getWidth() <= 0) return;
        if (!moving) {
            for (Item item : items) {
                if (running.size() >= items.size()) break;
                if (running.stream().anyMatch(shown -> shown.item.key().equals(item.key()))) continue;
                add(item);
                if (running.getLast().end() > window.getWidth()) break;
            }
            moving = running.getLast().end() > window.getWidth();
            next = running.size() % items.size();
        }
        while (moving && running.getLast().end() - shifted < window.getWidth() + GAP) {
            Item item = items.get(next % items.size());
            next = (next + 1) % items.size();
            add(item);
            ask();
        }
    }

    private void add(Item item) {
        Headline headline = new Headline(item);
        double x = running.isEmpty() ? 0 : running.getLast().end() + GAP;
        belt.getChildren().add(headline);
        headline.applyCss();
        double height = headline.prefHeight(-1);
        headline.resizeRelocate(x, Math.round((HEIGHT - height) / 2), Math.ceil(headline.prefWidth(-1)), height);
        headline.layout();
        running.addLast(headline);
    }

    /** One frame: the belt moves by whole points of the screen, so the letters stay sharp, and evenly, so they do not tremble. */
    private void step(long now) {
        double frames = before == 0 ? 1 : Math.max(1, Math.min(8, Math.round((now - before) / 16_666_667.0)));
        before = now;
        if (held) return;
        double scale = getScene() == null || getScene().getWindow() == null ? 1 : getScene().getWindow().getRenderScaleX();
        shifted += frames * Math.max(1, Math.floor(scale + 0.34)) / scale;
        Headline first = running.peekFirst();
        if (first != null && first.end() + GAP < shifted) {
            running.removeFirst();
            belt.getChildren().remove(first);
            // The belt starts at the left again, so its numbers never grow.
            double gone = running.isEmpty() ? shifted : running.peekFirst().getLayoutX();
            for (Headline headline : running) headline.setLayoutX(headline.getLayoutX() - gone);
            shifted -= gone;
        }
        fill();
        belt.setTranslateX(-shifted);
    }

    /** Runs while somebody can see it. */
    private void run() {
        if (moving && seen()) {
            shift.start();
        } else {
            shift.stop();
            before = 0;
        }
    }

    private boolean seen() {
        Scene scene = getScene();
        Window owner = scene == null ? null : scene.getWindow();
        if (owner == null || !owner.isShowing() || owner instanceof Stage stage && stage.isIconified()) return false;
        for (Node node = this; node != null; node = node.getParent()) {
            if (!node.isVisible() || node instanceof DockWidget && covered(node)) return false;
        }
        return true;
    }

    /** Another window of the program lies over the strip. */
    private boolean covered(Node frame) {
        Parent area = frame.getParent();
        if (area == null) return false;
        Bounds here = area.sceneToLocal(localToScene(getLayoutBounds()));
        List<Node> frames = area.getChildrenUnmodifiable();
        for (int above = frames.indexOf(frame) + 1; above < frames.size(); above++) {
            Node other = frames.get(above);
            if (other instanceof DockWidget && other.isVisible() && other.getBoundsInParent().contains(here)) return true;
        }
        return false;
    }

    void close() {
        shift.stop();
        look.stop();
    }

    // ── For tests ───────────────────────────────────────────────

    /** The headlines on the strip, from left to right. */
    List<String> shown() {
        return running.stream().map(headline -> headline.item.headline()).toList();
    }

    boolean moves() {
        return moving;
    }

    double shifted() {
        return shifted;
    }

    void click(int index) {
        open.accept(new ArrayList<>(running).get(index).item.key());
    }

    String quiet() {
        return quiet.isVisible() ? quiet.getText() : "";
    }
}
