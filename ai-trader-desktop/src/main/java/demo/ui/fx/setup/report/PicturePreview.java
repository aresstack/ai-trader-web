package demo.ui.fx.setup.report;

import demo.ui.fx.setup.report.WindowPicture.Cover;
import demo.ui.fx.setup.report.WindowPicture.Why;
import javafx.beans.value.ObservableBooleanValue;
import javafx.collections.ListChangeListener;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;

/**
 * The picture of a window as it goes into the file. The wheel brings it nearer to where the mouse is, the right button
 * moves it. What is drawn over with the left one is covered, a click on a covered place shows it again.
 */
final class PicturePreview extends Region {
    /** One notch of the wheel. */
    private static final double STEP = 1.2, NOTCH = 40;
    private static final double NEAREST = 4;
    /** Shorter than that, on the screen, the hand has only trembled while clicking. */
    private static final double LEAST = 4;

    private final WindowPicture picture;
    private final ObservableBooleanValue withoutSecurities;
    private final Group covers = new Group();
    private final Rectangle drawn = new Rectangle();
    private final Scale scale = new Scale(1, 1);
    private final Translate place = new Translate();
    /** Shows the whole picture, whatever size this has. */
    private boolean whole = true;
    /** Where the left button was pressed, in points of the window. */
    private Point2D pressed;
    /** Where the right button was last, here. */
    private Point2D held;

    PicturePreview(WindowPicture picture, ObservableBooleanValue withoutSecurities) {
        this.picture = picture;
        this.withoutSecurities = withoutSecurities;
        getStyleClass().add("report-picture");
        ImageView view = new ImageView(picture.image());
        view.setFitWidth(picture.width());
        view.setFitHeight(picture.height());
        view.setSmooth(true);
        view.setCursor(Cursor.CROSSHAIR);
        covers.setCursor(Cursor.HAND);
        Tooltip.install(covers, new Tooltip("Abgedeckt, auch in der Datei. Klick: aufdecken"));
        drawn.setVisible(false);
        drawn.setMouseTransparent(true);
        drawn.getStyleClass().add("report-drawn");
        Group sheet = new Group(view, covers, drawn);
        sheet.getTransforms().addAll(place, scale);
        getChildren().add(sheet);
        setMinSize(0, 0);
        Rectangle inside = new Rectangle();
        inside.widthProperty().bind(widthProperty());
        inside.heightProperty().bind(heightProperty());
        setClip(inside);
        setOnScroll(event -> {
            nearer(event.getX(), event.getY(), Math.pow(STEP, event.getDeltaY() / NOTCH));
            event.consume();
        });
        setOnMousePressed(this::press);
        setOnMouseDragged(this::drag);
        setOnMouseReleased(this::release);
        picture.covers().addListener((ListChangeListener<Cover>) change -> cover());
        withoutSecurities.addListener((observable, before, now) -> cover());
        cover();
    }

    private void cover() {
        covers.getChildren().setAll(picture.covers().stream().filter(cover -> cover.holds(withoutSecurities.get())).map(cover -> {
            Rectangle area = new Rectangle(cover.area().getMinX(), cover.area().getMinY(), cover.area().getWidth(), cover.area().getHeight());
            area.setFill(Color.rgb(WindowPicture.GREY.getRed(), WindowPicture.GREY.getGreen(), WindowPicture.GREY.getBlue()));
            area.getStyleClass().add("report-cover");
            return area;
        }).toList());
    }

    // ── How near ───────────────────────────────────────────────

    /** As large as it fits, never larger than it was on the screen. */
    private double fitting() {
        return Math.max(0.01, Math.min(1, Math.min(getWidth() / picture.width(), getHeight() / picture.height())));
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        if (whole || scale.getX() < fitting()) scale(fitting());
        settle();
    }

    private void nearer(double x, double y, double factor) {
        double before = scale.getX(), after = Math.max(fitting(), Math.min(NEAREST, before * factor));
        whole = after <= fitting();
        scale(after);
        place.setX(x - (x - place.getX()) * after / before);
        place.setY(y - (y - place.getY()) * after / before);
        settle();
    }

    private void scale(double value) {
        scale.setX(value);
        scale.setY(value);
    }

    /** In the middle where there is room; otherwise no edge of the picture comes inside. */
    private void settle() {
        place.setX(settled(place.getX(), picture.width() * scale.getX(), getWidth()));
        place.setY(settled(place.getY(), picture.height() * scale.getY(), getHeight()));
    }

    private static double settled(double at, double size, double room) {
        return size <= room ? Math.round((room - size) / 2) : Math.max(room - size, Math.min(0, at));
    }

    // ── Mouse ──────────────────────────────────────────────────

    /** The place in the window that lies here, the nearest one from outside the picture. */
    private Point2D inWindow(double x, double y) {
        return new Point2D(Math.max(0, Math.min(picture.width(), (x - place.getX()) / scale.getX())),
                Math.max(0, Math.min(picture.height(), (y - place.getY()) / scale.getY())));
    }

    private void press(MouseEvent event) {
        if (event.getButton() == MouseButton.PRIMARY) pressed = inWindow(event.getX(), event.getY());
        else held = new Point2D(event.getX(), event.getY());
        event.consume();
    }

    private void drag(MouseEvent event) {
        if (held != null) {
            place.setX(place.getX() + event.getX() - held.getX());
            place.setY(place.getY() + event.getY() - held.getY());
            settle();
            held = new Point2D(event.getX(), event.getY());
        } else if (pressed != null) {
            Rectangle2D area = area(pressed, inWindow(event.getX(), event.getY()));
            drawn.setX(area.getMinX());
            drawn.setY(area.getMinY());
            drawn.setWidth(area.getWidth());
            drawn.setHeight(area.getHeight());
            drawn.setStrokeWidth(1 / scale.getX());
            drawn.setVisible(Math.max(area.getWidth(), area.getHeight()) * scale.getX() >= LEAST);
        }
        event.consume();
    }

    private void release(MouseEvent event) {
        Point2D from = pressed;
        pressed = null;
        held = null;
        drawn.setVisible(false);
        event.consume();
        if (from == null || event.getButton() != MouseButton.PRIMARY) return;
        Rectangle2D area = area(from, inWindow(event.getX(), event.getY()));
        double least = LEAST / scale.getX();
        if (area.getWidth() >= least && area.getHeight() >= least) picture.covers().add(new Cover(area, Why.CHOSEN));
        else if (area.getWidth() < least && area.getHeight() < least) uncover(from);
    }

    /** Whatever covers this place goes, so that one sees it afterwards. */
    private void uncover(Point2D at) {
        picture.covers().removeIf(cover -> cover.holds(withoutSecurities.get()) && cover.area().contains(at));
    }

    private static Rectangle2D area(Point2D one, Point2D other) {
        double left = Math.min(one.getX(), other.getX()), top = Math.min(one.getY(), other.getY());
        return new Rectangle2D(left, top, Math.max(one.getX(), other.getX()) - left, Math.max(one.getY(), other.getY()) - top);
    }
}
