package demo.ui.fx.header;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * Small flags, painted in code: no image files and no fonts, so they look the same on every system.
 * At this size a flag is a sign, not a faithful drawing: the stripes and stars are fewer than the real ones.
 */
final class FlagIcon {
    enum Flag {UNITED_STATES, EURO_AREA}

    static final double WIDTH = 18;
    static final double HEIGHT = 12;

    private FlagIcon() {
    }

    static Canvas of(Flag flag) {
        Canvas canvas = new Canvas(WIDTH, HEIGHT);
        GraphicsContext g = canvas.getGraphicsContext2D();
        if (flag == Flag.UNITED_STATES) unitedStates(g);
        else euroArea(g);
        // A faint frame keeps a flag with a light edge apart from a light title bar.
        g.setStroke(Color.color(0, 0, 0, 0.35));
        g.setLineWidth(1);
        g.strokeRect(0.5, 0.5, WIDTH - 1, HEIGHT - 1);
        return canvas;
    }

    private static void unitedStates(GraphicsContext g) {
        g.setFill(Color.WHITE);
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setFill(Color.web("#b22234"));
        double stripe = HEIGHT / 7;
        for (int k = 0; k < 7; k += 2) g.fillRect(0, k * stripe, WIDTH, stripe);
        g.setFill(Color.web("#3c3b6e"));
        g.fillRect(0, 0, 8, stripe * 4);
        g.setFill(Color.WHITE);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) g.fillRect(1.5 + column * 2.5, 1.2 + row * 2, 1, 1);
        }
    }

    private static void euroArea(GraphicsContext g) {
        g.setFill(Color.web("#003399"));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setFill(Color.web("#ffcc00"));
        for (int star = 0; star < 12; star++) {
            double angle = Math.toRadians(star * 30);
            g.fillOval(WIDTH / 2 + Math.sin(angle) * 3.7 - 0.8, HEIGHT / 2 - Math.cos(angle) * 3.7 - 0.8, 1.6, 1.6);
        }
    }
}
