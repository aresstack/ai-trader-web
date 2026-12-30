package demo.ui.fx;

import javafx.scene.Node;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.robot.Robot;
import javafx.stage.Screen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;

/** Store node snapshots under build/ui-preview for visual review. */
public final class UiPreview {
    private UiPreview() {
    }

    public static void write(Node node, String name) {
        write(node.snapshot(null, null), name);
    }

    /** Everything on the screen: also menus and popups, which are windows of their own. On the JavaFX thread. */
    public static void screen(String name) {
        write(new Robot().getScreenCapture(null, Screen.getPrimary().getBounds()), name);
    }

    private static void write(WritableImage image, String name) {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) buffered.setRGB(x, y, reader.getArgb(x, y));
        }
        File directory = new File("build/ui-preview");
        try {
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create " + directory);
            ImageIO.write(buffered, "png", new File(directory, name));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
