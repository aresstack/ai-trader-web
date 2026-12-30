package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.application.finder.Payoff;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable.Choice;
import demo.ui.fx.present.Presentable.Item;
import demo.ui.fx.present.Presentable.Spot;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * What the products bring, whatever the share does: the picture of gain and loss over its price, and "what if" in the
 * user's hands: he moves the price in the picture, the day and the fluctuation on the lines below it, and reads the
 * result of every product above it. It begins with what he expects and returns to that whenever he says something new.
 */
final class PayoffView extends VBox implements AutoCloseable {
    /** The fluctuation is moved by up to this part of itself, up and down. */
    private static final double MOST_SHIFT = 0.5;
    /** Below this height and from this width on names and lines stand beside the picture. */
    private static final double LOW = 330, WIDE = 600, LEAST_NAMES = 270, MOST_NAMES = 380;
    private static final String BACK = "Zurück zu deiner Erwartung";

    /**
     * What there is to look at.
     *
     * @param unit   what prices of the underlying are written in
     * @param share  "Aktie" or "Index"
     * @param levels prices that mean something
     */
    record Subject(List<Compared.Wanted> wanted, Expectation expectation, MarketInputs inputs, String unit, String share, List<PayoffChart.Level> levels, LocalDate today) {
        Subject {
            wanted = List.copyOf(wanted);
            levels = List.copyOf(levels);
        }

        /**
         * @param frame  what was found or worked out last: expectation and prices all products are looked at with
         * @param chosen the terms whose barrier stands in the picture; null for none
         */
        static Subject of(Result frame, List<Compared.Wanted> wanted, DerivativeTerms chosen, LocalDate today) {
            double now = frame.inputs().underlyingPrice().value().doubleValue(), target = frame.expectation().target().doubleValue();
            boolean moves = Math.abs(target / now - 1) > 0.002;
            List<PayoffChart.Level> levels = new ArrayList<>();
            levels.add(new PayoffChart.Level("now", moves ? "heute" : "heute und Ziel", now));
            if (moves) levels.add(new PayoffChart.Level("target", "Ziel", target));
            if (frame.expectation().stop() != null) levels.add(new PayoffChart.Level("stop", "Stopp", frame.expectation().stop().doubleValue()));
            if (chosen != null && chosen.barrier() != null) levels.add(new PayoffChart.Level("barrier", barrier(chosen), chosen.barrier().doubleValue()));
            return new Subject(wanted, frame.expectation(), frame.inputs(), frame.unit(), frame.request().underlying().isIndex() ? "Index" : "Aktie", levels, today);
        }

        BigDecimal now() {
            return inputs.underlyingPrice().value();
        }
    }

    /** What the barrier of a product is called. */
    static String barrier(DerivativeTerms terms) {
        return terms.type() == ProductType.TURBO_LONG || terms.type() == ProductType.TURBO_SHORT ? "Knock-out" : "Barriere";
    }

    /** What was worked out for a subject; the lines alone change with the question. */
    private record Worked(Subject subject, List<Compared> products, Payoff.Frame frame) {
        static Worked of(Subject subject, DerivativeAnalysis analysis) {
            List<Compared> products = Compared.of(subject, analysis);
            BigDecimal volatility = subject.inputs().volatility().value();
            Payoff.Frame frame = products.isEmpty() ? null : Payoff.frame(products.stream().map(Compared::purchase).toList(), subject.expectation(), volatility == null ? 0 : volatility.doubleValue());
            return new Worked(subject, products, frame);
        }

        List<PayoffChart.Curve> curves(Payoff.Question question) {
            return products.stream().map(product -> new PayoffChart.Curve(product.key(), product.slot(), product.chosen(),
                    Payoff.line(product.purchase(), frame, question.day(), question.volatilityShift()))).toList();
        }
    }

    /** Ids of the two lines below the picture, for pointing at them. */
    private static final String DAY = "payoff-day", FLUCTUATION = "payoff-fluctuation";

    private final Executor worker;
    private final DerivativeAnalysis analysis;
    private final Label words = new Label();
    private final IconButton back = new IconButton(Icons.TARGET, BACK), compare = new IconButton(Icons.LAYERS, "");
    private final HBox head = new HBox(4);
    private final PayoffLegend legend = new PayoffLegend();
    private final PayoffChart chart;
    private final AskLine day = new AskLine("finder-payoff-day", "Tag", "Der Tag, an dem du verkaufst. Der Zeitwert schmilzt bis zum letzten Tag, in den letzten Wochen am schnellsten."),
            fluctuation = new AskLine("finder-payoff-fluctuation", "Schwankung", "Wie viel Bewegung der Markt erwartet (implizite Volatilität). Erwartet er mehr, wird das Produkt teurer, bei weniger billiger. "
                    + "Nach Quartalszahlen lässt sie oft nach.");
    private Subject subject;
    private Worked worked;
    private Payoff.Question question;
    private Double looked;
    private String marked;
    private boolean working, again, closed;
    private Consumer<List<Compared>> workedOut = products -> { };

    PayoffView(Executor worker, DerivativeAnalysis analysis) {
        super(4);
        this.worker = worker;
        this.analysis = analysis;
        setId("finder-payoff");
        getStyleClass().add("payoff");
        words.setId("finder-payoff-question");
        words.getStyleClass().add("question");
        words.setMinWidth(0);
        words.setMaxWidth(Double.MAX_VALUE);
        Tooltip tip = new Tooltip("Was du gewinnst oder verlierst, wenn der Kurs an diesem Tag dort steht, nach Spanne und Gebühren. Den Kurs wählst du mit der Maus im Bild, den Tag und die Schwankung darunter.");
        tip.setWrapText(true);
        tip.setMaxWidth(380);
        words.setTooltip(tip);
        HBox.setHgrow(words, Priority.ALWAYS);
        back.setId("finder-payoff-back");
        back.setOnAction(event -> expected());
        AdvisorMay.press(back);
        compare.setId("finder-payoff-compare");
        AdvisorMay.press(compare);
        compare.setVisible(false);
        compare.managedProperty().bind(compare.visibleProperty());
        head.getChildren().addAll(words, back, compare);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMinHeight(20);
        head.setPrefHeight(20);
        chart = new PayoffChart(new PayoffChart.Questions() {
            @Override public double result(String key, double price) {
                return outcome(key, price).map(outcome -> outcome.result().amount().doubleValue()).orElse(Double.NaN);
            }

            @Override public void ask(double price) {
                PayoffView.this.ask(question.at(price));
            }

            @Override public void look(Double price) {
                looked = price;
                say();
            }
        });
        VBox.setVgrow(chart, Priority.ALWAYS);
        day.setOnMoved(place -> ask(question.on(dayAt(place))));
        fluctuation.setOnMoved(place -> ask(question.shifted(shiftAt(place))));
        double captions = Math.max(day.captionWidth(), fluctuation.captionWidth());
        day.align(captions);
        fluctuation.align(captions);
        legend.setOnPoint(chart::point);
        getChildren().addAll(head, legend, chart, day, fluctuation);
        setMinSize(0, 0);
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene == null) return;
            // Only on screen the texts know how wide they are.
            Platform.runLater(() -> {
                double wide = Math.max(day.captionWidth(), fluctuation.captionWidth());
                day.align(wide);
                fluctuation.align(wide);
            });
        });
        blank();
    }

    /** In a low and wide place the picture stands beside its names and lines instead of between them. */
    private boolean aside() {
        return getHeight() > 0 && getHeight() < LOW && getWidth() >= WIDE;
    }

    @Override protected void layoutChildren() {
        if (!aside()) {
            super.layoutChildren();
            return;
        }
        Insets edge = getInsets();
        double left = edge.getLeft(), top = edge.getTop(), width = getWidth() - left - edge.getRight(), height = getHeight() - top - edge.getBottom(), names = Math.round(Math.max(LEAST_NAMES, Math.min(MOST_NAMES, width * 0.42))),
                from = left + width - names, days = day.prefHeight(names), moves = fluctuation.prefHeight(names);
        chart.resizeRelocate(left, top, width - names - 14, height);
        head.resizeRelocate(from, top, names, head.prefHeight(-1));
        legend.resizeRelocate(from, top + head.prefHeight(-1) + 4, names, legend.prefHeight(names));
        fluctuation.resizeRelocate(from, top + height - moves, names, moves);
        day.resizeRelocate(from, top + height - moves - 2 - days, names, days);
    }

    /** Told every product with the purchase its figures come from, whenever they were worked out anew. */
    void setOnWorked(Consumer<List<Compared>> listener) {
        workedOut = listener;
    }

    /** Offers a button beside the question that leads to the same products as a table. */
    void setOnCompare(String text, Runnable opens) {
        compare.setTooltipText(text);
        compare.setOnAction(event -> opens.run());
        compare.setVisible(true);
    }

    /** Told the product whose name the user clicked. */
    void setOnPick(Consumer<String> listener) {
        legend.setOnPick(listener);
    }

    /** Told the product the user takes out of the picture. */
    void setOnRelease(Consumer<String> listener) {
        legend.setOnRelease(listener);
    }

    // ── What it shows ───────────────────────────────────────────

    /** Null empties the picture. */
    void show(Subject next) {
        if (java.util.Objects.equals(next, subject)) return;
        boolean asksAnew = subject == null || next == null || !next.expectation().equals(subject.expectation());
        subject = next;
        if (next == null) {
            blank();
            return;
        }
        if (asksAnew) question = Payoff.Question.of(next.expectation());
        work();
    }

    private void blank() {
        worked = null;
        looked = null;
        question = null;
        words.setText("");
        back.setVisible(false);
        legend.show(List.of());
        chart.show(null);
        day.off("");
        fluctuation.off("");
        workedOut.accept(List.of());
    }

    private Payoff.Question expectation() {
        return Payoff.Question.of(subject.expectation());
    }

    /** What the user expects, instead of what he has tried out. */
    void expected() {
        if (subject != null) ask(expectation());
    }

    Payoff.Question question() {
        return question;
    }

    void ask(Payoff.Question next) {
        if (subject == null || next.equals(question)) return;
        boolean lines = next.day() != question.day() || next.volatilityShift() != question.volatilityShift();
        question = next;
        say();
        if (lines) work();
    }

    /** Works out the purchases and the lines beside the user interface; while that goes on only the last wish is kept. */
    private void work() {
        again = working;
        if (working) return;
        working = true;
        Subject about = subject;
        Payoff.Question asked = question;
        Worked known = worked != null && worked.subject().equals(about) ? worked : null;
        worker.execute(() -> {
            Worked next = known;
            List<PayoffChart.Curve> curves = List.of();
            try {
                if (next == null) next = Worked.of(about, analysis);
                if (next.frame() != null) curves = next.curves(asked);
            } catch (RuntimeException impossible) {
                next = null;
            }
            Worked done = next;
            List<PayoffChart.Curve> drawn = curves;
            Platform.runLater(() -> {
                working = false;
                if (closed || subject == null) return;
                if (about.equals(subject)) take(done, drawn);
                if (again || !about.equals(subject)) work();
            });
        });
    }

    private void take(Worked next, List<PayoffChart.Curve> curves) {
        boolean other = worked != next;
        worked = next;
        if (next == null || curves.isEmpty()) {
            chart.show(null);
            legend.show(List.of());
            workedOut.accept(List.of());
            return;
        }
        if (other) workedOut.accept(next.products());
        chart.show(new PayoffChart.Picture(next.frame(), curves, subject.levels(), subject.unit()));
        say();
    }

    private Optional<Outcome> outcome(String key, double price) {
        if (worked == null) return Optional.empty();
        return worked.products().stream().filter(product -> product.key().equals(key)).findFirst().map(product -> product.purchase().sell(price, question.day(), question.volatilityShift()));
    }

    /** The question in words and what comes out of it; at the price below the mouse while it rests on the picture. */
    private void say() {
        if (subject == null || worked == null || worked.frame() == null) return;
        double price = looked != null ? looked : question.price();
        String when = question.day() == 0 ? " heute" : " am " + OpinionText.day(subject.today().plusDays(question.day()), subject.today());
        words.setText(subject.share() + when + " bei " + OpinionText.level(BigDecimal.valueOf(price), subject.now(), subject.unit()));
        back.setVisible(!question.equals(expectation()));
        List<PayoffLegend.Entry> entries = new ArrayList<>();
        for (Compared product : worked.products()) {
            Outcome outcome = product.purchase().sell(price, question.day(), question.volatilityShift());
            entries.add(new PayoffLegend.Entry(product.key(), product.slot(), product.name(), product.chosen(), product.held(),
                    AnswerText.signed(outcome.result()), AlertText.signedPercent(outcome.percent().doubleValue() * 100)));
        }
        legend.show(entries);
        chart.ask(question.price());
        dayLine();
        fluctuationLine();
    }

    // ── The day ─────────────────────────────────────────────────

    /** The first half of the line leads to the day of the expectation, the second as far as the products go. */
    private int dayAt(double place) {
        int target = subject.expectation().days(), last = worked == null || worked.frame() == null ? target : worked.frame().lastDay();
        if (last <= target) return (int) Math.round(place * target);
        return (int) Math.round(place <= 0.5 ? place * 2 * target : target + (place - 0.5) * 2 * (last - target));
    }

    private double placeOf(int asked) {
        int target = subject.expectation().days(), last = worked.frame().lastDay();
        if (last <= target) return asked / (double) target;
        return asked <= target ? asked / (2.0 * target) : 0.5 + (asked - target) / (2.0 * (last - target));
    }

    private void dayLine() {
        int target = subject.expectation().days(), last = worked.frame().lastDay();
        List<AskLine.Stop> stops = new ArrayList<>(List.of(new AskLine.Stop(0, "heute"), new AskLine.Stop(placeOf(target), "Ziel")));
        if (last > target) stops.add(new AskLine.Stop(1, OpinionText.shortDay(subject.today().plusDays(last))));
        String text = question.day() == 0 ? "heute" : question.day() == target ? "Ziel" : question.day() == last ? stops.getLast().name() : OpinionText.day(subject.today().plusDays(question.day()), subject.today());
        day.show(stops, Math.max(0, Math.min(1, placeOf(question.day()))), text);
    }

    // ── The fluctuation ─────────────────────────────────────────

    /** The volatility in the price of the chosen product, otherwise the highest in one of the others; zero when none depends on it. */
    private double volatility() {
        double chosen = 0, others = 0;
        for (Compared product : worked.products()) {
            double own = product.purchase().curve().volatility().orElse(0);
            if (product.chosen()) chosen = own;
            others = Math.max(others, own);
        }
        return chosen > 0 ? chosen : others;
    }

    /** In whole points. */
    private double shiftAt(double place) {
        double most = volatility() * MOST_SHIFT;
        return Math.round((place - 0.5) * 2 * most * 100) / 100.0;
    }

    private void fluctuationLine() {
        double usual = volatility();
        if (usual <= 0) {
            fluctuation.off("Der Preis hängt hier nicht davon ab, wie viel Bewegung der Markt erwartet.");
            return;
        }
        double shift = question.volatilityShift();
        String text = shift == 0 ? "wie heute" : Math.round((usual + shift) * 100) + " % statt " + Math.round(usual * 100) + " %";
        fluctuation.show(List.of(new AskLine.Stop(0, "ruhiger"), new AskLine.Stop(0.5, "wie heute"), new AskLine.Stop(1, "unruhiger")),
                Math.max(0, Math.min(1, 0.5 + shift / (2 * usual * MOST_SHIFT))), text);
    }

    // ── For the advisors ────────────────────────────────────────

    /** What can be pointed at: the whole picture, every product with its result, the line without gain and loss, and the lines below. */
    List<Item> items() {
        if (chart.picture() == null) return List.of();
        List<Item> items = new ArrayList<>();
        items.add(new Item("Auszahlungsbild", "Auszahlungsbild: Gewinn oder Verlust über dem Kurs. " + words.getText()));
        for (PayoffLegend.Entry entry : legend.entries()) items.add(new Item("payoff:" + entry.key(), entry.name() + ": " + entry.result() + " (" + entry.percent() + ")"));
        items.add(new Item("payoff-zero", "Nulllinie im Auszahlungsbild: darüber gewinnst du, darunter verlierst du"));
        if (!day.isOff()) items.add(new Item(DAY, "Tag im Auszahlungsbild (" + day.words() + ")"));
        if (!fluctuation.isOff()) items.add(new Item(FLUCTUATION, "Schwankung im Auszahlungsbild (" + fluctuation.words() + ")"));
        return items;
    }

    Optional<Spot> point(String id) {
        if (items().stream().noneMatch(item -> item.id().equals(id))) return Optional.empty();
        if (id.equals("Auszahlungsbild")) return Optional.of(new Spot(chart, chart::plot));
        if (id.equals("payoff-zero")) return Optional.of(new Spot(chart, chart::zero));
        if (id.equals(DAY)) return Optional.of(new Spot(day, day::getLayoutBounds));
        if (id.equals(FLUCTUATION)) return Optional.of(new Spot(fluctuation, fluctuation::getLayoutBounds));
        marked = id.substring("payoff:".length());
        chart.point(marked);
        return Optional.of(new Spot(chart, () -> chart.dot(id.substring("payoff:".length()))));
    }

    void release() {
        if (marked != null) chart.point(null);
        marked = null;
    }

    /** The lines below the picture, as settings an advisor reads and sets. */
    List<Choice> choices() {
        if (worked == null || worked.frame() == null || question == null) return List.of();
        List<Choice> choices = new ArrayList<>();
        int target = subject.expectation().days(), last = worked.frame().lastDay();
        List<String> days = new ArrayList<>(List.of("heute", "Zieltag"));
        if (last > target) days.add("letzter Tag");
        String now = question.day() == 0 ? "heute" : question.day() == target ? "Zieltag" : question.day() == last ? "letzter Tag" : day.words();
        choices.add(new Choice("Tag im Auszahlungsbild", now, days, wanted -> ask(question.on(wanted.equals("heute") ? 0 : wanted.equals("Zieltag") ? target : last)), DAY));
        double shift = question.volatilityShift();
        if (!fluctuation.isOff()) choices.add(new Choice("Schwankung im Auszahlungsbild",
                shift == 0 ? "wie heute" : (shift < 0 ? "ruhiger, " : "unruhiger, ") + fluctuation.words(), List.of("ruhiger", "wie heute", "unruhiger"),
                wanted -> ask(question.shifted(wanted.equals("wie heute") ? 0 : shiftAt(wanted.equals("ruhiger") ? 0.25 : 0.75))), FLUCTUATION));
        return choices;
    }

    // ── For tests ───────────────────────────────────────────────

    /** Whether everything asked for is painted. */
    boolean settled() {
        return !working && (subject == null || worked != null && worked.subject().equals(subject));
    }

    PayoffChart chart() {
        return chart;
    }

    PayoffLegend legend() {
        return legend;
    }

    AskLine day() {
        return day;
    }

    AskLine fluctuation() {
        return fluctuation;
    }

    String words() {
        return words.getText();
    }

    @Override public void close() {
        closed = true;
    }
}
