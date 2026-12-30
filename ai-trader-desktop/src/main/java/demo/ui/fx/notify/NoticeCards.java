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
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * The cards at the lower right of the main window, the newest at the bottom. They lie above everything else and take
 * the mouse only where a card is. Passing ones leave by themselves, but not while the mouse rests on the cards or
 * the program is behind another one: nobody could have read them then. With more than fit, the older ones wait
 * behind a line that opens the history.
 */
final class NoticeCards extends Pane {
    static final int MOST = 4;
    private static final double EDGE = 12, GAP = 8;
    /** The strip of symbols at the right edge of the window; it stays free. */
    private static final double RAIL = 34;

    /** One card and the time it has left; {@code leaving} is null for one that stays. */
    private record Shown(NoticeCard card, PauseTransition leaving) {
    }

    private final VBox stack = new VBox(GAP);
    private final Button more = new Button();
    /** Every card that is up, the oldest first; the last ones are visible. */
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
        getChildren().add(stack);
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
        all.add(shown);
        arrange();
        if (known == null) slideIn(card);
        timing();
    }

    /** What a card says now that more is known; nothing happens when it is not up. */
    void amend(Notice notice) {
        Shown shown = find(notice.id());
        if (shown != null) shown.card().amend(notice);
    }

    /** Takes a card away; nothing happens when it is not up. */
    void remove(String id) {
        Shown shown = find(id);
        if (shown == null) return;
        if (shown.leaving() != null) shown.leaving().stop();
        all.remove(shown);
        arrange();
        timing();
    }

    void clear() {
        for (Shown shown : all) if (shown.leaving() != null) shown.leaving().stop();
        all.clear();
        arrange();
    }

    /** The notices whose cards are up, the oldest first. */
    List<Notice> notices() {
        return all.stream().map(shown -> shown.card().notice()).toList();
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
        List<Node> next = new ArrayList<>();
        int hidden = Math.max(0, all.size() - MOST);
        if (hidden > 0) {
            more.setText(hidden == 1 ? "1 weitere" : hidden + " weitere");
            next.add(more);
        }
        for (Shown shown : all.subList(hidden, all.size())) next.add(shown.card());
        if (!next.equals(stack.getChildren())) stack.getChildren().setAll(next);
        requestLayout();
    }

    /** A passing card's time runs while it can be read and is not being read. */
    private void timing() {
        for (Shown shown : all) {
            if (shown.leaving() == null) continue;
            if (inFront && !stack.isHover()) shown.leaving().play();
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
