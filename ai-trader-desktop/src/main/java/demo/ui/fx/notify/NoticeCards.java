package demo.ui.fx.notify;

import com.aresstack.aitrader.application.notify.Notice;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.DoubleSupplier;

/**
 * The cards at the lower right of the main window, the newest at the bottom. They lie above everything else and take
 * the mouse only where a card is. Passing ones leave by themselves, but not while the mouse rests on the cards or
 * the program is behind another one: nobody could have read them then.
 *
 * <p>They cover what the user works with, so they never take more than a part of the window. The newest is always
 * there; the others wait behind a line that opens the history and come up when there is room, first those that want to
 * be confirmed.</p>
 */
final class NoticeCards extends Pane {
    /** So many at once however high the window is, and so much of its height, as long as that is enough for one. */
    static final int MOST = 4;
    private static final double SHARE = 0.36;
    private static final double EDGE = 12, GAP = 8;
    /** The strip of symbols at the right edge of the window; it stays free. */
    private static final double RAIL = 34;

    /** One card and the time it has left; {@code leaving} is null for one that stays. */
    private record Shown(NoticeCard card, PauseTransition leaving) {
        boolean stays() {
            return leaving == null;
        }

        boolean up() {
            return card.isVisible();
        }
    }

    private final VBox stack = new VBox(GAP);
    private final Button more = new Button();
    /** Every card there is, the oldest first, also those that wait for room. */
    private final List<Shown> all = new ArrayList<>();
    private final DoubleSupplier below;
    private final Duration shownFor;
    private boolean inFront = true;

    /**
     * @param below    the height at the lower edge that stays free: the status bar
     * @param shownFor how long a passing card stands
     * @param history  opens the history of the notices
     */
    NoticeCards(DoubleSupplier below, Duration shownFor, Runnable history) {
        this.below = below;
        this.shownFor = shownFor;
        setManaged(false);
        setPickOnBounds(false);
        setId("notice-cards");
        stack.getStyleClass().add("notice-cards");
        stack.setPickOnBounds(false);
        stack.setFillWidth(false);
        stack.setAlignment(javafx.geometry.Pos.BOTTOM_RIGHT);
        stack.hoverProperty().addListener((observable, before, over) -> timing());
        more.getStyleClass().add("notice-more");
        more.setFocusTraversable(false);
        more.setOnAction(event -> history.run());
        more.managedProperty().bind(more.visibleProperty());
        more.setVisible(false);
        stack.getChildren().add(more);
        getChildren().add(stack);
        heightProperty().addListener((observable, before, height) -> arrange());
    }

    /** Puts a card up. One of the same notice is replaced where it stands. */
    void show(NoticeCard card, boolean stays) {
        Shown known = find(card.notice().id());
        if (known != null) {
            if (known.leaving() != null) known.leaving().stop();
            all.remove(known);
        }
        PauseTransition leaving = stays ? null : new PauseTransition(shownFor);
        Shown shown = new Shown(card, leaving);
        if (leaving != null) leaving.setOnFinished(event -> remove(card.notice().id()));
        card.managedProperty().bind(card.visibleProperty());
        all.add(shown);
        arrange();
        if (known == null) slideIn(card);
    }

    /** What a card says now that more is known; nothing happens when it is not there. */
    void amend(Notice notice, String time) {
        Shown shown = find(notice.id());
        if (shown == null) return;
        shown.card().amend(notice, time);
        arrange();
    }

    /** Takes a card away; nothing happens when it is not up. */
    void remove(String id) {
        Shown shown = find(id);
        if (shown == null) return;
        if (shown.leaving() != null) shown.leaving().stop();
        all.remove(shown);
        arrange();
    }

    void clear() {
        for (Shown shown : all) if (shown.leaving() != null) shown.leaving().stop();
        all.clear();
        arrange();
    }

    /** The notices there are cards for, the oldest first, also those that wait for room. */
    List<Notice> notices() {
        return all.stream().map(shown -> shown.card().notice()).toList();
    }

    /** Those of them that are on the screen. */
    List<Notice> up() {
        return all.stream().filter(Shown::up).map(shown -> shown.card().notice()).toList();
    }

    /** Whether the user has the program before them; the time of a passing card runs only then. */
    void inFront(boolean front) {
        if (inFront == front) return;
        inFront = front;
        timing();
    }

    /** Lets a card that still waits to be confirmed catch the eye again. */
    void nudge(String id) {
        Shown shown = find(id);
        if (shown == null) return;
        TranslateTransition nudge = new TranslateTransition(Duration.millis(70), shown.card());
        nudge.setFromX(0);
        nudge.setToX(-7);
        nudge.setAutoReverse(true);
        nudge.setCycleCount(6);
        nudge.play();
    }

    private Shown find(String id) {
        for (Shown shown : all) if (shown.card().notice().id().equals(id)) return shown;
        return null;
    }

    private void arrange() {
        List<Node> cards = new ArrayList<>(List.of(more));
        for (Shown shown : all) cards.add(shown.card());
        if (!cards.equals(stack.getChildren())) stack.getChildren().setAll(cards);
        // How high a card is shows only once it has its styles.
        stack.applyCss();
        Set<Shown> up = fitting();
        for (Shown shown : all) shown.card().setVisible(up.contains(shown));
        int waiting = all.size() - up.size();
        more.setText(waiting == 1 ? "1 weitere" : waiting + " weitere");
        more.setVisible(waiting > 0);
        requestLayout();
        timing();
    }

    /** The newest one, and of the others as many as there is room for: first those that stay, then the newer ones. */
    private Set<Shown> fitting() {
        List<Shown> wanted = new ArrayList<>(all.reversed());
        if (!wanted.isEmpty()) wanted.subList(1, wanted.size()).sort(Comparator.comparing(Shown::stays).reversed());
        Set<Shown> up = new HashSet<>();
        double room = getHeight() * SHARE;
        for (Shown shown : wanted) {
            room -= shown.card().prefHeight(NoticeCard.WIDTH) + GAP;
            if (!up.isEmpty() && (room < 0 || up.size() == MOST)) break;
            up.add(shown);
        }
        return up;
    }

    /** A passing card's time runs while it can be read and is not being read. */
    private void timing() {
        for (Shown shown : all) {
            if (shown.stays()) continue;
            if (inFront && shown.up() && !stack.isHover()) shown.leaving().play();
            else shown.leaving().pause();
        }
    }

    private static void slideIn(NoticeCard card) {
        card.setOpacity(0);
        FadeTransition appear = new FadeTransition(Duration.millis(180), card);
        appear.setToValue(1);
        TranslateTransition slide = new TranslateTransition(Duration.millis(180), card);
        slide.setFromX(28);
        slide.setToX(0);
        slide.setInterpolator(Interpolator.EASE_OUT);
        appear.play();
        slide.play();
    }

    @Override protected void layoutChildren() {
        double width = Math.min(stack.prefWidth(Region.USE_COMPUTED_SIZE), getWidth());
        double height = stack.prefHeight(width);
        stack.resizeRelocate(snapPositionX(Math.max(0, getWidth() - width - EDGE - RAIL)), snapPositionY(getHeight() - below.getAsDouble() - EDGE - height), width, height);
    }
}
