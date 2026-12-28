package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Tooltip;
import javafx.scene.effect.ColorAdjust;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The staff as a stack of cards: every advisor is a round picture with a place of its own, so each one is always
 * found at the same spot. The chosen advisor is larger and lies in front, the others look out from behind it and
 * are chosen with a click; the nearer a card is to the chosen one, the further up it lies. A change of the chosen
 * advisor is a short movement. Who an advisor is and what to ask it stands in the tooltip of its card, not on the
 * surface. With the keyboard the stack takes the focus and the arrow keys go through the advisors. The stack is
 * small and quiet, sized for a window's title bar: it only chooses, the advisor itself is shown in the window.
 */
public final class AdvisorStack extends Pane {
    /** Edge length of the chosen card; it fits into a title bar. */
    public static final double FRONT = 22;
    /** Edge length of the cards behind it. */
    static final double BACK = 17;
    /** Distance between the centres of two neighbours; about 10 px of a card behind stay free for the mouse. */
    static final double STEP = 15;
    /** How far the centres of the cards behind lie above that of the chosen card. */
    static final double LIFT = 0;
    private static final Duration MOVE = Duration.millis(170);
    private static final double DIMMED = -0.28;

    private final List<Advisor> staff;
    private final List<Card> cards = new ArrayList<>();
    private final Consumer<Advisor> onChoose;
    private Runnable onChosenAgain = () -> { };
    private Timeline moving;
    private int chosen = -1;

    private static final class Card {
        final Group picture;
        /** The picture at the size of the chosen card; shown in front and while the card moves. */
        final Node large;
        /** The picture at the size of a card behind, drawn for that size so it stays fine; shown at rest there. */
        final Node small;
        final ColorAdjust shade = new ColorAdjust();
        final Circle unread;

        Card(Node large, Node small, Circle unread) {
            this.large = large;
            this.small = small;
            this.picture = new Group(large, small);
            this.unread = unread;
        }

        /** At rest behind the chosen card the small picture stands for the scaled-down large one. */
        void rest(boolean front) {
            large.setVisible(front);
            small.setVisible(!front);
            picture.setScaleX(1);
            picture.setScaleY(1);
        }

        /** For a movement the large picture takes over at the size the card has right now. */
        void lift() {
            if (!small.isVisible()) return;
            small.setVisible(false);
            large.setVisible(true);
            picture.setScaleX(BACK / FRONT);
            picture.setScaleY(BACK / FRONT);
        }
    }

    /** @param onChoose told when the user picks another advisor by mouse or keyboard, not for {@link #choose} */
    public AdvisorStack(List<Advisor> staff, Consumer<Advisor> onChoose) {
        this.staff = List.copyOf(staff);
        this.onChoose = onChoose;
        getStyleClass().add("advisor-stack");
        // Between the cards the mouse belongs to what lies below, e.g. a title bar that moves its window.
        setPickOnBounds(false);
        setFocusTraversable(true);
        for (int i = 0; i < this.staff.size(); i++) {
            Advisor advisor = this.staff.get(i);
            int index = i;
            Node small = AdvisorPortrait.of(advisor, BACK);
            small.relocate((FRONT - BACK) / 2, (FRONT - BACK) / 2);
            Circle unread = new Circle(3, AdvisorPortrait.colour(advisor).deriveColor(0, 1, 1.25, 1));
            unread.setId("advisor-unread-" + advisor.id());
            unread.setStroke(Color.web("#1c2028"));
            unread.setStrokeWidth(1.5);
            unread.setMouseTransparent(true);
            unread.setVisible(false);
            unread.setViewOrder(-100);
            Card card = new Card(AdvisorPortrait.of(advisor, FRONT), small, unread);
            Group picture = card.picture;
            picture.setId("advisor-card-" + advisor.id());
            picture.setCursor(Cursor.HAND);
            picture.setAccessibleText(advisor.title() + ". " + advisor.field());
            Tooltip tip = new Tooltip(advisor.title() + "\n" + advisor.field());
            tip.setWrapText(true);
            tip.setMaxWidth(300);
            Tooltip.install(picture, tip);
            picture.setOnMouseClicked(event -> {
                // The click is the card's; the title bar around it must not take it for its own.
                event.consume();
                pick(index);
            });
            picture.setEffect(card.shade);
            cards.add(card);
            getChildren().addAll(picture, unread);
        }
        setOnKeyPressed(event -> {
            if (chosen < 0) return;
            int target = chosen;
            if (event.getCode() == KeyCode.LEFT || event.getCode() == KeyCode.UP) target = chosen - 1;
            else if (event.getCode() == KeyCode.RIGHT || event.getCode() == KeyCode.DOWN) target = chosen + 1;
            else if (event.getCode() == KeyCode.HOME) target = 0;
            else if (event.getCode() == KeyCode.END) target = cards.size() - 1;
            else return;
            event.consume();
            pick(Math.max(0, Math.min(cards.size() - 1, target)));
        });
        double width = FRONT + Math.max(0, cards.size() - 1) * STEP;
        setMinSize(width, FRONT);
        setPrefSize(width, FRONT);
        setMaxSize(width, FRONT);
    }

    private void pick(int index) {
        if (index == chosen) {
            onChosenAgain.run();
            return;
        }
        choose(staff.get(index).id());
        onChoose.accept(staff.get(index));
    }

    /** Run when the user clicks the card that is already in front. */
    public void setOnChosenAgain(Runnable action) {
        onChosenAgain = action == null ? () -> { } : action;
    }

    /** Brings the advisor's card to the front; moves there when the stack is on screen, jumps otherwise. */
    public void choose(String advisorId) {
        int index = indexOf(advisorId);
        if (index < 0 || index == chosen) return;
        boolean first = chosen < 0;
        chosen = index;
        if (moving != null) moving.stop();
        List<KeyValue> targets = new ArrayList<>();
        for (int i = 0; i < cards.size(); i++) {
            Card card = cards.get(i);
            boolean front = i == chosen;
            // The chosen card on top, then by distance from it.
            card.picture.setViewOrder(Math.abs(i - chosen));
            double scale = front ? 1 : BACK / FRONT;
            double shade = front ? 0 : DIMMED;
            double lift = front ? 0 : -LIFT;
            if (first || getScene() == null) {
                card.rest(front);
                card.picture.setTranslateY(lift);
                card.shade.setBrightness(shade);
            } else {
                card.lift();
                targets.add(new KeyValue(card.picture.scaleXProperty(), scale, Interpolator.EASE_BOTH));
                targets.add(new KeyValue(card.picture.scaleYProperty(), scale, Interpolator.EASE_BOTH));
                targets.add(new KeyValue(card.picture.translateYProperty(), lift, Interpolator.EASE_BOTH));
                targets.add(new KeyValue(card.shade.brightnessProperty(), shade, Interpolator.EASE_BOTH));
            }
        }
        if (!targets.isEmpty()) {
            moving = new Timeline(new KeyFrame(MOVE, targets.toArray(KeyValue[]::new)));
            int inFront = chosen;
            moving.setOnFinished(event -> {
                for (int i = 0; i < cards.size(); i++) cards.get(i).rest(i == inFront);
            });
            moving.play();
        }
        cards.get(chosen).unread.setVisible(false);
        requestLayout();
    }

    /** Marks a card behind the chosen one: its advisor said something that has not been read. */
    public void setUnread(String advisorId, boolean unread) {
        int index = indexOf(advisorId);
        if (index < 0) return;
        cards.get(index).unread.setVisible(unread && index != chosen);
    }

    public boolean isUnread(String advisorId) {
        int index = indexOf(advisorId);
        return index >= 0 && cards.get(index).unread.isVisible();
    }

    /** The id of the advisor in front, or null before the first choice. */
    public String chosen() {
        return chosen < 0 ? null : staff.get(chosen).id();
    }

    private int indexOf(String advisorId) {
        for (int i = 0; i < staff.size(); i++) if (staff.get(i).id().equals(advisorId)) return i;
        return -1;
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset();
        double top = snappedTopInset();
        for (int i = 0; i < cards.size(); i++) {
            Card card = cards.get(i);
            Node picture = card.picture;
            double centreX = left + FRONT / 2 + i * STEP;
            double centreY = top + FRONT / 2;
            // Scaling turns around the centre of the picture, so the place is that of the full-size card.
            picture.relocate(centreX - picture.getLayoutBounds().getWidth() / 2,
                    centreY - picture.getLayoutBounds().getHeight() / 2);
            // The mark sits on the side away from the chosen card, where the card is not covered.
            double side = i < chosen ? -1 : 1;
            card.unread.setCenterX(centreX + side * BACK * 0.36);
            card.unread.setCenterY(centreY - LIFT - BACK * 0.36);
        }
    }
}
