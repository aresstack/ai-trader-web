package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.application.finder.Payoff;
import com.aresstack.aitrader.application.finder.UsualExpectation;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static demo.ui.fx.research.finder.ChartParts.box;
import static demo.ui.fx.research.finder.ChartParts.line;
import static demo.ui.fx.research.finder.ChartParts.text;

/**
 * Gain and loss over the price of the share, a line for every product. Upright lines name the prices that mean
 * something; one more stands at the price asked about, is moved with the mouse, and has a dot on every line there.
 * While the mouse only rests on the chart the dots follow it and go back when it leaves.
 */
final class PayoffChart extends Region {
    private static final double FOOT = 15, NAMES = 12, EDGE = 2, TICKS_ACROSS = 58, TICKS_DOWN = 30, DOT = 4, MAGNET = 5;
    private static final int MOST_NAME_ROWS = 2;

    /** The line of one product; {@code slot} is its colour, see {@link Compared}. */
    record Curve(String key, int slot, boolean chosen, Payoff.Line line) {
    }

    /** A price that means something: "now", "target", "stop" or "barrier". */
    record Level(String id, String name, double price) {
    }

    /** @param unit what prices of the underlying are written in */
    record Picture(Payoff.Frame frame, List<Curve> curves, List<Level> levels, String unit) {
        Picture {
            curves = List.copyOf(curves);
            levels = List.copyOf(levels);
        }
    }

    interface Questions {
        /** What a product brings at a price on the day asked about, in money. */
        double result(String key, double price);

        /** The user has moved the question to this price. */
        void ask(double price);

        /** The mouse rests on this price; null when it has left. */
        void look(Double price);
    }

    private final Questions questions;
    private final Rectangle clip = new Rectangle();
    private final Group behind = new Group(), lines = new Group(), above = new Group();
    private final Polygon wash = new Polygon();
    private final Line zero = new Line(), asking = new Line(), looking = new Line();
    private final Circle handle = new Circle(5);
    private final List<Line> grid = new ArrayList<>(), levels = new ArrayList<>();
    private final List<Label> amounts = new ArrayList<>(), prices = new ArrayList<>(), names = new ArrayList<>();
    private final Map<String, Path> paths = new HashMap<>();
    private final Map<String, Circle> dots = new HashMap<>();
    private Picture picture;
    private double asked = Double.NaN;
    private Double looked;
    private String pointed;
    private double left, top, right, bottom;

    PayoffChart(Questions questions) {
        this.questions = questions;
        setId("finder-payoff-chart");
        getStyleClass().add("payoff-chart");
        setAccessibleText("Auszahlungsbild");
        zero.getStyleClass().add("zero");
        asking.getStyleClass().add("asking");
        looking.getStyleClass().add("looking");
        handle.getStyleClass().add("handle");
        wash.getStyleClass().add("wash");
        for (Group layer : List.of(behind, lines, above)) {
            layer.setManaged(false);
            layer.setMouseTransparent(true);
        }
        lines.setClip(clip);
        above.getChildren().addAll(looking, asking, handle);
        getChildren().addAll(behind, lines, above);
        setMinSize(120, 60);
        setPrefSize(260, 190);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        setFocusTraversable(true);
        addEventHandler(MouseEvent.MOUSE_PRESSED, this::press);
        addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            if (event.isPrimaryButtonDown()) move(event);
        });
        addEventHandler(MouseEvent.MOUSE_MOVED, this::hover);
        addEventHandler(MouseEvent.MOUSE_EXITED, event -> look(null));
        addEventHandler(KeyEvent.KEY_PRESSED, this::key);
        visible(false);
    }

    /** Null empties the chart. */
    void show(Picture next) {
        picture = next;
        visible(next != null);
        requestLayout();
    }

    /** The price asked about. */
    void ask(double price) {
        if (price == asked) return;
        asked = price;
        requestLayout();
    }

    /** Only this product's line in full strength, e.g. because the mouse is on its name; null for all. */
    void point(String key) {
        if (java.util.Objects.equals(key, pointed)) return;
        pointed = key;
        fade();
    }

    private void visible(boolean on) {
        for (Node layer : List.of(behind, lines, above)) layer.setVisible(on);
        if (on) return;
        for (List<Label> texts : List.of(amounts, prices, names)) texts.forEach(text -> text.setVisible(false));
    }

    // ── Mouse and keys ──────────────────────────────────────────

    private void press(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY || picture == null) return;
        requestFocus();
        move(event);
    }

    private void move(MouseEvent event) {
        if (picture == null) return;
        look(null);
        questions.ask(at(event.getX()));
        event.consume();
    }

    private void hover(MouseEvent event) {
        if (picture == null) return;
        boolean inside = event.getX() >= left && event.getX() <= right && event.getY() <= bottom + FOOT;
        setCursor(!inside ? Cursor.DEFAULT : Math.abs(event.getX() - x(asked)) <= MAGNET ? Cursor.H_RESIZE : Cursor.CROSSHAIR);
        look(inside ? at(event.getX()) : null);
    }

    private void look(Double price) {
        if (java.util.Objects.equals(price, looked)) return;
        looked = price;
        questions.look(price);
        requestLayout();
    }

    private void key(KeyEvent event) {
        if (picture == null || event.getCode() != KeyCode.LEFT && event.getCode() != KeyCode.RIGHT) return;
        double step = (picture.frame().high() - picture.frame().low()) / 100 * (event.getCode() == KeyCode.LEFT ? -1 : 1);
        questions.ask(within(asked + step));
        event.consume();
    }

    /** The price at a place in the chart; close to a price with a name it is that one. */
    private double at(double x) {
        Level near = picture.levels().stream().filter(level -> inView(level.price()) && Math.abs(x(level.price()) - x) <= MAGNET)
                .min(Comparator.comparingDouble(level -> Math.abs(x(level.price()) - x))).orElse(null);
        if (near != null) return near.price();
        Payoff.Frame frame = picture.frame();
        return UsualExpectation.round(within(frame.low() + (x - left) / Math.max(1, right - left) * (frame.high() - frame.low()))).doubleValue();
    }

    private double within(double price) {
        return Math.max(picture.frame().low(), Math.min(picture.frame().high(), price));
    }

    private boolean inView(double price) {
        return price >= picture.frame().low() && price <= picture.frame().high();
    }

    // ── Scale ───────────────────────────────────────────────────

    private double x(double price) {
        Payoff.Frame frame = picture.frame();
        return left + (price - frame.low()) / (frame.high() - frame.low()) * (right - left);
    }

    private double y(double result) {
        Payoff.Frame frame = picture.frame();
        return bottom - (result - frame.worst()) / (frame.best() - frame.worst()) * (bottom - top);
    }

    // ── Drawing ─────────────────────────────────────────────────

    @Override protected void layoutChildren() {
        if (picture == null || getWidth() < 60 || getHeight() < 40) return;
        behind.getChildren().clear();
        right = getWidth() - EDGE;
        bottom = getHeight() - FOOT;
        left = amounts();
        top = 3 + names() * NAMES;
        clip.setX(left);
        clip.setY(top);
        clip.setWidth(Math.max(1, right - left));
        clip.setHeight(Math.max(1, bottom - top));
        grid();
        prices();
        levels();
        curves();
        question();
    }

    /** The scale of the money; gives where the plot begins. */
    private double amounts() {
        List<Double> ticks = ticks();
        double wide = 0;
        for (int i = 0; i < ticks.size(); i++) {
            Label label = label(amounts, i, "tick");
            label.setText(money(ticks.get(i)));
            wide = Math.max(wide, Math.ceil(label.prefWidth(-1)));
        }
        hide(amounts, ticks.size());
        return wide + 5;
    }

    private List<Double> ticks() {
        Payoff.Frame frame = picture.frame();
        double step = ChartParts.step(frame.best() - frame.worst(), (getHeight() - FOOT - 6) / TICKS_DOWN);
        List<Double> ticks = new ArrayList<>();
        for (double tick = Math.ceil(frame.worst() / step) * step; tick <= frame.best(); tick += step) ticks.add(Math.abs(tick) < step / 100 ? 0 : tick);
        return ticks;
    }

    /** "0 €" at the line everything is measured from, bare figures with their sign elsewhere. */
    private static String money(double amount) {
        if (amount == 0) return "0 €";
        String size = String.format(Locale.GERMANY, Math.abs(amount) < 10 ? "%,.1f" : "%,.0f", Math.abs(amount));
        return (amount < 0 ? "−" : "+") + size;
    }

    private void grid() {
        List<Double> ticks = ticks();
        for (int i = 0; i < ticks.size(); i++) {
            double y = y(ticks.get(i));
            boolean fits = y > top - 1 && y <= bottom;
            Label label = amounts.get(i);
            label.setVisible(fits);
            ChartParts.place(label, left - 5 - Math.ceil(label.prefWidth(-1)), y - ChartParts.TEXT / 2, getWidth(), getHeight());
            if (!fits || ticks.get(i) == 0) continue;
            Line line = pooled(grid, i, "grid");
            line(line, left, y, right, y);
            behind.getChildren().add(line);
        }
        line(zero, left, y(0), right, y(0));
        behind.getChildren().add(zero);
    }

    private void prices() {
        Payoff.Frame frame = picture.frame();
        double step = ChartParts.step(frame.high() - frame.low(), (right - left) / TICKS_ACROSS);
        List<Double> ticks = new ArrayList<>();
        for (double tick = Math.ceil(frame.low() / step) * step; tick <= frame.high(); tick += step) ticks.add(tick);
        for (int i = 0; i < ticks.size(); i++) {
            Label label = label(prices, i, "tick");
            // The last one says what all of them are measured in.
            label.setText(OpinionText.price(BigDecimal.valueOf(ticks.get(i)), i == ticks.size() - 1 ? picture.unit() : ""));
            ChartParts.place(label, x(ticks.get(i)) - label.prefWidth(-1) / 2, bottom + 1, getWidth(), getHeight());
        }
        hide(prices, ticks.size());
    }

    /** Writes the names of the prices that mean something above the plot; gives how many rows they need. */
    private int names() {
        List<Level> shown = picture.levels().stream().filter(level -> inView(level.price())).sorted(Comparator.comparingDouble(Level::price)).toList();
        double[] ends = new double[getHeight() < 110 ? 1 : MOST_NAME_ROWS];
        java.util.Arrays.fill(ends, Double.NEGATIVE_INFINITY);
        int rows = 0;
        for (int i = 0; i < shown.size(); i++) {
            Label label = label(names, i, "level-name");
            Level level = shown.get(i);
            label.getStyleClass().setAll("label", "level-name", level.id());
            label.setText(level.name());
            double wide = Math.ceil(label.prefWidth(-1)), from = Math.max(left, Math.min(right - wide, x(level.price()) - wide / 2));
            int row = 0;
            while (row < ends.length && from < ends[row] + 5) row++;
            label.setVisible(row < ends.length);
            if (row == ends.length) continue;
            ends[row] = from + wide;
            rows = Math.max(rows, row + 1);
            ChartParts.place(label, from, row * NAMES - 1, getWidth(), getHeight());
        }
        hide(names, shown.size());
        return rows;
    }

    private void levels() {
        for (int i = 0; i < picture.levels().size(); i++) {
            Level level = picture.levels().get(i);
            if (!inView(level.price())) continue;
            Line line = pooled(levels, i, "level");
            line.getStyleClass().setAll("level", level.id());
            line(line, x(level.price()), top, x(level.price()), bottom);
            behind.getChildren().add(line);
        }
    }

    private void curves() {
        List<Node> drawn = new ArrayList<>();
        Map<String, Path> before = new HashMap<>(paths);
        paths.clear();
        // The chosen product lies on top of the others, the share at the bottom.
        List<Curve> order = picture.curves().stream().sorted(Comparator.comparing((Curve curve) -> curve.chosen()).thenComparing(curve -> curve.slot() != Compared.SHARE)).toList();
        for (Curve curve : order) {
            Path path = before.getOrDefault(curve.key(), new Path());
            path.getStyleClass().setAll("curve", slot(curve.slot()));
            if (curve.chosen()) path.getStyleClass().add("chosen");
            paths.put(curve.key(), path);
            path.getElements().clear();
            double[] at = curve.line().prices(), results = curve.line().results();
            for (int i = 0; i < at.length; i++) path.getElements().add(i == 0 ? new MoveTo(x(at[i]), y(results[i])) : new LineTo(x(at[i]), y(results[i])));
            if (curve.chosen()) {
                wash.getStyleClass().setAll("wash", slot(curve.slot()));
                wash.getPoints().clear();
                for (int i = 0; i < at.length; i++) wash.getPoints().addAll(x(at[i]), y(results[i]));
                wash.getPoints().addAll(x(at[at.length - 1]), y(0), x(at[0]), y(0));
                drawn.addFirst(wash);
            }
            drawn.add(path);
        }
        lines.getChildren().setAll(drawn);
        fade();
    }

    private void fade() {
        paths.forEach((key, path) -> path.setOpacity(pointed == null || !paths.containsKey(pointed) || pointed.equals(key) ? 1 : 0.25));
        wash.setVisible(pointed == null || picture != null && picture.curves().stream().anyMatch(curve -> curve.chosen() && curve.key().equals(pointed)));
    }

    /** The line at the price asked about and the dots where it meets the products. */
    private void question() {
        boolean there = !Double.isNaN(asked) && inView(asked);
        asking.setVisible(there);
        handle.setVisible(there);
        if (there) {
            line(asking, x(asked), top, x(asked), bottom);
            handle.setCenterX(x(asked));
            handle.setCenterY(bottom);
        }
        looking.setVisible(looked != null);
        if (looked != null) line(looking, x(looked), top, x(looked), bottom);
        double price = looked != null ? looked : there ? asked : Double.NaN;
        List<Node> marks = new ArrayList<>(List.of(looking, asking, handle));
        for (Curve curve : picture.curves()) {
            double result = Double.isNaN(price) ? Double.NaN : questions.result(curve.key(), price);
            if (Double.isNaN(result) || result > picture.frame().best() || result < picture.frame().worst()) continue;
            Circle dot = dots.computeIfAbsent(curve.key(), key -> new Circle(DOT));
            dot.getStyleClass().setAll("dot", slot(curve.slot()));
            dot.setCenterX(x(price));
            dot.setCenterY(y(result));
            if (curve.chosen()) marks.add(dot);
            else marks.add(3, dot);
        }
        dots.keySet().retainAll(paths.keySet());
        if (!marks.equals(above.getChildren())) above.getChildren().setAll(marks);
    }

    static String slot(int slot) {
        return slot == Compared.SHARE ? "slot-share" : "slot-" + slot;
    }

    private Line pooled(List<Line> pool, int at, String style) {
        while (pool.size() <= at) {
            Line line = new Line();
            line.getStyleClass().add(style);
            pool.add(line);
        }
        return pool.get(at);
    }

    private Label label(List<Label> pool, int at, String style) {
        while (pool.size() <= at) {
            Label label = text(style);
            pool.add(label);
            getChildren().add(label);
        }
        pool.get(at).setVisible(true);
        // A label just made has no style yet and would be measured too narrow.
        pool.get(at).applyCss();
        return pool.get(at);
    }

    private static void hide(List<Label> pool, int from) {
        for (int i = from; i < pool.size(); i++) pool.get(i).setVisible(false);
    }

    // ── For pointing and tests ──────────────────────────────────

    /** Where a product's line has its dot; null while it is not in view. */
    Bounds dot(String key) {
        Circle dot = dots.get(key);
        return picture == null || dot == null || !above.getChildren().contains(dot) ? null : box(dot.getCenterX() - 9, dot.getCenterY() - 9, 18, 18);
    }

    /** The line everything is measured from. */
    Bounds zero() {
        return picture == null ? null : box(left, y(0) - 6, right - left, 12);
    }

    Bounds plot() {
        return picture == null ? null : box(left, top, right - left, bottom - top);
    }

    /** Where a price stands on the scale below. */
    javafx.geometry.Point2D place(double price) {
        return new javafx.geometry.Point2D(x(price), (top + bottom) / 2);
    }

    Picture picture() {
        return picture;
    }
}
