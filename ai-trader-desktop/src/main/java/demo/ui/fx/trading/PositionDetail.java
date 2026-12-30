package demo.ui.fx.trading;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.trading.position.PositionNote;
import com.aresstack.aitrader.application.trading.position.PositionNote.Step;
import com.aresstack.aitrader.application.trading.position.PositionRange;
import com.aresstack.aitrader.application.trading.position.WatchedPosition;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.InstrumentCard;
import demo.ui.fx.workspace.DesktopContext;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/** Everything about one position: what it has brought and may still bring, what is the matter, its course and what can be done. */
final class PositionDetail extends VBox implements AutoCloseable {
    /** A button that says why it is greyed out; a disabled one shows no tooltip itself. */
    private final class Deed extends StackPane {
        private final Button button = new Button();
        private final Tooltip tip = PlanPriceField.tip(" .");
        private final Step step;

        Deed(String id, String name, String icon, Step step) {
            this.step = step;
            button.setId(id);
            button.setText(name);
            button.setGraphic(Icons.of(icon, 14));
            button.setGraphicTextGap(5);
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.getStyleClass().add("plan-deed");
            button.setOnAction(event -> {
                if (held != null) deeds.run(held, new PositionNote(PositionNote.Topic.RUNNING, PositionNote.Urgency.CALM, name, "", step, null, null));
            });
            getChildren().add(button);
            Tooltip.install(this, tip);
        }

        /** @param advised whether it is what helps right now */
        void show(boolean advised) {
            String gap = deeds.gap(held, step);
            button.setDisable(!gap.isEmpty());
            button.pseudoClassStateChanged(ADVISED, advised && gap.isEmpty());
            tip.setText(gap.isEmpty() ? deeds.meaning(held, step, null, null) : gap);
        }
    }

    /** What the position brings at its stop or at its target; while it has none, the button that sets it stands there. */
    private static final class Limit extends StackPane {
        private final BigFigure figure;
        private final Button button;
        private final StackPane holder;
        private final Tooltip tip = PlanPriceField.tip(" .");
        private final String name;

        Limit(String id, String name, Runnable set) {
            this.name = name;
            figure = new BigFigure("position-at-" + id, "am " + name);
            button = new Button(name + " setzen", Icons.of(Icons.BELL, 14));
            button.setId("position-set-" + id);
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.getStyleClass().add("plan-deed");
            button.setOnAction(event -> set.run());
            holder = new StackPane(button);
            holder.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            Tooltip.install(holder, tip);
            setAlignment(Pos.CENTER_LEFT);
            getChildren().addAll(figure, holder);
        }

        void show(WatchedPosition now, PositionRange.Mark mark, OptionalDouble way, String meaning, String gap, String deed) {
            visible(figure, mark != null);
            visible(holder, mark == null);
            if (mark == null) {
                button.setDisable(!gap.isEmpty());
                tip.setText(gap.isEmpty() ? deed : gap);
                return;
            }
            Optional<BigDecimal> then = now.resultAt(mark);
            figure.show(then.map(TradingText::roundEuro).orElse(""), meaning + " und du dann verkaufst" + (now.range().underlying() ? ", gerechnet für heute" : "")
                    + ". Vor der Gebühr. " + name + " " + PositionWords.origin(mark) + ".", then.map(BigDecimal::signum).orElse(0));
            figure.meaning("am " + name + " " + PositionWords.price(mark.price(), now.range())
                    + (way.isPresent() && way.getAsDouble() > 0 ? ", noch " + AlertText.percent(way.getAsDouble()) : ""));
        }
    }

    private static final PseudoClass ADVISED = PseudoClass.getPseudoClass("advised");
    /** What stands in the row of buttons anyway. */
    private static final Set<Step> ROW = EnumSet.of(Step.SELL, Step.PLAN, Step.SUCCESSOR, Step.CHART);

    private final PositionDeeds deeds;
    private final Button back = new IconButton(Icons.ARROW_LEFT, "Zurück zur Liste");
    private final Label name = new Label();
    private final Label about = new Label();
    private final BigFigure result = new BigFigure("position-result", "Ergebnis");
    private final Limit atStop, atTarget;
    private final VBox notes = new VBox(8);
    private final List<PositionNoteRow> rows = new ArrayList<>();
    private final PositionNoteRow.Help help;
    private final PositionChart chart;
    private final Deed sell = new Deed("position-sell", "Verkaufen", Icons.TICKET, Step.SELL);
    private final Deed plan = new Deed("position-plan", "Handelsplan", Icons.TARGET, Step.PLAN);
    private final Deed successor = new Deed("position-successor", "Nachfolger", Icons.SWAP, Step.SUCCESSOR);
    private final Deed bigChart = new Deed("position-open-chart", "Chart", Icons.CANDLES, Step.CHART);
    private final VBox judged = new VBox(3);
    private final ProductView product;
    private WatchedPosition held;
    private List<IdeaReason> said = List.of(), against = List.of();

    PositionDetail(DesktopContext context, PositionDeeds deeds, Runnable toList) {
        super(9);
        this.deeds = deeds;
        help = deeds.of(() -> held);
        getStyleClass().add("position-detail");
        setId("position-detail");
        back.setId("position-back");
        back.setOnAction(event -> toList.run());
        name.setId("position-title");
        name.getStyleClass().add("heading");
        name.setMinWidth(0);
        name.setWrapText(true);
        name.setMinHeight(Region.USE_PREF_SIZE);
        InstrumentCard.install(name, () -> held == null ? null : held.position().instrument(), context.research().findOr(ProductLinks.class, ProductLinks.none()));
        about.getStyleClass().add("muted");
        about.setWrapText(true);
        about.setMinHeight(Region.USE_PREF_SIZE);
        HBox title = new HBox(6, back, name);
        title.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(name, Priority.ALWAYS);
        atStop = new Limit("stop", "Stopp", () -> deeds.stop(held, proposal(held)));
        atTarget = new Limit("target", "Ziel", () -> deeds.target(held));
        FlowPane figures = new FlowPane(22, 6, result, atStop, atTarget);
        FlowPane actions = new FlowPane(6, 6, sell, plan, successor, bigChart);
        for (Deed deed : List.of(plan, successor, bigChart)) AdvisorMay.press(deed.button);
        chart = new PositionChart(context);
        VBox.setVgrow(chart, Priority.ALWAYS);
        product = ProductView.of(context.research(), ProductView.Size.SMALL);
        judged.getStyleClass().add("position-judged");
        getChildren().addAll(new VBox(1, title, about), figures, notes, actions, chart, product, judged);
        withBack(false);
    }

    /** Whether the way back to the list is needed, because it stands in the list's place. */
    void withBack(boolean needed) {
        visible(back, needed);
    }

    void show(WatchedPosition now, LocalDate today, ZoneId zone) {
        held = now;
        OwnPosition position = now.position();
        String paper = PositionWords.paper(now);
        name.setText(paper.isEmpty() ? PositionWords.name(now) : now.link().known() ? paper + " auf " + PositionWords.name(now) : PositionWords.name(now));
        about.setText(PositionWords.place(position) + " · " + PositionWords.bought(position, today, zone));
        figures(now);
        List<PositionNote> all = said(now);
        while (rows.size() < all.size()) {
            PositionNoteRow row = new PositionNoteRow(help);
            rows.add(row);
            notes.getChildren().add(row);
        }
        for (int i = 0; i < rows.size(); i++) {
            boolean used = i < all.size();
            visible(rows.get(i), used);
            if (used) rows.get(i).show(all.get(i), all.get(i).step() == Step.NONE || ROW.contains(all.get(i).step()) ? null : all.get(i));
        }
        visible(notes, !all.isEmpty());
        Step helps = now.urgent() ? now.notes().getFirst().step() : Step.NONE;
        for (Deed deed : List.of(sell, plan, successor, bigChart)) deed.show(deed.step == helps);
        visible(successor, now.link().product() && now.link().lastDay().isPresent());
        chart.show(now);
        judge(now.advice());
        product.show(position.instrument());
    }

    /** Without what the figures above say already: how far the stop is, or that there is none. */
    private static List<PositionNote> said(WatchedPosition now) {
        return now.notes().stream().filter(note -> note.topic() != PositionNote.Topic.NO_STOP && (note.topic() != PositionNote.Topic.RUNNING || now.notes().getFirst() == note))
                .map(note -> note.topic() == PositionNote.Topic.RUNNING ? new PositionNote(note.topic(), note.urgency(), note.title(), "", note.step(), null, null) : note).toList();
    }

    /** Where the advice puts the stop of a position that has none; {@code null} when it names no price. */
    private static BigDecimal proposal(WatchedPosition now) {
        return now.notes().stream().filter(note -> note.topic() == PositionNote.Topic.NO_STOP).map(PositionNote::price).filter(Objects::nonNull).findFirst().orElse(null);
    }

    // ── What it has brought and may bring ───────────────────────

    private void figures(WatchedPosition now) {
        OwnPosition position = now.position();
        PositionRange range = now.range();
        String percent = PositionWords.percent(position), sum = PositionWords.result(position);
        // Where the bank names no cost there may still be the percentage.
        result.show(sum.isEmpty() ? percent : sum, position.value() == null ? "Ohne Kurs lässt sich das Ergebnis nicht sagen."
                : "Wert jetzt " + TradingText.money(new Money(position.value(), position.currency())) + ", vor der Gebühr für den Verkauf.", PositionWords.direction(position));
        result.meaning(percent.isEmpty() || sum.isEmpty() ? "Ergebnis" : "Ergebnis, " + percent);
        String share = ProductText.underlying(range.underlying() ? now.link().subject() : position.instrument());
        String then = "So viel bleibt unterm Strich, wenn " + (range.underlying() ? share : "der Kurs"), gap = deeds.gap(now, Step.STOP);
        String advised = now.notes().stream().filter(note -> note.topic() == PositionNote.Topic.NO_STOP).map(PositionNote::text).findFirst().map(text -> text + " ").orElse("");
        atStop.show(now, range.stop(), range.toStop(), then + " auf den Stopp " + (range.rising() ? "fällt" : "steigt"), gap,
                advised + deeds.meaning(now, Step.STOP, null, proposal(now)));
        atTarget.show(now, range.target(), range.toTarget(), then + " das Ziel erreicht", gap, PositionDeeds.TARGET);
    }

    // ── What the rules of the trade ideas say ───────────────────

    private void judge(PositionAdvice advice) {
        List<IdeaReason> pro = advice == null ? List.of() : advice.reasons(), contra = advice == null ? List.of() : advice.objections();
        visible(judged, !pro.isEmpty() || !contra.isEmpty());
        if (pro.equals(said) && contra.equals(against)) return;
        said = pro;
        against = contra;
        judged.getChildren().clear();
        reasons("Dafür", pro);
        reasons("Dagegen", contra);
    }

    private void reasons(String heading, List<IdeaReason> reasons) {
        if (reasons.isEmpty()) return;
        judged.getChildren().add(TradingUi.caption(heading));
        for (IdeaReason reason : reasons) {
            Label line = new Label(reason.text());
            line.setWrapText(true);
            line.setMinHeight(Region.USE_PREF_SIZE);
            judged.getChildren().add(line);
        }
    }

    PositionChart chart() {
        return chart;
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }

    @Override public void close() {
        chart.close();
        product.close();
    }
}
