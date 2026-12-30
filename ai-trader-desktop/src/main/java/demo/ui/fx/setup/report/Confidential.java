package demo.ui.fx.setup.report;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.util.Callback;

import java.util.List;
import java.util.function.Supplier;

/**
 * Said of a part of a window that tells what concerns the user alone: how much money there is, what the user talked
 * about. In the pictures of a problem report the words and numbers in it are covered. The windows about the user's
 * money need not say it, there every number is covered anyway ({@link WindowPictures}).
 */
public final class Confidential {
    private static final Object WORDS = new Object(), PAINTED = new Object(), NAMES = new Object();

    private Confidential() {
    }

    /** Every text in these parts is covered, now and whatever they show later. */
    public static void mark(Node... parts) {
        mark(true, parts);
    }

    /** The same for parts that concern the user only at times, e.g. while they are about something in the depot. */
    public static void mark(boolean concerns, Node... parts) {
        for (Node part : parts) {
            if (concerns) part.getProperties().put(WORDS, true);
            else if (part.hasProperties()) part.getProperties().remove(WORDS);
        }
    }

    /** The same for one column of a table; call after its cells have got their look. */
    public static <S, T> void mark(TableColumn<S, T> column) {
        Callback<TableColumn<S, T>, TableCell<S, T>> usual = column.getCellFactory();
        column.setCellFactory(shown -> {
            TableCell<S, T> cell = usual.call(shown);
            mark(cell);
            return cell;
        });
    }

    /**
     * For what is painted, where no text can be found.
     *
     * @param places where the picture tells it, in the node's own coordinates; asked on the JavaFX thread
     */
    public static void painted(Node canvas, Supplier<List<Bounds>> places) {
        canvas.getProperties().put(PAINTED, places);
    }

    /** As {@link #painted} for the places that name a security. */
    public static void names(Node canvas, Supplier<List<Bounds>> places) {
        canvas.getProperties().put(NAMES, places);
    }

    static boolean marked(Node node) {
        return node.hasProperties() && node.getProperties().containsKey(WORDS);
    }

    static List<Bounds> places(Node node) {
        return places(node, PAINTED);
    }

    static List<Bounds> names(Node node) {
        return places(node, NAMES);
    }

    @SuppressWarnings("unchecked")
    private static List<Bounds> places(Node node, Object which) {
        if (!node.hasProperties() || !(node.getProperties().get(which) instanceof Supplier<?> places)) return List.of();
        return ((Supplier<List<Bounds>>) places).get();
    }
}
