package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/**
 * The picture of an advisor: its portrait in a ring of the advisor's colour. The portraits lie beside this class
 * as {@code <id>.png} (the face, for the small round pictures) and {@code <id>-large.png} (head and shoulders,
 * for a larger view). An advisor without a portrait gets a drawn figure, head and shoulders in its colour with
 * the sign of the field on the chest.
 */
public final class AdvisorPortrait {
    private AdvisorPortrait() {
    }

    /** The colour an advisor is recognised by, on the tab, the portrait and the speech bubbles. */
    public static Color colour(Advisor advisor) {
        return switch (advisor.id()) {
            case Advisor.POLITICS -> Color.web("#c9703c");
            case Advisor.TRADE -> Color.web("#35a882");
            case Advisor.RESEARCH -> Color.web("#5fa8e6");
            default -> Color.web("#9aa4b1");
        };
    }

    /**
     * The colour of the area behind the advisor's large portrait. It is the colour the portrait itself fades
     * into at its edge, so the picture has no visible border on it.
     */
    public static Color backdrop(Advisor advisor) {
        return switch (advisor.id()) {
            case Advisor.POLITICS -> Color.web("#9c5d1e");
            case Advisor.TRADE -> Color.web("#264f48");
            case Advisor.RESEARCH -> Color.web("#3a546e");
            default -> colour(advisor).deriveColor(0, 0.8, 0.5, 1);
        };
    }

    /**
     * The advisor's surroundings, where one meets it: {@code <id>-scene.jpg} or {@code <id>-scene.png} beside the
     * portraits, or null while there is no such picture.
     */
    public static Image scene(Advisor advisor) {
        Image image = PICTURES.computeIfAbsent(advisor.id() + "-scene", name -> {
            Image jpg = load(name, 0, ".jpg");
            return jpg == NONE ? load(name, 0, ".png") : jpg;
        });
        return image == NONE ? null : image;
    }

    /** The largest factor a screen scales by that the small pictures are still sharp at. */
    private static final double SCREEN_SCALE = 3;
    private static final java.util.Map<String, Image> PICTURES = new java.util.concurrent.ConcurrentHashMap<>();

    /** @param size edge length of the square the portrait fills */
    public static Node of(Advisor advisor, double size) {
        Image face = picture(advisor.id(), size);
        if (face == null) return drawn(advisor, size);
        ImageView view = new ImageView(face);
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setSmooth(true);
        view.setClip(new Circle(size / 2, size / 2, size / 2));
        // The ring lies inside the square, so the picture has exactly the size asked for.
        double ring = Math.max(1, size / 24);
        Circle rim = new Circle(size / 2, size / 2, size / 2 - ring / 2, Color.TRANSPARENT);
        rim.setStroke(colour(advisor));
        rim.setStrokeWidth(ring);
        return new Group(view, rim);
    }

    /** Head and shoulders of the advisor for a larger view, or null when it has no portrait. */
    public static Image large(Advisor advisor) {
        Image image = PICTURES.computeIfAbsent(advisor.id() + "-large", name -> load(name, 0));
        return image == NONE ? null : image;
    }

    /**
     * The face, scaled once and well to the size it is shown at, since scaling a large picture down while
     * drawing makes a small one coarse.
     */
    private static Image picture(String id, double size) {
        int pixels = (int) Math.ceil(size * SCREEN_SCALE);
        Image image = PICTURES.computeIfAbsent(id + "@" + pixels, key -> load(id, pixels));
        return image == NONE ? null : image;
    }

    private static final Image NONE = new javafx.scene.image.WritableImage(1, 1);

    private static Image load(String name, int pixels) {
        return load(name, pixels, ".png");
    }

    private static Image load(String name, int pixels, String ending) {
        java.net.URL url = AdvisorPortrait.class.getResource(name + ending);
        if (url == null) return NONE;
        Image image = pixels > 0 ? new Image(url.toExternalForm(), pixels, pixels, true, true)
                : new Image(url.toExternalForm());
        return image.isError() ? NONE : image;
    }

    private static Node drawn(Advisor advisor, double size) {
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
            case Advisor.RESEARCH -> "M46 72 L39 80 L46 88 M54 72 L61 80 L54 88";
            default -> "M42 80 L58 80";
        };
    }
}
