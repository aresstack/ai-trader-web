package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.watchlist.WatchSummary;
import com.aresstack.aitrader.application.watchlist.Watched;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.TextWidths;
import javafx.animation.PauseTransition;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.util.List;
import java.util.function.Consumer;

/**
 * The list in one line: how many values rise and fall, the strongest and the weakest, and how many deserve attention today.
 * A narrow window gets a second line for the two values. For a moment it says what has just happened instead, and offers to
 * take it back.
 */
final class WatchFooter extends Region {
    private static final double SIDE = 8, GAP = 14, LINE = 17, PADDING = 3;
    private static final Duration WHILE = Duration.seconds(12);

    private final Label text = new Label();
    private final Side strongest = new Side("Größter Gewinn");
    private final Side weakest = new Side("Größter Verlust");
    private final Button urgent = new Button();
    private final Button undo = new Button("Rückgängig");
    private final PauseTransition over = new PauseTransition(WHILE);
    /** The summary, first in full, then in fewer and fewer letters. */
    private List<String> said = List.of("");
    private String why;
    private String notice;
    private boolean nothing;

    /**
     * @param chosen the strongest or the weakest value was clicked
     * @param first  the user wants to see what is urgent
     */
    WatchFooter(Consumer<Watched> chosen, Runnable first) {
        getStyleClass().addAll("panel-status", "watch-footer");
        text.setTextOverrun(OverrunStyle.ELLIPSIS);
        strongest.onChosen = chosen;
        weakest.onChosen = chosen;
        urgent.getStyleClass().add("watch-urgent");
        urgent.setFocusTraversable(false);
        urgent.setTooltip(new Tooltip("Zeigt zuerst, was heute Aufmerksamkeit braucht"));
        urgent.setOnAction(event -> first.run());
        AdvisorMay.press(urgent);
        undo.getStyleClass().add("watch-undo");
        undo.setFocusTraversable(false);
        over.setOnFinished(event -> forget());
        getChildren().addAll(text, strongest, weakest, urgent, undo);
        undo.setVisible(false);
        show(null, "", null);
    }

    /**
     * @param summary null without a list
     * @param more    what else is to be said about the list, e.g. how many rows are marked; may be empty
     * @param tooltip the longer text behind it; may be null
     */
    void show(WatchSummary summary, String more, String tooltip) {
        said = summary == null ? List.of(more) : List.of(joined(summary.text(), more), joined(summary.brief(), more), joined(summary.signs(), more));
        why = tooltip;
        strongest.show(summary == null || summary.priced() < 2 ? null : summary.strongest());
        weakest.show(summary == null || summary.priced() < 2 ? null : summary.weakest());
        int count = summary == null ? 0 : summary.urgent();
        urgent.setText(count + " wichtig");
        urgent.setVisible(count > 0);
        say();
    }

    /** Without anything to tell about there is no footer, unless something has just happened. */
    void empty(boolean nothing) {
        this.nothing = nothing;
        appear();
    }

    private void appear() {
        boolean there = !nothing || notice != null;
        setVisible(there);
        setManaged(there);
    }

    private static String joined(String base, String more) {
        return more.isEmpty() ? base : base.isEmpty() ? more : base + " · " + more;
    }

    /** Something has just happened; it stays for a moment in place of the summary. */
    void notice(String happened, Runnable back) {
        notice = happened;
        undo.setOnAction(event -> {
            forget();
            if (back != null) back.run();
        });
        undo.setVisible(back != null);
        over.playFromStart();
        say();
    }

    private void forget() {
        over.stop();
        notice = null;
        undo.setVisible(false);
        say();
    }

    void close() {
        over.stop();
    }

    /** What is said about the list; for tests. */
    String text() {
        return notice != null ? notice : said.getFirst();
    }

    /** Take back what the footer tells of, as a click on "Rückgängig" does; for tests. */
    void takeBack() {
        if (undo.isVisible()) undo.fire();
    }

    private void say() {
        appear();
        put(fitting(getWidth()));
        requestLayout();
        if (getParent() != null) getParent().requestLayout();
    }

    /** Whoever sees only the signs reads the sentence in the tooltip. */
    private void put(String words) {
        if (!words.equals(text.getText())) text.setText(words);
        AdvisorMay.read(text, text());
        String whole = notice != null || words.equals(said.getFirst()) ? "" : said.getFirst();
        String tip = notice != null || why == null ? whole : whole.isEmpty() ? why : whole + "\n" + why;
        if (tip.isEmpty()) text.setTooltip(null);
        else if (text.getTooltip() == null || !text.getTooltip().getText().equals(tip)) text.setTooltip(new Tooltip(tip));
    }

    // ── Layout ─────────────────────────────────────────────────

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    private boolean extremes() {
        return notice == null && (strongest.known() || weakest.known());
    }

    private double measured(String words) {
        return Math.ceil(TextWidths.of(words, text.getFont())) + 2;
    }

    /** What the first line needs for these words besides the two values. */
    private double first(String words) {
        double right = notice != null ? undo.isVisible() ? GAP + undo.prefWidth(-1) : 0 : urgent.isVisible() ? GAP + urgent.prefWidth(-1) : 0;
        return 2 * SIDE + measured(words) + right;
    }

    private double sides() {
        return (strongest.known() ? GAP + strongest.whole() : 0) + (weakest.known() ? GAP + weakest.whole() : 0);
    }

    /** The signs alone are no reason to do without the second line. */
    private boolean oneLine(double width) {
        return !extremes() || first(said.get(Math.min(1, said.size() - 1))) + sides() <= width;
    }

    /** What stands in the first line of a window of this width. */
    private String fitting(double width) {
        if (notice != null) return notice;
        double sides = extremes() && oneLine(width) ? sides() : 0;
        return width <= 0 ? said.getFirst() : said.stream().filter(words -> first(words) + sides <= width).findFirst().orElse(said.getLast());
    }

    @Override protected double computePrefHeight(double width) {
        double given = width > 0 ? width : getWidth();
        return PADDING * 2 + 1 + (given <= 0 || oneLine(given) ? LINE : 2 * LINE + 1);
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return 200;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), y = PADDING + 1;
        boolean single = oneLine(width);
        String words = fitting(width);
        put(words);
        Node right = notice != null ? undo : urgent;
        double edge = width - SIDE;
        if (right.isVisible()) {
            double wide = Math.ceil(right.prefWidth(-1));
            right.resizeRelocate(edge - wide, y, wide, LINE);
            edge -= wide + GAP;
        }
        if (notice != null) urgent.resizeRelocate(0, 0, 0, 0);
        double room = Math.min(measured(words), Math.max(0, edge - SIDE));
        text.resizeRelocate(SIDE, y, room, LINE);
        boolean sides = extremes();
        strongest.setVisible(sides && strongest.known());
        weakest.setVisible(sides && weakest.known());
        if (!sides) return;
        if (single) {
            double x = SIDE + room;
            for (Side side : List.of(strongest, weakest)) {
                if (!side.known()) continue;
                x += GAP;
                x += side.place(x, y, side.whole());
            }
            return;
        }
        double second = y + LINE + 1;
        double left = strongest.known() ? strongest.place(SIDE, second, weakest.known() ? (width - 2 * SIDE - GAP) / 2 : width - 2 * SIDE) : 0;
        if (weakest.known()) weakest.place(SIDE + (left == 0 ? 0 : left + GAP), second, width - 2 * SIDE - (left == 0 ? 0 : left + GAP));
    }

    /** The value at one end of the list: its name, as much of it as fits, and its change. */
    private static final class Side extends Region {
        private static final double SPACE = 5;
        private final Label name = new Label();
        private final Label change = new Label();
        private final Tooltip tip = new Tooltip();
        private final String what;
        private Consumer<Watched> onChosen = value -> { };
        private WatchSummary.Extreme shown;

        private Side(String what) {
            this.what = what;
            getStyleClass().add("watch-extreme");
            name.setTextOverrun(OverrunStyle.CLIP);
            getChildren().addAll(name, change);
            Tooltip.install(this, tip);
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && shown != null) onChosen.accept(shown.value());
            });
        }

        private void show(WatchSummary.Extreme extreme) {
            shown = extreme;
            if (extreme == null) return;
            change.setText(BriefingText.signed(extreme.percent()));
            change.getStyleClass().removeAll("price-up", "price-down");
            change.getStyleClass().add(extreme.percent() < 0 ? "price-down" : "price-up");
            tip.setText(what + " der Liste: " + extreme.text());
            AdvisorMay.read(name, what + " " + extreme.value().entry().instrumentName());
        }

        private boolean known() {
            return shown != null;
        }

        private double measured(String text) {
            return TextWidths.of(text, name.getFont()) + 2;
        }

        private double whole() {
            return measured(ShortName.of(shown.value().entry().instrumentName(), 150, this::measured)) + SPACE + Math.ceil(change.prefWidth(-1));
        }

        /** @return the width it takes, at most the given one */
        private double place(double x, double y, double room) {
            double figure = Math.ceil(change.prefWidth(-1));
            String fitting = ShortName.of(shown.value().entry().instrumentName(), Math.min(150, room - figure - SPACE), this::measured);
            if (!fitting.equals(name.getText())) name.setText(fitting);
            double words = Math.max(0, Math.min(measured(fitting), room - figure - SPACE));
            resizeRelocate(x, y, words + SPACE + figure, LINE);
            requestLayout();
            return words + SPACE + figure;
        }

        @Override protected void layoutChildren() {
            double figure = Math.ceil(change.prefWidth(-1));
            name.resizeRelocate(0, 0, Math.max(0, getWidth() - figure - SPACE), getHeight());
            change.resizeRelocate(getWidth() - figure, 0, figure, getHeight());
        }
    }
}
