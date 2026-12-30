package demo.ui.fx.setup.report;

import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.WindowPicture.Cover;
import demo.ui.fx.setup.report.WindowPicture.Why;
import demo.ui.fx.window.DockWidget;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.ImageView;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.transform.Transform;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Takes the windows of the program as they look now, and finds what in them has to be covered: accounts and logins
 * everywhere, numbers where the window is about the user's money, words where they are part of a conversation, and the
 * securities the user holds or watches. Only the program's own windows, never the rest of the screen.
 *
 * <p>On the JavaFX thread.
 */
final class WindowPictures {
    /** In these windows every number is one of the user's. */
    private static final Set<PanelKind> MONEY = EnumSet.of(PanelKind.PORTFOLIO, PanelKind.ORDER, PanelKind.ORDERS, PanelKind.POSITIONS,
            PanelKind.EVALUATION, PanelKind.JOURNAL, PanelKind.TRADE_PLAN);
    /** A drawing smaller than that is a mark or the course of a day. */
    private static final double DRAWING_WIDTH = 120, DRAWING_HEIGHT = 60;

    /** How much of the texts in a part of the window concerns the user. */
    private enum Reading {
        /** What {@link PersonalData} recognises. */
        ORDINARY,
        /** Every number, and what the rows of a table are about. */
        NUMBERS,
        ALL
    }

    private final PersonalData data;
    private List<Cover> covers = new ArrayList<>();

    private WindowPictures(PersonalData data) {
        this.data = data;
    }

    /** @param main the main window, which comes first; the others follow as they were opened */
    static List<WindowPicture> take(Stage main, PersonalData data) {
        List<Stage> open = Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(stage -> stage.isShowing() && !stage.isIconified() && stage.getScene() != null && stage.getScene().getWidth() > 1)
                .sorted(Comparator.comparing(stage -> stage != main)).toList();
        List<WindowPicture> pictures = new ArrayList<>();
        for (Stage stage : open) {
            try {
                pictures.add(new WindowPictures(data).take(stage, stage == main ? "Hauptfenster" : name(stage)));
            } catch (RuntimeException broken) {
                // A window that cannot be painted may be the very reason for the report.
                Logger.getLogger(WindowPictures.class.getName()).log(Level.WARNING, "No picture of a window", broken);
            }
        }
        return pictures;
    }

    private static String name(Stage stage) {
        return stage.getTitle() == null || stage.getTitle().isBlank() ? "Fenster" : stage.getTitle().strip();
    }

    private WindowPicture take(Stage stage, String title) {
        Scene scene = stage.getScene();
        double width = scene.getWidth(), height = scene.getHeight(), scale = stage.getOutputScaleX();
        SnapshotParameters parameters = new SnapshotParameters();
        parameters.setTransform(Transform.scale(scale, scale));
        // The window alone, without what reaches beyond its edges.
        parameters.setViewport(new Rectangle2D(0, 0, width * scale, height * scale));
        parameters.setFill(scene.getFill() == null ? Color.TRANSPARENT : scene.getFill());
        var image = scene.getRoot().snapshot(parameters, null);
        look(scene.getRoot(), Reading.ORDINARY, new Rectangle2D(0, 0, width, height));
        return new WindowPicture(title, image, width, height, covers);
    }

    /** @param visible the part of the window this node can be seen in: a table shows no more than its own area */
    private void look(Node node, Reading around, Rectangle2D visible) {
        if (!node.isVisible() || node.getOpacity() == 0) return;
        Rectangle2D seen = visible;
        if (node.getClip() != null) seen = common(node.localToScene(node.getClip().getBoundsInParent()), seen);
        if (seen == null) return;
        if (node instanceof DockWidget || node.getStyleClass().contains("notice-card")) behind(node, seen);
        Reading reading = reading(node, around);
        for (Bounds place : Confidential.places(node)) cover(node.localToScene(place), seen, Why.MONEY);
        for (Bounds place : Confidential.names(node)) cover(node.localToScene(place), seen, Why.SECURITY);
        if ((node instanceof Canvas || node instanceof ImageView) && reading != Reading.ORDINARY) {
            Bounds drawing = node.localToScene(node.getLayoutBounds());
            if (drawing.getWidth() >= DRAWING_WIDTH && drawing.getHeight() >= DRAWING_HEIGHT) cover(drawing, seen, Why.MONEY);
        } else if (node instanceof Text text) {
            Why why = why(text.getText(), reading, false);
            if (why != null) cover(text.localToScene(text.getLayoutBounds()), seen, why);
        } else if (node instanceof TextInputControl field) {
            Why why = why(field.getText(), reading, false);
            // What it is an amount of stands behind the field.
            if (why == null && data.limit(field.getText() + " €")) why = Why.MONEY;
            // Beside the user's money stands what the user thinks of it, also of a security.
            if (reading == Reading.NUMBERS && (why == null || why == Why.SECURITY) && field.getText() != null
                    && data.besideNames(field.getText()).chars().anyMatch(Character::isLetter)) why = Why.PRIVATE;
            if (why != null) cover(field.localToScene(field.getLayoutBounds()), seen, why);
        } else if (node instanceof Labeled label) {
            Bounds words = words(label);
            // The field of a closed drop-down is made of a cell, too.
            boolean row = node instanceof IndexedCell<?> && !(node.getParent() instanceof ComboBoxBase<?>);
            Why why = words == null ? null : why(label.getText(), reading, row);
            // "Demo Ind." in a narrow list is not to be found among the names, the window tells what it stands for.
            if (why == null && words != null) why = why(AdvisorMay.words(label), reading, row);
            if (why != null) cover(words, seen, why);
            // Its own words may be cut and say less than the label; the row of a table is a label without any, made of cells.
            for (Node child : label.getChildrenUnmodifiable()) if (!(child instanceof Text)) look(child, reading, seen);
        } else if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) look(child, reading, seen);
        }
    }

    private Reading reading(Node node, Reading around) {
        if (around == Reading.ALL || Confidential.marked(node, data.limited())) return Reading.ALL;
        return node.hasProperties() && node.getProperties().get(PanelKind.class) instanceof PanelKind kind && MONEY.contains(kind) ? Reading.NUMBERS : around;
    }

    /** @param row whether it is a field of a table or a list; in a window about the user's money these name what the user has */
    private Why why(String said, Reading reading, boolean row) {
        if (said == null || said.isBlank()) return null;
        if (reading == Reading.ALL) return Why.PRIVATE;
        if (reading == Reading.NUMBERS && data.besideNames(said).chars().anyMatch(Character::isDigit)) return Why.MONEY;
        if (data.limit(said)) return Why.MONEY;
        if (data.in(said, PersonalData.PRIVATE)) return Why.PRIVATE;
        if (data.in(said, PersonalData.SECURITIES) || row && reading == Reading.NUMBERS) return Why.SECURITY;
        return null;
    }

    /** Where the words of a label stand, it may be much wider than they are; null where it leaves them to a part of its own. */
    private static Bounds words(Labeled label) {
        Bounds found = null;
        for (Node child : label.getChildrenUnmodifiable()) {
            if (child == label.getGraphic() || !(child instanceof Text text) || !text.isVisible() || text.getText().isEmpty()) continue;
            Bounds words = text.localToScene(text.getLayoutBounds());
            found = found == null ? words : around(found, words);
        }
        return found;
    }

    private static Bounds around(Bounds one, Bounds other) {
        double left = Math.min(one.getMinX(), other.getMinX()), top = Math.min(one.getMinY(), other.getMinY());
        return new BoundingBox(left, top, Math.max(one.getMaxX(), other.getMaxX()) - left, Math.max(one.getMaxY(), other.getMaxY()) - top);
    }

    private void cover(Bounds place, Rectangle2D seen, Why why) {
        Rectangle2D area = common(new BoundingBox(place.getMinX() - 1, place.getMinY(), place.getWidth() + 2, place.getHeight()), seen);
        if (area != null) covers.add(new Cover(area, why));
    }

    /** Windows of the middle lie on each other, and a notice on all of them: nothing is covered where what is behind cannot be seen. */
    private void behind(Node window, Rectangle2D seen) {
        Rectangle2D above = common(window.localToScene(window.getLayoutBounds()), seen);
        if (above == null || covers.isEmpty()) return;
        List<Cover> left = new ArrayList<>();
        for (Cover cover : covers) for (Rectangle2D part : WindowPicture.without(cover.area(), above)) left.add(new Cover(part, cover.why()));
        covers = left;
    }

    /** What two areas share, null where they do not meet. */
    private static Rectangle2D common(Bounds one, Rectangle2D other) {
        double left = Math.max(one.getMinX(), other.getMinX()), top = Math.max(one.getMinY(), other.getMinY());
        double right = Math.min(one.getMaxX(), other.getMaxX()), bottom = Math.min(one.getMaxY(), other.getMaxY());
        return right - left < 0.5 || bottom - top < 0.5 ? null : new Rectangle2D(left, top, right - left, bottom - top);
    }
}
