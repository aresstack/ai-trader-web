package demo.ui.fx.present;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.animation.FadeTransition;
import javafx.application.Platform;
import javafx.event.EventHandler;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Polyline;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * The small card beside the frame while a {@link Walkthrough} runs: what is being said, so it can be read where the eyes
 * are, how far it is, and the buttons to go back, pause, go on and stop. It keeps clear of the frame, of an open menu
 * and of the advisors' window, and the user can push it out of the way. Whoever plays the tour can add something of
 * their own to a step, such as a picture, a question or a button.
 * <p>
 * Where no window is open there is nothing to stand beside. Then the one who speaks stands large in the middle, and the
 * card is what they say: a board to look at instead of a note at the edge of an empty desk.
 */
public final class StepCard {
    private static final double WIDTH = 320, WIDEST = 520, NARROWEST = 200, GAP = 12, EDGE = 10;
    /** On the board: how wide the words get at most, how large the speaker, from which size on one is worth showing, the room between both. */
    private static final double BOARD = 680, SPEAKER = 380, SMALLEST_SPEAKER = 140, BESIDE = 30, MARGIN = 24;
    private static final String BACK = "M14.5 6 L8.5 12 L14.5 18", NEXT = "M9.5 6 L15.5 12 L9.5 18";

    private final WalkthroughPlayer player;
    private final Function<WalkthroughPlayer.Now, Node> more;
    /** Who speaks in this state of the tour; null while there is something else to look at. */
    private final Function<WalkthroughPlayer.Now, ImageView> speaker;
    private final Label title = new Label();
    private final Label text = new Label();
    private final Label count = new Label();
    private final Label turn = new Label("Du bist dran");
    private final IconButton back = new IconButton(BACK, "Schritt zurück");
    private final IconButton pause = new IconButton(Icons.PAUSE, "Anhalten");
    private final IconButton next = new IconButton(NEXT, "Weiter");
    private final IconButton end = new IconButton(Icons.CLOSE, "Beenden", "Esc");
    private final VBox card = new VBox(8);
    private final Runnable follow = this::place;
    private final EventHandler<KeyEvent> escape = event -> {
        if (event.getCode() != KeyCode.ESCAPE) return;
        player().end();
        event.consume();
    };
    private Pane layer;
    private Scene scene;
    /** The window it stands in; when that closes, the card goes on in the main window. */
    private Window window;
    private final EventHandler<WindowEvent> windowGone = event -> Platform.runLater(this::place);
    /** Which of the places it stands at; a place is kept while it is good enough, so the card does not jump about. */
    private int place = -1;
    /** What was framed when that place was chosen; beside something else it is chosen anew. */
    private Node framed;
    /** Where it stood when the frame went: it stays there while nothing else asks for it to move. */
    private double[] stood;
    /** Where the user has put it; null while it finds its place itself. */
    private double[] put;
    private double grabX, grabY;
    /** Runs while the card waits in another window for the frame that follows it there; null while it does not. */
    private FadeTransition coming;
    /** What stands under the sentence of this step, or null. */
    private Node added;
    /** The speaker on the board, or null while the card stands beside the windows. */
    private ImageView face;
    /** Leads from the words to the speaker's mouth. */
    private final Group tail = tail();

    private final HBox foot = new HBox(4);
    /** Whether the tour is steered here; otherwise its buttons are elsewhere. */
    private final boolean steered;

    private StepCard(WalkthroughPlayer player, Function<WalkthroughPlayer.Now, Node> more, Function<WalkthroughPlayer.Now, ImageView> speaker, boolean steered) {
        this.player = player;
        this.more = more;
        this.speaker = speaker;
        this.steered = steered;
        title.setText(player.tour().title());
        title.setWrapText(true);
        title.getStyleClass().add("step-title");
        text.setWrapText(true);
        text.getStyleClass().add("step-text");
        count.getStyleClass().add("step-count");
        turn.getStyleClass().add("step-turn");
        back.setOnAction(event -> player.back());
        next.setOnAction(event -> player.next());
        end.setOnAction(event -> player.end());
        pause.setOnAction(event -> {
            if (player.now().state() == WalkthroughPlayer.State.PAUSED) player.resume();
            else player.pause();
        });
        back.setId("step-back");
        next.setId("step-next");
        pause.setId("step-pause");
        end.setId("step-end");
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        if (steered) foot.getChildren().addAll(count, turn, between, back, pause, next, end);
        else foot.getChildren().add(turn);
        foot.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().addAll(text, foot);
        card.setId("step-card");
        card.getStyleClass().add("step-card");
        if (!steered) card.getStyleClass().add("beside");
        card.getStylesheets().add(StepCard.class.getResource("/demo/ui/fx/present.css").toExternalForm());
        card.setManaged(false);
        AdvisorMark.of(card);
        card.setOnMousePressed(event -> {
            grabX = event.getSceneX() - card.getLayoutX();
            grabY = event.getSceneY() - card.getLayoutY();
        });
        card.setOnMouseDragged(event -> {
            // The board is in nobody's way.
            if (face != null) return;
            put = new double[] {event.getSceneX() - grabX, event.getSceneY() - grabY};
            place();
        });
    }

    /** Shows a card for a tour from its first step to its end. Call it before the tour starts, from any thread. */
    public static void show(WalkthroughPlayer player) {
        show(player, now -> null);
    }

    /**
     * @param more what else stands on the card in this state of the tour, between the sentence and the buttons; null for
     *             nothing. Asked on the JavaFX thread with every change, in a step that waits every second, so a hint can
     *             appear after a while; the same node returned again stays as it is.
     */
    public static void show(WalkthroughPlayer player, Function<WalkthroughPlayer.Now, Node> more) {
        show(player, more, now -> null, true);
    }

    /**
     * As {@link #show(WalkthroughPlayer, Function)} for a tour that is steered elsewhere, as a lesson is in its bar: the
     * card has no buttons then, and Esc is left to whatever the user is trying out.
     *
     * @param speaker who speaks in this state of the tour, as a picture that stands beside the words while no window is
     *                open; null while something else fills the desk. The same picture every time
     */
    public static void showBeside(WalkthroughPlayer player, Function<WalkthroughPlayer.Now, Node> more, Function<WalkthroughPlayer.Now, ImageView> speaker) {
        show(player, more, speaker, false);
    }

    private static void show(WalkthroughPlayer player, Function<WalkthroughPlayer.Now, Node> more, Function<WalkthroughPlayer.Now, ImageView> speaker, boolean steered) {
        StepCard card = Stagehand.onFx(() -> new StepCard(player, more, speaker, steered));
        player.onChange(now -> Platform.runLater(() -> card.changed(now)));
    }

    private WalkthroughPlayer player() {
        return player;
    }

    private void changed(WalkthroughPlayer.Now now) {
        if (now.state() == WalkthroughPlayer.State.DONE) {
            leave();
            return;
        }
        boolean silent = now.what().say().isEmpty();
        text.setText(now.what().say());
        text.setVisible(!silent);
        text.setManaged(!silent);
        add(more.apply(now));
        count.setText(now.step() + " von " + now.steps());
        boolean paused = now.state() == WalkthroughPlayer.State.PAUSED;
        String sign = paused ? Icons.PLAY : Icons.PAUSE;
        // Told every second while a step waits: only what is different is drawn anew.
        if (!sign.equals(pause.icon())) {
            pause.setIcon(sign);
            pause.setTooltipText(paused ? "Fortsetzen" : "Anhalten");
        }
        back.setDisable(now.step() == 1);
        boolean waits = now.state() == WalkthroughPlayer.State.WAITING;
        boolean task = now.what().until().task();
        show(turn, waits && task);
        if (!steered) {
            show(foot, turn.isVisible());
            // Nothing more to read or to do here: what goes on is elsewhere, e.g. an exercise that fills the desk.
            card.setVisible(added != null || turn.isVisible() || !silent && !(waits && now.what().until() instanceof Until.Told));
        }
        // The way on is marked when nothing but the user's click is missing.
        mark(next, "step-ready", waits && !task);
        mark(card, "step-met", now.state() == WalkthroughPlayer.State.MET);
        place();
    }

    private static void mark(Node node, String style, boolean on) {
        if (on == node.getStyleClass().contains(style)) return;
        if (on) node.getStyleClass().add(style);
        else node.getStyleClass().remove(style);
    }

    private void add(Node node) {
        if (node == added) return;
        if (added != null) card.getChildren().remove(added);
        added = node;
        if (node != null) card.getChildren().add(card.getChildren().indexOf(text) + 1, node);
    }

    private static void show(Node node, boolean on) {
        node.setVisible(on);
        node.setManaged(on);
    }

    // ── Its place ──────────────────────────────────────────────

    /** Stands in the window the frame is in, else in the one the step is about. */
    private void place() {
        // It moves to the next frame with the next words.
        if (player.now().state() == WalkthroughPlayer.State.DONE || Spotlight.get().veiled()) return;
        Node target = Spotlight.get().target();
        Scene wanted = target != null && target.getScene() != null ? target.getScene() : Stagehand.get().scene(player.now().what().window());
        if (wanted == null) return;
        if (wanted != scene) {
            boolean elsewhere = scene != null;
            leave();
            enter(wanted);
            if (layer == null) return;
            stood = null;
            place = -1;
            // The frame in the new window follows in a moment, and the card comes with it instead of jumping there.
            if (elsewhere && target == null) coming = appear(card, 150, 1_000);
        }
        if (target != null) arrive();
        if (target != framed) {
            // The next words may be about nothing in particular: then the eyes need not go anywhere else.
            stood = target == null && face == null && card.getWidth() > 0 ? new double[] {card.localToScene(0, 0).getX(), card.localToScene(0, 0).getY()} : null;
            framed = target;
            place = stood == null ? -1 : 0;
        }
        Bounds desk = target == null && card.isVisible() ? Stagehand.get().emptyDesk() : null;
        ImageView speaks = desk == null || scene != Stagehand.get().scene() ? null : speaker.apply(player.now());
        board(speaks);
        // Above the frame and above every window that came to the front meanwhile.
        var children = layer.getChildren();
        if (children.get(children.size() - 1) != (face == null ? card : tail)) {
            if (face != null) face.toFront();
            card.toFront();
            if (face != null) tail.toFront();
        }
        card.applyCss();
        if (face != null) {
            place(desk);
            return;
        }
        double wide = added == null ? WIDTH : Math.max(WIDTH, Math.min(WIDEST, card.snappedLeftInset() + added.prefWidth(-1) + card.snappedRightInset()));
        double width = Math.min(wide, scene.getWidth() - 2 * EDGE), height = card.prefHeight(width);
        double[] at = put != null ? put : best(width, height);
        // The settings may leave no more than a strip of a small window: then the card gets narrower instead of lying behind them.
        double strip = put == null && added == null && covered(at, width, height) ? Math.min(width, strip()) : 0;
        if (strip >= NARROWEST) {
            width = strip;
            height = card.prefHeight(width);
            at = best(width, height);
        }
        Bounds here = standing(at, width, height);
        put(here.getMinX(), here.getMinY(), width, height);
    }

    private void put(double x, double y, double width, double height) {
        var here = layer.sceneToLocal(x, y);
        if (Math.abs(card.getLayoutX() - here.getX()) < 0.5 && Math.abs(card.getLayoutY() - here.getY()) < 0.5
                && Math.abs(card.getWidth() - width) < 0.5 && Math.abs(card.getHeight() - height) < 0.5) return;
        card.resizeRelocate(here.getX(), here.getY(), width, height);
        card.layout();
    }

    // ── The board ──────────────────────────────────────────────

    /** @param speaks who stands beside the words from now on; null puts the card beside the windows again */
    private void board(ImageView speaks) {
        // What it is about stands above the first words.
        boolean titled = speaks != null && player.now().step() == 1 && !title.getText().isBlank();
        if (!titled) card.getChildren().remove(title);
        else if (title.getParent() == null) card.getChildren().add(0, title);
        if (speaks == face) return;
        if (face != null) layer.getChildren().removeAll(face, tail);
        face = speaks;
        mark(card, "on-board", face != null);
        place = -1;
        stood = null;
        if (face == null) return;
        face.setManaged(false);
        face.setMouseTransparent(true);
        AdvisorMark.of(face);
        layer.getChildren().addAll(face, tail);
        for (Node appears : List.of(face, tail, card)) appear(appears, 260, 0);
    }

    private static FadeTransition appear(Node node, double millis, double after) {
        node.setOpacity(0);
        FadeTransition fade = new FadeTransition(Duration.millis(millis), node);
        fade.setDelay(Duration.millis(after));
        fade.setToValue(1);
        fade.play();
        return fade;
    }

    private void arrive() {
        if (coming == null) return;
        coming.stop();
        coming = null;
        card.setOpacity(1);
    }

    /**
     * The speaker on the left, the words on the right, both in the middle of the desk. The speaker keeps their place and
     * size from step to step; only the card grows and shrinks around the same line.
     */
    private void place(Bounds desk) {
        double room = desk.getWidth() - 2 * MARGIN, high = desk.getHeight() - 2 * MARGIN;
        double size = Math.min(SPEAKER, Math.min(room * 0.34, high * 0.7));
        boolean seen = size >= SMALLEST_SPEAKER;
        double beside = seen ? size + BESIDE : 0;
        double width = Math.min(BOARD, room - beside), height = card.prefHeight(width);
        double left = desk.getMinX() + (desk.getWidth() - beside - width) / 2, middle = desk.getMinY() + desk.getHeight() / 2;
        // A picture too tall for the desk gets smaller with the card.
        double narrow = width;
        while (height > high && narrow > WIDTH) {
            narrow -= 30;
            height = card.prefHeight(narrow);
        }
        put(left + beside, middle - Math.min(height, high) / 2, narrow, Math.min(height, high));
        face.setVisible(seen);
        tail.setVisible(seen);
        if (!seen) return;
        var corner = layer.sceneToLocal(left, middle - size / 2);
        face.setFitWidth(size);
        face.setFitHeight(size);
        face.relocate(corner.getX(), corner.getY());
        // At the height of the mouth, or as close to it as the card goes.
        double mouth = Math.max(card.getLayoutY() + 26, Math.min(corner.getY() + size * 0.56, card.getLayoutY() + card.getHeight() - 26));
        tail.relocate(card.getLayoutX() - 12, mouth - 9);
    }

    /** The point of a speech bubble: its area covers the card's edge, its line goes on from there. */
    private static Group tail() {
        Polygon area = new Polygon(14, 0, 0, 9, 14, 18);
        area.getStyleClass().add("step-tail");
        Polyline line = new Polyline(12.5, 0.8, 0, 9, 12.5, 17.2);
        line.getStyleClass().add("step-tail-line");
        Group whole = new Group(area, line);
        whole.setManaged(false);
        whole.setMouseTransparent(true);
        whole.getStylesheets().add(StepCard.class.getResource("/demo/ui/fx/present.css").toExternalForm());
        AdvisorMark.of(whole);
        return whole;
    }

    private void enter(Scene wanted) {
        if (!(wanted.getRoot() instanceof Pane root)) return;
        scene = wanted;
        layer = root;
        root.getChildren().add(card);
        scene.addPostLayoutPulseListener(follow);
        window = scene.getWindow();
        if (window != null) window.addEventHandler(WindowEvent.WINDOW_HIDDEN, windowGone);
        if (steered) for (Scene keys : keys()) keys.addEventHandler(KeyEvent.KEY_PRESSED, escape);
    }

    private void leave() {
        if (scene == null) return;
        scene.removePostLayoutPulseListener(follow);
        if (window != null) window.removeEventHandler(WindowEvent.WINDOW_HIDDEN, windowGone);
        for (Scene keys : keys()) keys.removeEventHandler(KeyEvent.KEY_PRESSED, escape);
        board(null);
        arrive();
        layer.getChildren().remove(card);
        scene = null;
        layer = null;
        window = null;
    }

    /** Where Esc ends the tour: beside the card the user may still be writing to the advisor in the main window. */
    private Set<Scene> keys() {
        Set<Scene> keys = new HashSet<>(List.of(scene));
        if (Stagehand.get().scene() != null) keys.add(Stagehand.get().scene());
        return keys;
    }

    /** Where the windows are: between the title bar and the bars at the lower edge of the main window. */
    private Bounds desk() {
        Node desk = scene.getRoot().lookup(".perspective-host");
        return desk == null ? new BoundingBox(0, 0, scene.getWidth(), scene.getHeight()) : desk.localToScene(desk.getLayoutBounds());
    }

    private double floor() {
        return desk().getMaxY();
    }

    /** The window the frame is in when it is hardly wider than the card, which would hide all of it; null for one with room for both. */
    private Bounds narrow() {
        Node target = Spotlight.get().target(), window = target == null ? null : Stagehand.frame(target);
        Bounds place = window == null || window.getScene() != scene ? null : window.localToScene(window.getLayoutBounds());
        return place != null && place.getWidth() < 1.7 * WIDTH ? place : null;
    }

    /** The window the user has to do something in, so that it stays free; null while they have nothing to do. */
    private Bounds work() {
        Step step = player.now().what();
        String window = step.until().task() ? step.window() : "";
        return window.isEmpty() || Stagehand.program(window) ? null : Stagehand.get().place(window, scene);
    }

    /** The place beside the frame that hides the least of what matters. */
    private double[] best(double width, double height) {
        Bounds frame = Spotlight.get().bounds(), work = work(), narrow = narrow(), desk = desk();
        double sceneWidth = scene.getWidth(), sceneHeight = desk.getMaxY();
        Bounds bar = new BoundingBox(0, 0, sceneWidth, desk.getMinY());
        List<double[]> places = new ArrayList<>();
        if (stood != null) places.add(stood);
        if (frame != null) {
            double centreX = frame.getCenterX() - width / 2, centreY = frame.getCenterY() - height / 2;
            places.add(new double[] {centreX, frame.getMaxY() + GAP});
            places.add(new double[] {frame.getMaxX() + GAP, centreY});
            places.add(new double[] {frame.getMinX() - width - GAP, centreY});
            places.add(new double[] {centreX, frame.getMinY() - height - GAP});
            if (narrow != null) {
                places.add(new double[] {narrow.getMaxX() + GAP, centreY});
                places.add(new double[] {narrow.getMinX() - width - GAP, centreY});
            }
        }
        double bottom = sceneHeight - height - 16, right = sceneWidth - width - 24;
        places.add(new double[] {(sceneWidth - width) / 2, bottom});
        places.add(new double[] {24, bottom});
        places.add(new double[] {right, bottom});
        places.add(new double[] {24, 60});
        places.add(new double[] {right, 60});
        if (work != null) {
            double y = (frame == null ? work : frame).getCenterY() - height / 2;
            places.add(new double[] {work.getMaxX() + GAP, y});
            places.add(new double[] {work.getMinX() - width - GAP, y});
        }
        List<Bounds> above = above();
        for (Bounds other : above) {
            places.add(new double[] {other.getCenterX() - width / 2, other.getMaxY() + GAP});
            places.add(new double[] {other.getMaxX() + GAP, other.getMinY()});
            places.add(new double[] {other.getMinX() - width - GAP, other.getMinY()});
            double below = frame == null ? 60 : frame.getMaxY() + GAP, over = frame == null ? bottom : frame.getMinY() - height - GAP;
            for (double x : new double[] {other.getMinX() - width - EDGE, other.getMaxX() + EDGE}) {
                places.add(new double[] {x, below});
                places.add(new double[] {x, over});
            }
        }
        Node advisors = scene.getRoot().lookup(".advisors");
        Bounds advisor = advisors == null || !seen(advisors) ? null : advisors.localToScene(advisors.getLayoutBounds());
        int best = 0;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < places.size(); i++) {
            Bounds here = standing(places.get(i), width, height);
            double hides = 10 * common(here, frame) + 2 * common(here, advisor) + 2 * common(here, bar) + 0.4 * common(here, work) + common(here, narrow);
            for (Bounds other : above) hides += 10 * common(here, other);
            // Near the frame it is read without searching for it.
            if (frame != null) hides += 25 * Math.hypot(here.getCenterX() - frame.getCenterX(), here.getCenterY() - frame.getCenterY());
            else if (work != null) hides += 8 * apart(here, work);
            if (i == place) hides -= 6_000;
            if (hides < least) {
                least = hides;
                best = i;
            }
        }
        place = best;
        return places.get(best);
    }

    /** Where the card stands when it is put there: always inside the window. */
    private Bounds standing(double[] at, double width, double height) {
        return new BoundingBox(clamp(at[0], EDGE, scene.getWidth() - width - EDGE), clamp(at[1], EDGE, floor() - height - EDGE), width, height);
    }

    private boolean covered(double[] at, double width, double height) {
        Bounds here = standing(at, width, height);
        return above().stream().anyMatch(other -> common(here, other) > 0);
    }

    /** How wide the card can be beside everything that lies over this window. */
    private double strip() {
        double left = scene.getWidth(), right = 0;
        for (Bounds other : above()) {
            left = Math.min(left, other.getMinX());
            right = Math.max(right, other.getMaxX());
        }
        return Math.max(left, scene.getWidth() - right) - 2 * EDGE;
    }

    /** What lies over the windows and is to be read as well: an open menu, the hits of a search, the settings, the cards of the notices. */
    private List<Bounds> above() {
        List<Bounds> above = new ArrayList<>();
        Window own = scene.getWindow();
        for (Window other : Window.getWindows()) {
            boolean over = other instanceof ContextMenu || Stagehand.hits(other) || other instanceof Stage stage && stage.getOwner() == own;
            if (!over || !other.isShowing() || own == null) continue;
            above.add(new BoundingBox(other.getX() - own.getX() - scene.getX(), other.getY() - own.getY() - scene.getY(), other.getWidth(), other.getHeight()));
        }
        Node notices = scene.getRoot().lookup(".notice-cards");
        if (notices != null && seen(notices) && notices.getLayoutBounds().getHeight() > 1) above.add(notices.localToScene(notices.getLayoutBounds()));
        return above;
    }

    static boolean seen(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (!at.isVisible()) return false;
        }
        return true;
    }

    private static double common(Bounds one, Bounds other) {
        if (other == null) return 0;
        double width = Math.min(one.getMaxX(), other.getMaxX()) - Math.max(one.getMinX(), other.getMinX());
        double height = Math.min(one.getMaxY(), other.getMaxY()) - Math.max(one.getMinY(), other.getMinY());
        return width <= 0 || height <= 0 ? 0 : width * height;
    }

    /** How much room is between two places. */
    private static double apart(Bounds one, Bounds other) {
        return Math.hypot(Math.max(0, Math.max(one.getMinX() - other.getMaxX(), other.getMinX() - one.getMaxX())),
                Math.max(0, Math.max(one.getMinY() - other.getMaxY(), other.getMinY() - one.getMaxY())));
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(value, Math.max(low, high)));
    }
}
