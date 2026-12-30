package demo.ui.fx.setup.report;

import javafx.geometry.Bounds;
import javafx.scene.Node;

import java.util.List;
import java.util.function.Supplier;

/**
 * Said of a part of a window that tells what concerns the user alone: how much money there is, what the user talked
 * about. In the pictures of a problem report the words and numbers in it are covered. The windows about the user's
 * money need not say it, there every number is covered anyway ({@link WindowPictures}).
 */
public final class Confidential {
    private static final Object WORDS = new Object(), PAINTED = new Object();

    private Confidential() {
    }

    /** Every text in these parts is covered, now and whatever they show later. */
    public static void mark(Node... parts) {
        for (Node part : parts) part.getProperties().put(WORDS, true);
    }

    /**
     * For what is painted, where no text can be found.
     *
     * @param places where the picture tells it, in the node's own coordinates; asked on the JavaFX thread
     */
    public static void painted(Node canvas, Supplier<List<Bounds>> places) {
        canvas.getProperties().put(PAINTED, places);
    }

    static boolean marked(Node node) {
        return node.hasProperties() && node.getProperties().containsKey(WORDS);
    }

    @SuppressWarnings("unchecked")
    static List<Bounds> places(Node node) {
        if (!node.hasProperties() || !(node.getProperties().get(PAINTED) instanceof Supplier<?> places)) return List.of();
        return ((Supplier<List<Bounds>>) places).get();
    }
}
