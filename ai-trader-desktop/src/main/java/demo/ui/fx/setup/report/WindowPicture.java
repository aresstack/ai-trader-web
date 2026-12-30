package demo.ui.fx.setup.report;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Rectangle2D;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * A window of the program as it looked at one moment, and what of it is covered. The covers lie beside the picture until
 * it is written, so the user can take one away or add another; in the file nothing is left below them.
 */
final class WindowPicture {
    static final Color GREY = new Color(0x80, 0x80, 0x80);

    enum Why {
        /** How much the user has or trades. */
        MONEY,
        /** Which security it is; shown where the user wants securities to be seen. */
        SECURITY,
        /** What was said to an advisor, a login, a number of an account. */
        PRIVATE,
        /** Covered by the user. */
        CHOSEN
    }

    /** @param area in points of the window, from its upper left corner */
    record Cover(Rectangle2D area, Why why) {
        boolean holds(boolean withoutSecurities) {
            return why != Why.SECURITY || withoutSecurities;
        }
    }

    private final String title;
    private final Image image;
    private final double width, height;
    private final ObservableList<Cover> covers = FXCollections.observableArrayList();

    /**
     * @param title  what the window is called
     * @param width  how wide the window is in points; the picture has as many pixels as the screen
     */
    WindowPicture(String title, Image image, double width, double height, List<Cover> covers) {
        this.title = title;
        this.image = image;
        this.width = width;
        this.height = height;
        this.covers.setAll(covers);
    }

    String title() {
        return title;
    }

    Image image() {
        return image;
    }

    double width() {
        return width;
    }

    double height() {
        return height;
    }

    /** To be changed on the JavaFX thread only. */
    ObservableList<Cover> covers() {
        return covers;
    }

    /** Takes what is covered now and writes it later, on any thread. */
    Written written(boolean withoutSecurities) {
        List<Cover> held = covers.stream().filter(cover -> cover.holds(withoutSecurities)).toList();
        return out -> write(held, out);
    }

    /** A picture ready to be written. */
    interface Written {
        void to(OutputStream out) throws IOException;
    }

    private void write(List<Cover> held, OutputStream out) throws IOException {
        int across = (int) image.getWidth(), down = (int) image.getHeight();
        int[] pixels = new int[across * down];
        image.getPixelReader().getPixels(0, 0, across, down, PixelFormat.getIntArgbInstance(), pixels, 0, across);
        BufferedImage picture = new BufferedImage(across, down, BufferedImage.TYPE_INT_RGB);
        picture.setRGB(0, 0, across, down, pixels, 0, across);
        Graphics2D over = picture.createGraphics();
        over.setColor(GREY);
        double scale = across / width;
        for (Cover cover : held) {
            Rectangle2D area = cover.area();
            int left = (int) Math.floor(area.getMinX() * scale), top = (int) Math.floor(area.getMinY() * scale);
            over.fillRect(left, top, (int) Math.ceil(area.getMaxX() * scale) - left, (int) Math.ceil(area.getMaxY() * scale) - top);
        }
        over.dispose();
        if (!ImageIO.write(picture, "png", out)) throw new IOException("no writer for PNG");
    }

    /** The part of an area another one leaves free: up to four rectangles around it. */
    static List<Rectangle2D> without(Rectangle2D area, Rectangle2D above) {
        if (!area.intersects(above)) return List.of(area);
        double left = Math.max(area.getMinX(), above.getMinX()), right = Math.min(area.getMaxX(), above.getMaxX());
        double top = Math.max(area.getMinY(), above.getMinY()), bottom = Math.min(area.getMaxY(), above.getMaxY());
        List<Rectangle2D> rest = new ArrayList<>(4);
        if (top > area.getMinY()) rest.add(new Rectangle2D(area.getMinX(), area.getMinY(), area.getWidth(), top - area.getMinY()));
        if (left > area.getMinX()) rest.add(new Rectangle2D(area.getMinX(), top, left - area.getMinX(), bottom - top));
        if (right < area.getMaxX()) rest.add(new Rectangle2D(right, top, area.getMaxX() - right, bottom - top));
        if (bottom < area.getMaxY()) rest.add(new Rectangle2D(area.getMinX(), bottom, area.getWidth(), area.getMaxY() - bottom));
        return rest;
    }
}
