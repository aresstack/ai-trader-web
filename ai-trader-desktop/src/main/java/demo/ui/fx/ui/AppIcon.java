package demo.ui.fx.ui;

import javafx.collections.ListChangeListener;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The program's icon for every window: main window, undocked panels, dialogs. The pictures
 * live in one resource folder ({@code demo/ui/fx/appicon}); another design is a swap of the
 * files there, nothing else. The sizes up to 24 pixels are a simplified drawing of their own
 * ({@code app-icon-small.svg}), the larger ones come from {@code app-icon.svg}.
 */
public final class AppIcon {
    /** Where the pictures are, on the class path. */
    public static final String FOLDER = "/demo/ui/fx/appicon/";
    /** The sizes shipped; the system picks the one that fits title bar, task bar and window switcher. */
    static final int[] SIZES = {16, 20, 24, 32, 48, 64, 128, 256};
    private static List<Image> images;
    private static boolean installed;

    private AppIcon() {
    }

    /** All sizes, smallest first; empty when the pictures are missing, so a start never fails over an icon. */
    public static synchronized List<Image> images() {
        if (images == null) {
            List<Image> loaded = new ArrayList<>();
            for (int size : SIZES) {
                try (InputStream in = AppIcon.class.getResourceAsStream(FOLDER + "app-icon-" + size + ".png")) {
                    if (in == null) continue;
                    Image image = new Image(in);
                    if (!image.isError()) loaded.add(image);
                } catch (java.io.IOException | RuntimeException ignored) {
                    // A missing or broken size is left out; the others still serve.
                }
            }
            images = List.copyOf(loaded);
        }
        return images;
    }

    /** The same pictures as PNG data by edge length, for the native window integration. */
    public static com.aresstack.aitrader.adapter.windows.IconPictures pictures() {
        java.util.Map<Integer, byte[]> bySize = new java.util.HashMap<>();
        for (int size : SIZES) {
            try (InputStream in = AppIcon.class.getResourceAsStream(FOLDER + "app-icon-" + size + ".png")) {
                if (in != null) bySize.put(size, in.readAllBytes());
            } catch (java.io.IOException ignored) {
                // A size that cannot be read is left out; the others still serve.
            }
        }
        return new com.aresstack.aitrader.adapter.windows.IconPictures(bySize);
    }

    /** Give this window the icon unless it already carries one of its own. */
    public static void apply(Stage stage) {
        if (stage != null && stage.getIcons().isEmpty()) stage.getIcons().addAll(images());
    }

    /** Call once on the FX thread: every window shown from now on gets the icon. */
    public static synchronized void install() {
        if (installed) return;
        installed = true;
        for (Window window : List.copyOf(Window.getWindows())) {
            if (window instanceof Stage stage) apply(stage);
        }
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (Window window : change.getAddedSubList()) {
                    if (window instanceof Stage stage) apply(stage);
                }
            }
        });
    }
}
