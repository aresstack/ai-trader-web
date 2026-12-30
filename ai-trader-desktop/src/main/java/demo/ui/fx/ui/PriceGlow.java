package demo.ui.fx.ui;

import demo.ui.fx.theme.PriceMovement;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Lets a price light up for a moment when a new one comes: in the colour of a rising or a falling price, grey when the same one
 * comes once more. Whether it does is one choice of the user for the whole program, see {@link PriceMovement}. The light lies
 * behind the price; it takes no room and moves nothing.
 */
public final class PriceGlow extends StackPane {
    private static final double BRIGHT = 0.42;
    private static final Duration STANDS = Duration.millis(300), GONE = Duration.millis(1400);

    private final Region light = new Region();
    private final Timeline fading;
    private Object about;
    private BigDecimal last;
    private Instant made;

    /** @param price what shows the price; writing it stays with the owner */
    public PriceGlow(Node price) {
        getStyleClass().add("price-glow");
        light.getStyleClass().add("price-light");
        light.setOpacity(0);
        light.setMouseTransparent(true);
        fading = new Timeline(new KeyFrame(Duration.ZERO, new KeyValue(light.opacityProperty(), BRIGHT)), new KeyFrame(STANDS, new KeyValue(light.opacityProperty(), BRIGHT)),
                new KeyFrame(GONE, new KeyValue(light.opacityProperty(), 0, Interpolator.EASE_OUT)));
        setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        setPickOnBounds(false);
        getChildren().addAll(light, price);
    }

    /**
     * The price that stands there now.
     *
     * @param of   what it is a price of, e.g. the venue; the first price of something else is no movement
     * @param at   when it was made, or null; the same price made later is a new one as well
     */
    public void price(Object of, BigDecimal value, Instant at) {
        boolean same = Objects.equals(about, of) && last != null && value != null;
        int direction = same ? value.compareTo(last) : 0;
        boolean fresh = same && (direction != 0 || !Objects.equals(made, at));
        about = of;
        last = value;
        made = at;
        if (!same) out();
        else if (fresh && PriceMovement.get().glow().lights(direction)) light(direction);
    }

    private void light(int direction) {
        light.getStyleClass().removeAll("up", "down");
        if (direction != 0) light.getStyleClass().add(direction > 0 ? "up" : "down");
        // Nobody sees it in a window that lies in another perspective.
        if (getScene() == null || getScene().getWindow() == null) return;
        fading.playFromStart();
    }

    private void out() {
        fading.stop();
        light.setOpacity(0);
    }

    /** Whether it is lit at the moment. */
    public boolean lit() {
        return fading.getStatus() == Animation.Status.RUNNING;
    }
}
