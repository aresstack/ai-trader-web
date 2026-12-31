package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.application.finder.UsualExpectation;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import demo.ui.fx.present.Presentable;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static demo.ui.fx.research.finder.ChartParts.box;
import static demo.ui.fx.research.finder.ChartParts.line;
import static demo.ui.fx.research.finder.ChartParts.text;

/**
 * The share's price so far and, to its right, the time ahead: the target is dragged to where and when the user expects
 * the price, the stop to where he would give up. The pale cone shows how far the price often gets, so that a wish and
 * a likely move can be told apart. The marks are the levels of the product chosen in the list.
 */
final class TargetChart extends Region implements Presentable {
    /** The part of the width that belongs to the past. */
    private static final double PAST = 0.52;
    /** Where the target stands in the time ahead when nothing is being dragged. */
    private static final double TARGET_AT = 0.70;
    private static final double FOOT = 16, HEAD = 4, LINE = ChartParts.TEXT, REACH = 12, EDGE = 5;
    /** So close to the present price the target means: nothing much happens. */
    private static final double MAGNET = 5;
    private static final int CONE_STEPS = 14, SHORTEST = 5;
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM yy", Locale.GERMANY);

    /** A level of a product, e.g. its strike. */
    record Mark(String id, String name, BigDecimal price, boolean end) {
    }

    /** One close of a past day. */
    record Close(LocalDate day, double price) {
    }

    /**
     * Everything there is to draw.
     *
     * @param closes      past closes, oldest first, in {@code currency}; may be empty
     * @param now         present price; the chart stays empty without it
     * @param expectation target, day and stop
     * @param volatility  yearly fluctuation as a fraction, zero when unknown
     */
    record Picture(List<Close> closes, BigDecimal now, Expectation expectation, double volatility, List<Mark> marks, String currency, LocalDate today) {
        Picture {
            closes = List.copyOf(closes);
            marks = List.copyOf(marks);
        }
    }

    /** What the user drags; {@code done} is false while the mouse button is down. */
    interface Aim {
        void target(BigDecimal price, int days, boolean done);

        void stop(BigDecimal price, boolean done);
    }

    private enum Held { NOTHING, TARGET, STOP }

    private final Aim aim;
    private final Rectangle clip = new Rectangle();
    private final javafx.scene.Group drawn = new javafx.scene.Group();
    private final Path course = new Path();
    private final Polygon cone = new Polygon();
    private final Line today = new Line(), level = new Line(), way = new Line(), stopLine = new Line(), stopWay = new Line();
    private final Circle here = new Circle(3), handle = new Circle(6), grip = new Circle(4.5);
    private final Label targetText = text("target-text"), stopText = text("stop-text"), nowText = text("tick"), from = text("tick"), middle = text("tick"), to = text("tick");
    private final List<Line> markLines = new ArrayList<>();
    private final List<Label> markTexts = new ArrayList<>();
    private Picture picture;
    private Held held = Held.NOTHING;
    /** Dragged but not taken over yet. */
    private BigDecimal price, stop;
    private int days;
    /** The scale; it stands still while something is being dragged. */
    private double low, high, span;

    TargetChart(Aim aim) {
        this.aim = aim;
        setId("finder-target-chart");
        getStyleClass().add("target-chart");
        setAccessibleText("Kursziel im Chart");
        course.getStyleClass().add("course");
        cone.getStyleClass().add("cone");
        today.getStyleClass().add("today");
        level.getStyleClass().add("today");
        way.getStyleClass().add("way");
        stopLine.getStyleClass().add("stop-line");
        stopWay.getStyleClass().add("stop-line");
        here.getStyleClass().add("here");
        handle.getStyleClass().add("handle");
        grip.getStyleClass().add("grip");
        drawn.setManaged(false);
        drawn.setMouseTransparent(true);
        drawn.setClip(clip);
        getChildren().addAll(drawn, nowText, from, middle, to, stopText, targetText);
        setMinSize(160, 90);
        setPrefSize(330, 170);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        addEventHandler(MouseEvent.MOUSE_PRESSED, this::press);
        addEventHandler(MouseEvent.MOUSE_DRAGGED, this::drag);
        addEventHandler(MouseEvent.MOUSE_RELEASED, this::release);
        addEventHandler(MouseEvent.MOUSE_MOVED, event -> setCursor(cursor(near(event.getX(), event.getY()))));
        visible(false);
    }

    /** Null empties the chart. What the user is dragging right now is not taken out of his hand. */
    void show(Picture next) {
        if (next != null && next.equals(picture)) return;
        picture = next;
        visible(next != null);
        if (next == null) return;
        if (held == Held.NOTHING) {
            price = next.expectation().target();
            days = next.expectation().days();
            stop = next.expectation().stop();
            scale();
        }
        requestLayout();
    }

    private void visible(boolean on) {
        drawn.setVisible(on);
        for (Label label : List.of(targetText, stopText, nowText, from, middle, to)) label.setVisible(on);
    }

    // ── Scale ───────────────────────────────────────────────────

    /** Everything that matters is in view: the past, the target, the stop and what is usual until the target. */
    private void scale() {
        double now = picture.now().doubleValue();
        double usual = Math.exp(usual(Math.max(SHORTEST, days)));
        low = Math.min(now / usual, price.doubleValue());
        high = Math.max(now * usual, price.doubleValue());
        if (stop != null) {
            low = Math.min(low, stop.doubleValue());
            high = Math.max(high, stop.doubleValue());
        }
        for (Close close : past()) {
            low = Math.min(low, close.price());
            high = Math.max(high, close.price());
        }
        double reach = high - low;
        for (Mark mark : picture.marks()) {
            // A level close by is worth a little room, a far one is not: it would press everything else together.
            double at = mark.price().doubleValue();
            if (at < low && at > low - reach * 0.35) low = at;
            if (at > high && at < high + reach * 0.35) high = at;
        }
        double air = Math.max(high - low, now * 0.02) * 0.09;
        low -= air;
        high += air;
        span = Math.max(SHORTEST, days) / TARGET_AT;
    }

    private double usual(double inDays) {
        return ProductRules.usualMove(picture.volatility() > 0 ? picture.volatility() : UsualExpectation.ASSUMED_VOLATILITY, (int) Math.round(inDays));
    }

    /** About as much of the past as there is time ahead, but never less than three months. */
    private List<Close> past() {
        LocalDate first = picture.today().minusDays(Math.max(90, Math.round(Math.max(SHORTEST, days) * 1.3)));
        return picture.closes().stream().filter(close -> !close.day().isBefore(first)).toList();
    }

    private double nowX() {
        return Math.round(getWidth() * PAST);
    }

    private double x(double day) {
        return nowX() + (getWidth() - nowX()) * day / span;
    }

    private double y(double value) {
        double height = getHeight() - FOOT - HEAD;
        return HEAD + (high - value) / (high - low) * height;
    }

    private double priceAt(double y) {
        double height = getHeight() - FOOT - HEAD;
        return high - (y - HEAD) / height * (high - low);
    }

    // ── Dragging ────────────────────────────────────────────────

    private Held near(double x, double y) {
        if (picture == null) return Held.NOTHING;
        if (Math.hypot(x - x(days), y - y(price.doubleValue())) <= REACH) return Held.TARGET;
        if (stop != null && x >= nowX() && Math.abs(y - y(stop.doubleValue())) <= 5) return Held.STOP;
        return x > nowX() + 3 && y < getHeight() - FOOT ? Held.TARGET : Held.NOTHING;
    }

    private static Cursor cursor(Held what) {
        return switch (what) {
            case TARGET -> Cursor.CROSSHAIR;
            case STOP -> Cursor.V_RESIZE;
            case NOTHING -> Cursor.DEFAULT;
        };
    }

    private void press(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) return;
        held = near(event.getX(), event.getY());
        // A press beside the target takes it there: it is the quickest way to say where the price goes.
        if (held == Held.TARGET && Math.hypot(event.getX() - x(days), event.getY() - y(price.doubleValue())) > REACH) drag(event);
        event.consume();
    }

    private void drag(MouseEvent event) {
        if (held == Held.NOTHING || picture == null) return;
        double now = picture.now().doubleValue();
        double wanted = Math.max(now * 0.02, priceAt(Math.min(Math.max(event.getY(), HEAD), getHeight() - FOOT)));
        if (held == Held.TARGET) {
            boolean flat = Math.abs(y(wanted) - y(now)) < MAGNET;
            price = flat ? picture.now() : UsualExpectation.round(wanted);
            days = Math.max(1, (int) Math.round((Math.min(event.getX(), getWidth() - 2) - nowX()) / (getWidth() - nowX()) * span));
            if (stop != null && sameSide(stop, price)) stop = null;
            aim.target(price, days, false);
        } else {
            BigDecimal level = UsualExpectation.round(wanted);
            boolean above = price.compareTo(picture.now()) < 0;
            if (above ? level.doubleValue() <= now : level.doubleValue() >= now) return;
            stop = level;
            aim.stop(stop, false);
        }
        requestLayout();
        event.consume();
    }

    private boolean sameSide(BigDecimal one, BigDecimal other) {
        int first = one.compareTo(picture.now()), second = other.compareTo(picture.now());
        return first != 0 && Integer.signum(first) == Integer.signum(second);
    }

    private void release(MouseEvent event) {
        Held released = held;
        held = Held.NOTHING;
        if (released == Held.NOTHING || picture == null) return;
        if (released == Held.TARGET) aim.target(price, days, true);
        else aim.stop(stop, true);
        event.consume();
    }

    boolean dragging() {
        return held != Held.NOTHING;
    }

    // ── Drawing ─────────────────────────────────────────────────

    @Override protected void layoutChildren() {
        if (picture == null || getWidth() < 40 || getHeight() < 40) return;
        double width = getWidth(), ground = getHeight() - FOOT, nowX = nowX(), now = picture.now().doubleValue();
        clip.setWidth(width);
        clip.setHeight(getHeight());
        course(nowX, now);
        cone(now);
        line(today, nowX, HEAD, nowX, ground);
        line(level, nowX, y(now), width, y(now));
        double targetX = x(days), targetY = y(price.doubleValue());
        line(way, nowX, y(now), targetX, targetY);
        here.setCenterX(nowX);
        here.setCenterY(y(now));
        handle.setCenterX(targetX);
        handle.setCenterY(targetY);
        boolean stopped = stop != null;
        for (var shape : List.of(stopLine, grip)) shape.setVisible(stopped);
        stopText.setVisible(stopped);
        List<javafx.scene.Node> shapes = new ArrayList<>(List.of(cone, today, level));
        marks(shapes, width);
        shapes.addAll(List.of(course, stopLine, way, here, grip, handle));
        if (!shapes.equals(drawn.getChildren())) drawn.getChildren().setAll(shapes);
        if (stopped) {
            double stopY = y(stop.doubleValue());
            line(stopLine, nowX, stopY, width, stopY);
            grip.setCenterX(width - 2 * EDGE);
            grip.setCenterY(stopY);
            stopText.setText("Stopp " + OpinionText.level(stop, picture.now(), picture.currency()));
            place(stopText, nowX + 4, stopY < y(now) ? stopY - LINE - 1 : stopY + 1, width);
        }
        targetText.setText(OpinionText.level(price, picture.now(), picture.currency()) + " · " + OpinionText.shortDay(picture.today().plusDays(days)).substring(0, 6));
        double wide = Math.ceil(targetText.prefWidth(-1));
        boolean above = targetY > HEAD + LINE + 12;
        double targetLeft = Math.min(targetX - wide / 2, width - EDGE - wide), targetTop = above ? targetY - LINE - 9 : targetY + 9;
        place(targetText, targetLeft, targetTop, width);
        nowText.setText(OpinionText.price(picture.now(), picture.currency()));
        // At the right edge, on the side the target is not on; on the other one where something is in the way there.
        double nowLeft = width - EDGE - Math.ceil(nowText.prefWidth(-1)), below = y(now) + 1, over = y(now) - LINE - 1;
        double first = targetY <= y(now) ? below : over, second = first == below ? over : below;
        int one = inTheWay(first, nowLeft, targetTop, targetLeft + wide), two = inTheWay(second, nowLeft, targetTop, targetLeft + wide);
        place(nowText, nowLeft, two < one ? second : first, width);
        // Two texts on top of each other can be read by nobody, and the line itself stays.
        nowText.setVisible(Math.min(one, two) < 2);
        List<Close> past = past();
        from.setText(past.isEmpty() ? "" : MONTH.format(past.getFirst().day()));
        middle.setText("heute");
        to.setText(OpinionText.within(OpinionText.about(days)));
        place(from, 2, ground + 1, width);
        place(middle, nowX - middle.prefWidth(-1) / 2, ground + 1, width);
        place(to, Math.max(nowX + 24, targetX - to.prefWidth(-1) / 2), ground + 1, width);
    }

    /** What stands where the present price is to be written: 2 another text or the target itself, 1 the line of the stop, 0 nothing. */
    private int inTheWay(double top, double left, double targetTop, double targetRight) {
        double targetY = handle.getCenterY();
        boolean text = targetRight > left - 4 && Math.abs(targetTop - top) < LINE, point = handle.getCenterX() > left - 8 && targetY > top - 6 && targetY < top + LINE + 6;
        boolean written = stop != null && stopText.getLayoutX() + stopText.prefWidth(-1) > left - 4 && Math.abs(stopText.getLayoutY() - top) < LINE;
        if (text || point || written) return 2;
        double stopAt = stop == null ? Double.NaN : y(stop.doubleValue());
        return stopAt > top - 4 && stopAt < top + LINE + 4 ? 1 : 0;
    }

    private void course(double nowX, double now) {
        course.getElements().clear();
        List<Close> past = past();
        if (past.isEmpty()) return;
        long first = past.getFirst().day().toEpochDay(), all = Math.max(1, picture.today().toEpochDay() - first);
        boolean started = false;
        for (Close close : past) {
            double x = nowX * (close.day().toEpochDay() - first) / all;
            if (close.day().equals(picture.today())) continue;
            course.getElements().add(started ? new LineTo(x, y(close.price())) : new MoveTo(x, y(close.price())));
            started = true;
        }
        if (started) course.getElements().add(new LineTo(nowX, y(now)));
    }

    private void cone(double now) {
        cone.getPoints().clear();
        for (int i = 0; i <= CONE_STEPS; i++) {
            double day = span * i / CONE_STEPS;
            cone.getPoints().addAll(x(day), y(now * Math.exp(i == 0 ? 0 : usual(Math.max(1, day)))));
        }
        for (int i = CONE_STEPS; i >= 0; i--) {
            double day = span * i / CONE_STEPS;
            cone.getPoints().addAll(x(day), y(now * Math.exp(i == 0 ? 0 : -usual(Math.max(1, day)))));
        }
    }

    /** Strike, cap and barrier of the chosen product as thin lines with their names; only where they are in view. */
    private void marks(List<javafx.scene.Node> shapes, double width) {
        List<Mark> marks = picture.marks().stream().filter(mark -> mark.price().doubleValue() > low && mark.price().doubleValue() < high).toList();
        while (markLines.size() < marks.size()) {
            markLines.add(new Line());
            Label label = text("mark-text");
            markTexts.add(label);
            getChildren().add(getChildren().indexOf(stopText), label);
        }
        for (int i = 0; i < markLines.size(); i++) {
            boolean used = i < marks.size();
            markTexts.get(i).setVisible(used);
            if (!used) continue;
            Mark mark = marks.get(i);
            double y = y(mark.price().doubleValue());
            Line line = markLines.get(i);
            line.getStyleClass().setAll("line", mark.end() ? "mark-end" : "mark");
            line(line, 0, y, width, y);
            markTexts.get(i).getStyleClass().setAll("label", mark.end() ? "mark-end-text" : "mark-text");
            markTexts.get(i).setText(mark.name() + " " + OpinionText.price(mark.price(), ""));
            place(markTexts.get(i), 3, y - LINE, width);
            shapes.add(line);
        }
    }

    private void place(Label label, double x, double y, double width) {
        ChartParts.place(label, x, y, width, getHeight());
    }

    // ── For the advisors ────────────────────────────────────────

    @Override public String heading() {
        return "Kursziel im Chart";
    }

    @Override public List<Item> items() {
        if (picture == null) return List.of();
        List<Item> items = new ArrayList<>();
        items.add(new Item("target", "Kursziel " + targetText.getText()));
        if (stop != null) items.add(new Item("stop", stopText.getText()));
        items.add(new Item("now", "Kurs jetzt " + nowText.getText()));
        items.add(new Item("usual", "So weit kommt der Kurs bis dahin oft: " + OpinionText.price(UsualExpectation.round(picture.now().doubleValue() * Math.exp(-usual(days))), "")
                + " bis " + OpinionText.price(UsualExpectation.round(picture.now().doubleValue() * Math.exp(usual(days))), picture.currency())));
        for (Mark mark : picture.marks()) if (mark.price().doubleValue() > low && mark.price().doubleValue() < high) items.add(new Item(mark.id(), mark.name() + " " + OpinionText.price(mark.price(), picture.currency())));
        return items;
    }

    @Override public Optional<Spot> show(String id) {
        return items().stream().anyMatch(item -> item.id().equals(id)) ? Optional.of(new Spot(this, () -> area(id))) : Optional.empty();
    }

    private Bounds area(String id) {
        if (picture == null) return null;
        double targetX = x(days);
        return switch (id) {
            case "target" -> box(targetX - 10, y(price.doubleValue()) - 10, 20, 20);
            case "stop" -> stop == null ? null : box(nowX(), y(stop.doubleValue()) - 6, getWidth() - nowX(), 12);
            case "now" -> box(nowX() - 8, y(picture.now().doubleValue()) - 8, 16, 16);
            case "usual" -> box(nowX(), y(picture.now().doubleValue() * Math.exp(usual(days))), targetX - nowX(),
                    y(picture.now().doubleValue() * Math.exp(-usual(days))) - y(picture.now().doubleValue() * Math.exp(usual(days))));
            default -> picture.marks().stream().filter(mark -> mark.id().equals(id)).findFirst().map(mark -> box(0, y(mark.price().doubleValue()) - 6, getWidth(), 12)).orElse(null);
        };
    }

    @Override public void release() {
        // Everything it can show is always in the picture.
    }

    // ── For tests ───────────────────────────────────────────────

    /** Where a price on a day stands in the chart. */
    javafx.geometry.Point2D at(double value, int day) {
        return new javafx.geometry.Point2D(x(day), y(value));
    }

    /** Where the target can be taken hold of. */
    javafx.geometry.Point2D handle() {
        return at(price.doubleValue(), days);
    }
}
