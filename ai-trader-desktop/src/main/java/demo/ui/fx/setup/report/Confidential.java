package demo.ui.fx.setup.report;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.util.Callback;

import java.util.List;
import java.util.function.Supplier;

/**
 * Said of a part of a window that tells what concerns the user alone: how much money there is, what the user talked
 * about. In the pictures of a problem report the words and numbers in it are covered. The windows about the user's
 * money need not say it, there every number is covered anyway ({@link WindowPictures}).
 */
public final class Confidential {
    private static final Object WORDS = new Object(), STAKE = new Object(), PAINTED = new Object(), NAMES = new Object();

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
        cells(column, WORDS);
    }

    /**
     * For what follows from how much the user puts into one trade, e.g. how many pieces suit the user. It is covered once
     * the user has set that amount in "Mein Handel"; what the program proposes to everybody is no secret.
     */
    public static void stake(Node... parts) {
        for (Node part : parts) part.getProperties().put(STAKE, true);
    }

    /** The same for one column of a table; call after its cells have got their look. */
    public static <S, T> void stake(TableColumn<S, T> column) {
        cells(column, STAKE);
    }

    /** The same for a table whose rows unfold. */
    public static <S, T> void stake(TreeTableColumn<S, T> column) {
        Callback<TreeTableColumn<S, T>, TreeTableCell<S, T>> usual = column.getCellFactory();
        column.setCellFactory(shown -> {
            TreeTableCell<S, T> cell = usual.call(shown);
            cell.getProperties().put(STAKE, true);
            return cell;
        });
    }

    private static <S, T> void cells(TableColumn<S, T> column, Object mark) {
        Callback<TableColumn<S, T>, TableCell<S, T>> usual = column.getCellFactory();
        column.setCellFactory(shown -> {
            TableCell<S, T> cell = usual.call(shown);
            cell.getProperties().put(mark, true);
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

    /** @param stake whether what follows from the user's stake counts */
    static boolean marked(Node node, boolean stake) {
        return node.hasProperties() && (node.getProperties().containsKey(WORDS) || stake && node.getProperties().containsKey(STAKE));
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
