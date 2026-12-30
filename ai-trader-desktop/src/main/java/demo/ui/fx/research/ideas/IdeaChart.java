package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import demo.ui.fx.present.Presentable;
import javafx.css.PseudoClass;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The daily candles of the last months with the marks of an idea: where one gets in, where it would turn out wrong
 * and where it would be right, reaching to the right as far as the idea has time. An idea that has ended is shown up
 * to a little after its end, with a dot where it ended. The small one of a card is the line of the closing prices
 * alone. Colours come from the style sheet.
 */
final class IdeaChart extends Region implements Presentable {
    enum Kind { ENTRY, STOP, TARGET, LEVEL }

    /** @param name what stands before the price, e.g. "Ziel" */
    record Mark(Kind kind, String name, double price) {
    }

    /** Where an idea ended. */
    record Exit(LocalDate day, double price, IdeaOutcome.State state) {
        String style() {
            return state == IdeaOutcome.State.TARGET ? "target" : state == IdeaOutcome.State.STOP ? "stop" : "expired";
        }
    }

    /**
     * @param from  the day the marks count from; {@code null} for the newest candle
     * @param ahead trading days from there to the end of the idea; 0 for marks without an end
     * @param exit  {@code null} while the idea runs
     */
    record Marks(List<Mark> marks, LocalDate from, int ahead, String currency, Exit exit) {
        static final Marks NONE = new Marks(List.of(), null, 0, "");

        Marks(List<Mark> marks, LocalDate from, int ahead, String currency) {
            this(marks, from, ahead, currency, null);
        }

        /** An idea of the book, up to its end when it has ended. */
        static Marks of(IdeaEntry entry) {
            Marks open = of(entry.idea());
            IdeaOutcome outcome = entry.outcome();
            return !outcome.closed() ? open : new Marks(open.marks(), open.from(), outcome.sessions(), open.currency(),
                    new Exit(outcome.day(), outcome.price().doubleValue(), outcome.state()));
        }

        static Marks of(TradeIdea idea) {
            return new Marks(List.of(new Mark(Kind.TARGET, "Ziel", idea.levels().target().doubleValue()),
                    new Mark(Kind.ENTRY, "Einstieg", idea.levels().entry().doubleValue()), new Mark(Kind.STOP, "Stopp", idea.levels().stop().doubleValue())),
                    idea.session(), idea.horizon().sessions(), idea.security().currency());
        }

        static Marks of(WatchIdea watch) {
            List<Mark> marks = new ArrayList<>();
            marks.add(new Mark(Kind.LEVEL, watch.above() ? "über" : "unter", watch.mark().doubleValue()));
            watch.then().ifPresent(levels -> {
                marks.add(new Mark(Kind.TARGET, "Ziel", levels.target().doubleValue()));
                marks.add(new Mark(Kind.STOP, "Stopp", levels.stop().doubleValue()));
            });
            return new Marks(marks, null, 0, watch.security().currency());
        }

        static Marks of(PositionAdvice advice) {
            List<Mark> marks = new ArrayList<>();
            HeldPosition position = advice.position();
            if (position.target() != null) marks.add(new Mark(Kind.TARGET, "Ziel", position.target().doubleValue()));
            if (advice.stop() != null) marks.add(new Mark(Kind.STOP, position.stop() == null ? "Stopp" : "Stopp neu", advice.stop().doubleValue()));
            if (position.stop() != null) marks.add(new Mark(Kind.LEVEL, "dein Stopp", position.stop().doubleValue()));
            return new Marks(marks, null, 0, position.security().currency());
        }
    }

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM", Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EE, d. MMMM", Locale.GERMANY);
    private static final PseudoClass SHOWN = PseudoClass.getPseudoClass("shown");
    private static final double TOP = 6, BOTTOM = 16, GAP = 6, LABEL = 14;
    private static final int CANDLES = 130, POINTS = 66;

    private final boolean small;
    private final Path rising = shape("up"), falling = shape("down"), course = shape("course");
    private final Rectangle chance = zone("chance"), risk = zone("risk");
    private final Line pointer = new Line();
    private final Label told = new Label();
    private List<DailyBar> bars = List.of();
    private Marks marks = Marks.NONE;
    private Scale scale;
    private String pointed;
    private Painted painted;

    IdeaChart(boolean small) {
        this.small = small;
        getStyleClass().add(small ? "idea-spark" : "idea-chart");
        pointer.getStyleClass().add("pointer");
        pointer.setVisible(false);
        told.getStyleClass().add("caption");
        told.setVisible(false);
        setMinSize(small ? 60 : 160, small ? 24 : 120);
        if (small) {
            setMouseTransparent(true);
            return;
        }
        setOnMouseMoved(event -> tell(event.getX()));
        setOnMouseExited(event -> tell(-1));
    }

    private static Path shape(String style) {
        Path path = new Path();
        path.getStyleClass().add(style);
        path.setManaged(false);
        path.setMouseTransparent(true);
        return path;
    }

    private static Rectangle zone(String style) {
        Rectangle zone = new Rectangle();
        zone.getStyleClass().add(style);
        zone.setManaged(false);
        zone.setMouseTransparent(true);
        return zone;
    }

    /** @param prices oldest first; the newest part is drawn, for an idea that has ended the part up to a little after its end */
    void show(List<DailyBar> prices, Marks shown) {
        int end = prices.size(), most = small ? Math.max(POINTS, shown.ahead() * 3 / 2) : CANDLES;
        if (shown.exit() != null) {
            while (end > 0 && prices.get(end - 1).session().isAfter(shown.exit().day())) end--;
            // Prices that no longer reach back to the idea tell nothing about it.
            end = end == 0 ? 0 : Math.min(prices.size(), end + (small ? 4 : 12));
        }
        bars = List.copyOf(prices.subList(Math.max(0, end - most), end));
        marks = shown;
        pointed = null;
        requestLayout();
    }

    boolean empty() {
        return bars.isEmpty();
    }

    // ---- drawing

    /** Everything the picture depends on. The labels are measured in it, so the font counts, and in another scene they get another style. */
    private record Painted(double width, double height, List<DailyBar> bars, Marks marks, String pointed, Scene scene, Font font) {
    }

    private Painted now() {
        return new Painted(getWidth(), getHeight(), bars, marks, pointed, getScene(), told.getFont());
    }

    /** Days to pixels and prices to pixels. */
    private record Scale(double left, double step, double low, double high, double height, int first, int last) {
        double x(double index) {
            return left + (index + 0.5) * step;
        }

        double y(double price) {
            return high > low ? TOP + (high - price) / (high - low) * height : TOP + height / 2;
        }
    }

    @Override protected void layoutChildren() {
        // The window around is laid out again and again; that alone changes nothing here.
        if (now().equals(painted)) return;
        paint();
        painted = now();
    }

    private void paint() {
        getChildren().clear();
        double width = getWidth(), height = getHeight() - TOP - (small ? 4 : BOTTOM);
        if (bars.isEmpty() || width <= 0 || height <= 0) return;

        List<Label> names = small ? List.of() : names();
        double right = small ? 2 : names.stream().mapToDouble(name -> name.prefWidth(-1)).max().orElse(40) + GAP + 2;
        int start = start(), end = end(start);
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        for (DailyBar bar : bars) {
            low = Math.min(low, (small ? bar.close() : bar.low()).doubleValue());
            high = Math.max(high, (small ? bar.close() : bar.high()).doubleValue());
        }
        for (Mark mark : marks.marks()) {
            low = Math.min(low, mark.price());
            high = Math.max(high, mark.price());
        }
        if (marks.exit() != null) {
            low = Math.min(low, marks.exit().price());
            high = Math.max(high, marks.exit().price());
        }
        scale = new Scale(2, Math.max(0.5, (width - 2 - right) / (end + 1)), low, high, height, start, end);

        zones();
        if (small) course();
        else {
            months(height);
            candles();
        }
        lines(names, width - right);
        exit();
        if (!small) {
            pointer.setStartY(TOP);
            pointer.setEndY(TOP + height);
            add(pointer);
            add(told);
        }
    }

    /** Place of the candle the marks count from. */
    private int start() {
        return marks.from() == null ? bars.size() - 1 : place(marks.from());
    }

    /** Place of the candle of a day, or of the last one before it. */
    private int place(LocalDate day) {
        for (int i = bars.size() - 1; i >= 0; i--) {
            if (!bars.get(i).session().isAfter(day)) return i;
        }
        return 0;
    }

    /** The last place that is drawn: the end of the idea, as long as that leaves most of the room to the past. */
    private int end(int start) {
        if (marks.exit() != null) return bars.size();
        int most = bars.size() - 1 + Math.max(4, bars.size() * 2 / 5);
        int least = bars.size() - 1 + (marks.marks().isEmpty() ? 1 : Math.max(3, bars.size() / 14));
        return Math.clamp(marks.ahead() <= 0 ? least : start + marks.ahead(), least, most);
    }

    private Optional<Mark> mark(Kind kind) {
        return marks.marks().stream().filter(mark -> mark.kind() == kind).findFirst();
    }

    private void zones() {
        Optional<Mark> entry = mark(Kind.ENTRY);
        if (entry.isEmpty()) return;
        double from = scale.x(scale.first()), to = marks.exit() != null ? scale.x(place(marks.exit().day())) : scale.x(scale.last()) + scale.step() / 2;
        mark(Kind.TARGET).ifPresent(target -> zone(chance, from, to, entry.get().price(), target.price()));
        mark(Kind.STOP).ifPresent(stop -> zone(risk, from, to, entry.get().price(), stop.price()));
    }

    private void zone(Rectangle zone, double from, double to, double one, double other) {
        double top = Math.min(scale.y(one), scale.y(other));
        zone.setX(from);
        zone.setY(top);
        zone.setWidth(to - from);
        zone.setHeight(Math.abs(scale.y(one) - scale.y(other)));
        getChildren().add(zone);
    }

    private void course() {
        course.getElements().clear();
        for (int i = 0; i < bars.size(); i++) {
            double x = scale.x(i), y = scale.y(bars.get(i).close().doubleValue());
            course.getElements().add(i == 0 ? new MoveTo(x, y) : new LineTo(x, y));
        }
        getChildren().add(course);
    }

    private void candles() {
        rising.getElements().clear();
        falling.getElements().clear();
        double half = Math.max(0.5, Math.min(4, scale.step() * 0.36));
        for (int i = 0; i < bars.size(); i++) {
            DailyBar bar = bars.get(i);
            double x = Math.floor(scale.x(i)) + 0.5;
            double open = scale.y(bar.open().doubleValue()), close = scale.y(bar.close().doubleValue());
            double top = Math.min(open, close), bottom = Math.max(Math.max(open, close), top + 1);
            Path path = bar.close().compareTo(bar.open()) >= 0 ? rising : falling;
            path.getElements().addAll(new MoveTo(x, scale.y(bar.high().doubleValue())), new LineTo(x, top), new MoveTo(x, bottom),
                    new LineTo(x, scale.y(bar.low().doubleValue())), new MoveTo(x - half, top), new LineTo(x + half, top), new LineTo(x + half, bottom),
                    new LineTo(x - half, bottom), new ClosePath());
        }
        getChildren().addAll(rising, falling);
    }

    private void months(double height) {
        double free = 0;
        for (int i = 1; i < bars.size(); i++) {
            LocalDate day = bars.get(i).session();
            if (day.getMonth() == bars.get(i - 1).session().getMonth()) continue;
            double x = Math.floor(scale.x(i) - scale.step() / 2) + 0.5;
            Line tick = new Line(x, TOP, x, TOP + height);
            tick.getStyleClass().add("month");
            add(tick);
            Label name = new Label(MONTH.format(day).replace(".", ""));
            name.getStyleClass().add("caption");
            add(name);
            if (x + 3 < free || x + 3 + name.prefWidth(-1) > scale.x(scale.last())) {
                getChildren().remove(name);
                continue;
            }
            place(name, x + 3, TOP + height + 1);
            free = x + 3 + name.getWidth() + 6;
        }
    }

    private List<Label> names() {
        List<Label> names = new ArrayList<>();
        for (Mark mark : marks.marks()) {
            Label name = new Label(mark.name() + " " + IdeaText.price(mark.price(), marks.currency()));
            name.getStyleClass().addAll("mark-name", style(mark.kind()));
            // Measured before it is placed, so it has to know its style now.
            add(name);
            names.add(name);
        }
        return names;
    }

    private static String style(Kind kind) {
        return switch (kind) {
            case ENTRY -> "entry";
            case STOP -> "stop";
            case TARGET -> "target";
            case LEVEL -> "level";
        };
    }

    private void lines(List<Label> names, double edge) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < marks.marks().size(); i++) order.add(i);
        order.sort(Comparator.comparingDouble(i -> scale.y(marks.marks().get(i).price())));
        double from = mark(Kind.ENTRY).isPresent() ? scale.x(scale.first()) : 0;
        double free = 0;
        for (int i : order) {
            Mark mark = marks.marks().get(i);
            double y = Math.floor(scale.y(mark.price())) + 0.5;
            Line line = new Line(from, y, small ? getWidth() : edge, y);
            line.getStyleClass().addAll("mark", style(mark.kind()));
            line.pseudoClassStateChanged(SHOWN, id(mark).equals(pointed));
            add(line);
            if (small) continue;
            // Names of prices that lie close together stand below each other.
            double top = Math.max(free, Math.min(getHeight() - LABEL, y - LABEL / 2));
            place(names.get(i), edge + GAP, top);
            free = top + LABEL;
        }
    }

    /** The dot where the idea ended. */
    private void exit() {
        if (marks.exit() == null) return;
        Circle dot = new Circle(scale.x(place(marks.exit().day())), scale.y(marks.exit().price()), small ? 3 : 4.5);
        dot.getStyleClass().addAll("exit", marks.exit().style());
        add(dot);
    }

    private void add(Node node) {
        node.setManaged(false);
        node.setMouseTransparent(true);
        getChildren().add(node);
        node.applyCss();
    }

    private static void place(Label label, double x, double y) {
        label.resizeRelocate(Math.round(x), Math.round(y), Math.ceil(label.prefWidth(-1)), Math.ceil(label.prefHeight(-1)));
    }

    /** Day and closing price below the pointer. */
    private void tell(double x) {
        int index = scale == null || x < 0 ? -1 : (int) Math.floor((x - scale.left()) / scale.step());
        boolean there = index >= 0 && index < bars.size();
        pointer.setVisible(there);
        told.setVisible(there);
        if (!there) return;
        double at = Math.floor(scale.x(index)) + 0.5;
        pointer.setStartX(at);
        pointer.setEndX(at);
        DailyBar bar = bars.get(index);
        told.setText(DAY.format(bar.session()) + "  " + IdeaText.price(bar.close(), marks.currency()));
        place(told, Math.min(at + 6, Math.max(0, scale.x(scale.last()) - told.prefWidth(-1))), 0);
    }

    // ---- for the advisors

    private static String id(Mark mark) {
        return style(mark.kind());
    }

    @Override public String heading() {
        return "Marken im Chart";
    }

    @Override public List<Item> items() {
        List<Item> items = new ArrayList<>(marks.marks().stream().map(mark -> new Item(id(mark), mark.name() + " " + IdeaText.price(mark.price(), marks.currency()))).toList());
        if (marks.exit() != null && !bars.isEmpty()) {
            items.add(new Item("exit", marks.exit().state().label() + " am " + DAY.format(marks.exit().day()) + " bei " + IdeaText.price(marks.exit().price(), marks.currency())));
        }
        return items;
    }

    @Override public Optional<Spot> show(String id) {
        if (id.equals("exit") && marks.exit() != null && scale != null) return Optional.of(new Spot(this, () -> marks.exit() == null ? null
                : new BoundingBox(scale.x(place(marks.exit().day())) - 8, scale.y(marks.exit().price()) - 8, 16, 16)));
        Mark mark = marks.marks().stream().filter(one -> id(one).equals(id)).findFirst().orElse(null);
        if (mark == null || scale == null) return Optional.empty();
        pointed = id;
        requestLayout();
        return Optional.of(new Spot(this, () -> spot(mark)));
    }

    private Bounds spot(Mark mark) {
        if (scale == null || !marks.marks().contains(mark)) return null;
        double y = scale.y(mark.price());
        return new BoundingBox(scale.x(scale.first()), y - LABEL / 2, getWidth() - scale.x(scale.first()), LABEL);
    }

    @Override public void release() {
        pointed = null;
        requestLayout();
    }
}
