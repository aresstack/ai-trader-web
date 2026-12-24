package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/**
 * The picture of an advisor: a drawn placeholder, head and shoulders in the advisor's colour with the sign of the
 * field on the chest. Vector shapes, so it is sharp at every size and can be animated later without new assets.
 */
public final class AdvisorPortrait {
    private AdvisorPortrait() {
    }

    /** The colour an advisor is recognised by, on the tab, the portrait and the speech bubbles. */
    public static Color colour(Advisor advisor) {
        return switch (advisor.id()) {
            case Advisor.POLITICS -> Color.web("#c9703c");
            case Advisor.TRADE -> Color.web("#35a882");
            case Advisor.DEVELOPMENT -> Color.web("#5fa8e6");
            default -> Color.web("#9aa4b1");
        };
    }

    /** @param size edge length of the square the portrait fills */
    public static Node of(Advisor advisor, double size) {
        Color colour = colour(advisor);
        Circle plate = new Circle(50, 50, 49, colour.deriveColor(0, 1, 0.32, 1));
        plate.setStroke(colour);
        plate.setStrokeWidth(2);
        SVGPath shoulders = new SVGPath();
        shoulders.setContent("M14 92 C16 70 32 62 50 62 C68 62 84 70 86 92 A49 49 0 0 1 14 92 Z");
        shoulders.setFill(colour.deriveColor(0, 1, 0.62, 1));
        Circle head = new Circle(50, 39, 17, colour.deriveColor(0, 0.55, 1.25, 1));
        SVGPath sign = new SVGPath();
        sign.setContent(sign(advisor));
        sign.setFill(Color.TRANSPARENT);
        sign.setStroke(Color.web("#f3f6fa"));
        sign.setStrokeWidth(2.4);
        sign.setStrokeLineCap(StrokeLineCap.ROUND);
        sign.setStrokeLineJoin(StrokeLineJoin.ROUND);
        Group picture = new Group(plate, shoulders, head, sign);
        picture.setScaleX(size / 100);
        picture.setScaleY(size / 100);
        // A scaled group keeps its unscaled layout size; the wrapper gives the layout the size that is drawn.
        Group sized = new Group(picture);
        return sized;
    }

    /** The sign of the field, drawn on the chest inside the square 38..62 by 70..90. */
    private static String sign(Advisor advisor) {
        return switch (advisor.id()) {
            // A globe: circle, equator and one meridian.
            case Advisor.POLITICS -> "M40 80 A10 10 0 1 0 60 80 A10 10 0 1 0 40 80 M40 80 L60 80 "
                    + "M50 70 C44 75 44 85 50 90 M50 70 C56 75 56 85 50 90";
            // A rising line of prices.
            case Advisor.TRADE -> "M39 88 L46 80 L51 84 L61 72 M55 72 L61 72 L61 78";
            // Angle brackets, as around code.
            case Advisor.DEVELOPMENT -> "M46 72 L39 80 L46 88 M54 72 L61 80 L54 88";
            default -> "M42 80 L58 80";
        };
    }
}
