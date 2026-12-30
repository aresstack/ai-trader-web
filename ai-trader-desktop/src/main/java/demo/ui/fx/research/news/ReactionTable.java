package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.reaction.PriceReaction;
import com.aresstack.aitrader.application.news.reaction.ReactionText;
import demo.ui.fx.research.news.StoryValues.Value;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.StyleSwitch;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * What the prices behind an open story made of it, one line per security: its course with the moment of the report marked,
 * and how far it went in the first hour, on the first trading day and since. Where there is little room the course goes
 * first, then the first day, then the first hour; no name and no percentage is ever cut.
 */
final class ReactionTable extends Region {
    /**
     * @param value    what a click on the name opens; null for a security the window shows already
     * @param reaction null while nobody knows it
     */
    record Entry(String name, String details, Value value, PriceReaction reaction) {
        private boolean same(Entry other) {
            return name.equals(other.name) && details.equals(other.details) && java.util.Objects.equals(value, other.value);
        }
    }

    private static final double GAP = 14, LEAST = 60, MOST = 190, HIGH = 26, PAD = 1;
    /** The columns in the order they are shown; the first ones give way first. */
    private static final List<Function<PriceReaction, Double>> MOVES = List.of(PriceReaction::hour, PriceReaction::day, PriceReaction::since);
    private static final List<Integer> LEAVING = List.of(1, 0);

    /** One security. */
    private final class Row {
        private final Label name = new Label(), opens = new Label();
        private final Sparkline course = new Sparkline();
        /** The course itself lets the mouse through, so its tooltip hangs here. */
        private final StackPane field = new StackPane(course);
        private final List<Label> moves = List.of(new Label(), new Label(), new Label());
        private final Tooltip tip = new Tooltip();

        Row(Entry entry) {
            name.setText(entry.name());
            name.getStyleClass().add(entry.value() == null ? "story-own" : "story-value");
            name.setTooltip(new Tooltip(entry.details()));
            if (entry.value() != null) {
                name.setOnMouseClicked(event -> {
                    if (event.getButton() == MouseButton.PRIMARY) voice.open(entry.value());
                });
                name.setOnContextMenuRequested(event -> {
                    voice.menu(entry.value(), name, event.getScreenX(), event.getScreenY());
                    event.consume();
                });
            }
            opens.getStyleClass().add("story-note");
            for (Label move : moves) {
                move.getStyleClass().add("reaction-move");
                move.setAlignment(Pos.CENTER_RIGHT);
            }
        }

        void show(Entry entry) {
            PriceReaction reaction = entry.reaction();
            boolean traded = reaction != null && reaction.traded();
            for (int k = 0; k < moves.size(); k++) {
                Double percent = traded ? MOVES.get(k).apply(reaction) : null;
                moves.get(k).setText(ReactionText.move(percent));
                StyleSwitch.move(moves.get(k), ReactionText.direction(percent));
            }
            opens.setText(reaction == null || traded ? "" : ReactionText.opens(reaction, voice.now(), voice.zone()));
            if (reaction == null) {
                course.clear();
                Tooltip.uninstall(field, tip);
                moves.forEach(move -> move.setTooltip(null));
                return;
            }
            course.around(reaction.line().prices(), reaction.line().known());
            tip.setText(ValueTag.told(entry.name(), reaction, voice));
            Tooltip.install(field, tip);
            moves.forEach(move -> move.setTooltip(tip));
        }

        List<Node> nodes() {
            List<Node> nodes = new ArrayList<>(List.of(name, field, opens));
            nodes.addAll(moves);
            return nodes;
        }
    }

    private final StoryRow.Voice voice;
    private final List<Label> heads = List.of(new Label(ReactionText.HOUR), new Label(ReactionText.DAY), new Label(ReactionText.SINCE));
    private final List<Row> rows = new ArrayList<>();
    private List<Entry> entries = List.of();
    private boolean awaited;

    ReactionTable(StoryRow.Voice voice) {
        this.voice = voice;
        getStyleClass().add("reaction-table");
        for (Label head : heads) {
            head.getStyleClass().add("reaction-head");
            head.setAlignment(Pos.CENTER_RIGHT);
        }
        getChildren().addAll(heads);
    }

    /** @param awaited whether an answer may still come, so that its place is kept free and nothing moves when it does */
    void show(List<Entry> shown, boolean awaited) {
        boolean same = shown.size() == entries.size();
        for (int k = 0; same && k < shown.size(); k++) same = shown.get(k).same(entries.get(k));
        if (!same) {
            rows.clear();
            shown.forEach(entry -> rows.add(new Row(entry)));
            List<Node> nodes = new ArrayList<>(heads);
            rows.forEach(row -> nodes.addAll(row.nodes()));
            getChildren().setAll(nodes);
        }
        entries = List.copyOf(shown);
        this.awaited = awaited;
        for (int k = 0; k < rows.size(); k++) rows.get(k).show(entries.get(k));
        requestLayout();
    }

    /** Whether any security has a move in this column. */
    private boolean used(int column) {
        return rows.stream().anyMatch(row -> !row.moves.get(column).getText().isEmpty());
    }

    private double column(int column) {
        double wide = heads.get(column).prefWidth(-1);
        for (Row row : rows) wide = Math.max(wide, row.moves.get(column).prefWidth(-1));
        return Math.ceil(wide);
    }

    private boolean told() {
        return entries.stream().anyMatch(entry -> entry.reaction() != null);
    }

    private double head() {
        return awaited || told() ? Math.ceil(heads.getFirst().prefHeight(-1)) : 0;
    }

    private double line() {
        double high = rows.isEmpty() ? 0 : rows.getFirst().name.prefHeight(-1);
        return Math.ceil(awaited || told() ? Math.max(HIGH, high) : high) + 2 * PAD;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return 420;
    }

    @Override protected double computeMaxWidth(double height) {
        return Double.MAX_VALUE;
    }

    @Override protected double computePrefHeight(double width) {
        return rows.isEmpty() ? 0 : head() + rows.size() * line();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), head = head(), high = line();
        double names = 0, waiting = 0;
        for (Row row : rows) {
            names = Math.max(names, Math.ceil(row.name.prefWidth(-1)));
            if (!row.opens.getText().isEmpty()) waiting = Math.max(waiting, Math.ceil(row.opens.prefWidth(-1)));
        }
        List<Integer> columns = new ArrayList<>();
        double numbers = 0;
        for (int k = 0; k < heads.size(); k++) {
            if (!used(k)) continue;
            columns.add(k);
            numbers += column(k) + GAP;
        }
        for (int leaving : LEAVING) {
            if (names + numbers <= width || !columns.contains(leaving)) continue;
            columns.remove((Integer) leaving);
            numbers -= column(leaving) + GAP;
        }
        double right = Math.max(numbers, waiting > 0 ? waiting + GAP : 0);
        double course = Math.min(MOST, width - names - right - GAP);
        // The numbers stand beside the course, not at the far edge of a wide window.
        double end = course < LEAST ? Math.min(width, names + Math.max(right, GAP)) : names + GAP + course + right;

        for (int k = 0; k < heads.size(); k++) heads.get(k).setVisible(columns.contains(k));
        double at = end;
        for (int k = columns.size() - 1; k >= 0; k--) {
            int column = columns.get(k);
            double wide = column(column);
            heads.get(column).resizeRelocate(at - wide, 0, wide, head);
            for (int line = 0; line < rows.size(); line++) rows.get(line).moves.get(column).resizeRelocate(at - wide, head + line * high, wide, high);
            at -= wide + GAP;
        }
        for (int line = 0; line < rows.size(); line++) {
            Row row = rows.get(line);
            double y = head + line * high;
            row.name.resizeRelocate(0, y, Math.min(names, width), high);
            row.field.setVisible(course >= LEAST);
            row.field.resizeRelocate(names + GAP, y + PAD, Math.max(0, course), high - 2 * PAD);
            for (int k = 0; k < heads.size(); k++) row.moves.get(k).setVisible(columns.contains(k));
            double wide = Math.ceil(row.opens.prefWidth(-1));
            row.opens.setVisible(!row.opens.getText().isEmpty());
            row.opens.resizeRelocate(end - wide, y, wide, high);
        }
    }
}
