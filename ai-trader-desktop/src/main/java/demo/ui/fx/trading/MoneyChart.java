package demo.ui.fx.trading;

import demo.ui.fx.present.Presentable;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * What became of the money day by day: with the strategy, and with simply holding the share. The background is tinted
 * while something was held; a click there picks that purchase. The mouse reads off both amounts of a day.
 */
final class MoneyChart extends Region {
    /**
     * A purchase in the picture.
     *
     * @param to   day it was sold on, or the last one while it is still held
     * @param text what became of it, in a few words
     */
    record Held(LocalDate from, LocalDate to, String text) {
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY), MONTH = DateTimeFormatter.ofPattern("MMM yy", Locale.GERMANY);
    private static final double SIDE = 8, TOP = 6, DATES = 16, GAP = 6, NAME = 15;
    /** Up to so many days the dates below are months, beyond that they are years. */
    private static final int MONTHS = 420;

    private final Path tint = path("held"), picked = path("picked"), grid = path("grid"), zero = path("zero"), keeping = path("keeping"), strategy = path("strategy");
    private final Line cursor = new Line();
    private final Circle strategyEnd = dot("strategy-dot"), keepingEnd = dot("keeping-dot"), strategyAt = dot("strategy-dot"), keepingAt = dot("keeping-dot");
    private final Label strategyName = name("Strategie", "strategy-name"), keepingName = name("Halten", "keeping-name");
    private final Pane scale = new Pane();
    private final Label day = new Label(), strategyMoney = new Label(), keepingMoney = new Label(), purchase = new Label();
    private final VBox card = new VBox(1, day, strategyMoney, keepingMoney, purchase);
    private final Items items = new Items();
    private List<LocalDate> days = List.of();
    private double[] money = {}, held = {};
    private List<Held> purchases = List.of();
    private int chosen = -1;
    private double left, right, bottom, low, high;
    private BooleanSupplier loading = () -> false;
    private IntConsumer onPicked = index -> { };

    MoneyChart(String id) {
        setId(id);
        getStyleClass().add("money-chart");
        scale.setManaged(false);
        scale.setMouseTransparent(true);
        cursor.getStyleClass().add("cursor");
        cursor.setManaged(false);
        card.getStyleClass().add("money-card");
        card.setManaged(false);
        card.setMouseTransparent(true);
        day.getStyleClass().add("money-card-day");
        getChildren().addAll(tint, picked, grid, zero, scale, keeping, strategy, cursor, keepingEnd, strategyEnd, keepingAt, strategyAt, keepingName, strategyName, card);
        setMinSize(160, 90);
        setPrefHeight(230);
        read(-1);
        addEventHandler(MouseEvent.MOUSE_MOVED, event -> read(at(event.getX())));
        addEventHandler(MouseEvent.MOUSE_EXITED, event -> read(-1));
        addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            int index = at(event.getX()), purchase = index < 0 ? -1 : heldOn(days.get(index));
            pick(purchase);
            onPicked.accept(purchase);
        });
    }

    private static Path path(String style) {
        Path path = new Path();
        path.getStyleClass().add(style);
        path.setManaged(false);
        path.setMouseTransparent(true);
        return path;
    }

    private static Circle dot(String style) {
        Circle dot = new Circle(4);
        dot.getStyleClass().add(style);
        dot.setManaged(false);
        dot.setMouseTransparent(true);
        return dot;
    }

    private static Label name(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setManaged(false);
        label.setMouseTransparent(true);
        return label;
    }

    /** Hears which purchase was clicked, by its place in the list; -1 for a click beside all of them. */
    void setOnPicked(IntConsumer handler) {
        onPicked = handler;
    }

    /** @param reading whether the picture is still about to change */
    void setLoading(BooleanSupplier reading) {
        loading = reading;
    }

    /**
     * @param days      trading days, oldest first; fewer than two leave the picture empty
     * @param money     what the strategy had brought at the end of each of them, in euro
     * @param held      the same for holding the share
     * @param purchases oldest first
     */
    void show(List<LocalDate> days, double[] money, double[] held, List<Held> purchases) {
        boolean same = this.purchases.equals(purchases);
        this.days = days.size() < 2 ? List.of() : List.copyOf(days);
        this.money = money.clone();
        this.held = held.clone();
        this.purchases = List.copyOf(purchases);
        if (!same) chosen = -1;
        read(-1);
        requestLayout();
    }

    /** Marks one purchase, by its place in the list; -1 for none. */
    void pick(int index) {
        chosen = index < 0 || index >= purchases.size() ? -1 : index;
        requestLayout();
    }

    int picked() {
        return chosen;
    }

    // ---- painting ----

    @Override protected void layoutChildren() {
        boolean empty = days.isEmpty();
        for (Node node : List.of(tint, picked, grid, zero, scale, keeping, strategy, keepingEnd, strategyEnd, keepingName, strategyName)) node.setVisible(!empty);
        if (empty) return;
        double names = Math.max(Math.ceil(strategyName.prefWidth(-1)), Math.ceil(keepingName.prefWidth(-1)));
        left = SIDE;
        right = Math.max(left + 40, getWidth() - SIDE - names - GAP);
        bottom = getHeight() - DATES;
        range();
        scale.getChildren().clear();
        scale.resizeRelocate(0, 0, getWidth(), getHeight());
        amounts();
        dates();
        // They are new in this very frame and would otherwise be painted without their style for the length of it.
        scale.applyCss();
        line(strategy, money);
        line(keeping, held);
        areas();
        ends();
    }

    /** Both ways and the money put in have room, with a little air above and below. */
    private void range() {
        low = 0;
        high = 0;
        for (double[] way : List.of(money, held)) for (double value : way) {
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        if (high - low < 1) high = low + 1;
        double air = (high - low) * 0.05;
        low -= low < 0 ? air : 0;
        high += air;
    }

    private double x(int index) {
        return left + (right - left) * index / (days.size() - 1);
    }

    private double y(double value) {
        return TOP + (bottom - TOP) * (high - value) / (high - low);
    }

    private static double snap(double value) {
        return Math.round(value) + 0.5;
    }

    /** Lines at round amounts, about one for every fifty pixels. */
    private void amounts() {
        double wanted = Math.max(2, (bottom - TOP) / 50), rough = (high - low) / wanted, power = Math.pow(10, Math.floor(Math.log10(rough)));
        double step = power * (rough / power <= 1 ? 1 : rough / power <= 2 ? 2 : rough / power <= 5 ? 5 : 10);
        List<PathElement> lines = new ArrayList<>();
        for (double value = Math.ceil(low / step) * step; value <= high; value += step) {
            double y = snap(y(value));
            boolean nothing = Math.abs(value) < step / 2;
            if (!nothing) {
                lines.add(new MoveTo(left, y));
                lines.add(new LineTo(right, y));
            }
            if (y - 13 < 0) continue;
            Label amount = new Label(TradingText.roundEuro(BigDecimal.valueOf(nothing ? 0 : value)));
            amount.getStyleClass().add("money-scale");
            amount.relocate(left, y - 13);
            scale.getChildren().add(amount);
        }
        grid.getElements().setAll(lines);
        zero.getElements().setAll(new MoveTo(left, snap(y(0))), new LineTo(right, snap(y(0))));
    }

    /** The first trading day of every year or month, as many as have room. */
    private void dates() {
        boolean months = days.size() <= MONTHS;
        double free = left;
        for (int i = 1; i < days.size(); i++) {
            LocalDate now = days.get(i), before = days.get(i - 1);
            if (months ? now.getMonth() == before.getMonth() : now.getYear() == before.getYear()) continue;
            Label date = new Label(months ? MONTH.format(now) : String.valueOf(now.getYear()));
            date.getStyleClass().add("money-scale");
            double width = months ? 42 : 30, x = x(i) - width / 2;
            if (x < free || x + width > right + GAP) continue;
            date.relocate(x, bottom + 1);
            scale.getChildren().add(date);
            free = x + width + (months ? 14 : 10);
        }
    }

    private void line(Path path, double[] values) {
        List<PathElement> way = new ArrayList<>(values.length);
        for (int i = 0; i < values.length; i++) way.add(i == 0 ? new MoveTo(x(i), y(values[i])) : new LineTo(x(i), y(values[i])));
        path.getElements().setAll(way);
    }

    private void areas() {
        List<PathElement> all = new ArrayList<>(), one = new ArrayList<>();
        for (int k = 0; k < purchases.size(); k++) area(k == chosen ? one : all, purchases.get(k));
        tint.getElements().setAll(all);
        picked.getElements().setAll(one);
    }

    private void area(List<PathElement> into, Held purchase) {
        double from = x(index(purchase.from())), to = Math.max(from + 1.5, x(index(purchase.to())));
        into.add(new MoveTo(from, TOP));
        into.add(new LineTo(to, TOP));
        into.add(new LineTo(to, bottom));
        into.add(new LineTo(from, bottom));
        into.add(new LineTo(from, TOP));
    }

    /** The names stand at the ends of their lines and give way to each other. */
    private void ends() {
        int last = days.size() - 1;
        double mine = y(money[last]), theirs = y(held[last]);
        strategyEnd.setCenterX(x(last));
        strategyEnd.setCenterY(mine);
        keepingEnd.setCenterX(x(last));
        keepingEnd.setCenterY(theirs);
        if (Math.abs(mine - theirs) < NAME) {
            double middle = Math.max(TOP + NAME, Math.min(bottom - NAME, (mine + theirs) / 2));
            boolean above = mine < theirs || mine == theirs;
            mine = middle + (above ? -NAME : NAME) / 2;
            theirs = middle + (above ? NAME : -NAME) / 2;
        }
        place(strategyName, mine);
        place(keepingName, theirs);
    }

    private void place(Label name, double y) {
        double width = Math.ceil(name.prefWidth(-1)), height = name.prefHeight(-1);
        name.resizeRelocate(right + GAP, Math.round(Math.max(0, Math.min(getHeight() - height, y - height / 2))), width, height);
    }

    // ---- reading ----

    private int index(LocalDate date) {
        int found = Collections.binarySearch(days, date);
        return Math.max(0, Math.min(days.size() - 1, found >= 0 ? found : -found - 1));
    }

    private int at(double x) {
        if (days.isEmpty() || x < left - 4 || x > right + 4) return -1;
        return (int) Math.max(0, Math.min(days.size() - 1, Math.round((x - left) / (right - left) * (days.size() - 1))));
    }

    /** The purchase that was held on this day; the later one when one was sold and another bought. */
    private int heldOn(LocalDate date) {
        for (int k = purchases.size() - 1; k >= 0; k--) if (!date.isBefore(purchases.get(k).from()) && !date.isAfter(purchases.get(k).to())) return k;
        return -1;
    }

    private void read(int index) {
        boolean reading = index >= 0;
        for (Node node : List.of(cursor, strategyAt, keepingAt, card)) node.setVisible(reading);
        if (!reading) return;
        double x = x(index);
        cursor.setStartX(snap(x));
        cursor.setEndX(snap(x));
        cursor.setStartY(TOP);
        cursor.setEndY(bottom);
        strategyAt.setCenterX(x);
        strategyAt.setCenterY(y(money[index]));
        keepingAt.setCenterX(x);
        keepingAt.setCenterY(y(held[index]));
        day.setText(DAY.format(days.get(index)));
        strategyMoney.setText("Strategie " + euro(money[index]));
        keepingMoney.setText("Halten " + euro(held[index]));
        int running = heldOn(days.get(index));
        purchase.setText(running < 0 ? "" : purchases.get(running).text());
        purchase.setVisible(running >= 0);
        purchase.setManaged(running >= 0);
        double width = Math.ceil(card.prefWidth(-1)), height = Math.ceil(card.prefHeight(width));
        // On the side with room, and never under the pointer.
        double beside = x + 12 + width <= getWidth() ? x + 12 : x - 12 - width;
        card.resizeRelocate(Math.round(Math.max(0, beside)), Math.round(Math.max(0, Math.min(TOP + 4, getHeight() - height))), width, height);
    }

    static String euro(double value) {
        return TradingText.roundEuro(BigDecimal.valueOf(value));
    }

    // ---- for an advisor ----

    Presentable presentation() {
        return items;
    }

    private final class Items implements Presentable {
        private static final String STRATEGY = "strategy", KEEPING = "keeping", PURCHASE = "purchase-";
        private int before = -1;

        @Override public String heading() {
            return "Geldverlauf";
        }

        @Override public List<Item> items() {
            if (days.isEmpty()) return List.of();
            int last = days.size() - 1;
            return List.of(new Item(STRATEGY, "Linie der Strategie, am Ende " + euro(money[last])), new Item(KEEPING, "Linie für einfach Halten, am Ende " + euro(held[last])));
        }

        @Override public List<Item> all() {
            List<Item> all = new ArrayList<>(items());
            for (int k = 0; k < purchases.size(); k++) all.add(new Item(PURCHASE + k, purchases.get(k).text()));
            return all;
        }

        @Override public Optional<Spot> show(String id) {
            if (days.isEmpty()) return Optional.empty();
            if (STRATEGY.equals(id) || KEEPING.equals(id)) {
                Path line = STRATEGY.equals(id) ? strategy : keeping;
                return Optional.of(new Spot(MoneyChart.this, line::getBoundsInParent));
            }
            int index = id.startsWith(PURCHASE) ? Integer.parseInt(id.substring(PURCHASE.length())) : -1;
            if (index < 0 || index >= purchases.size()) return Optional.empty();
            before = chosen;
            pick(index);
            return Optional.of(new Spot(MoneyChart.this, () -> {
                if (index >= purchases.size()) return null;
                Held one = purchases.get(index);
                double from = x(index(one.from()));
                return new BoundingBox(from, TOP, Math.max(1.5, x(index(one.to())) - from), bottom - TOP);
            }));
        }

        @Override public void release() {
            pick(before);
        }

        @Override public boolean loading() {
            return loading.getAsBoolean();
        }
    }

    Bounds plot() {
        return new BoundingBox(left, TOP, right - left, bottom - TOP);
    }

    String cardText() {
        return card.isVisible() ? day.getText() + "\n" + strategyMoney.getText() + "\n" + keepingMoney.getText() + (purchase.isVisible() ? "\n" + purchase.getText() : "") : "";
    }
}
