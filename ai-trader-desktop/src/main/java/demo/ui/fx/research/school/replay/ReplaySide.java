package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplayChoice;
import com.aresstack.aitrader.domain.replay.ReplayExercise.Play;
import com.aresstack.aitrader.domain.replay.ReplayHappening;
import com.aresstack.aitrader.domain.replay.ReplayResult;
import com.aresstack.aitrader.domain.replay.ReplayReveal;
import com.aresstack.aitrader.domain.replay.ReplaySession.Phase;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import com.aresstack.aitrader.domain.replay.ReplayWarrant;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Terms;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static com.aresstack.aitrader.domain.replay.ReplayWords.percent;
import static com.aresstack.aitrader.domain.replay.ReplayWords.price;
import static com.aresstack.aitrader.domain.replay.ReplayWords.risk;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signed;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signedEuros;

/**
 * What stands beside the picture: the question and what is at stake, then how the trade stands, at the end what came
 * of it. Below that are the buttons, and those keep their places: the one that matters is always the uppermost, so
 * ten cases can be played without searching for it.
 */
final class ReplaySide extends Region {
    /** What the user can do; {@link ReplayView} does it. */
    interface Hands {
        void buy();

        void skip();

        void sell();

        void answer(String choice);

        /** Lets one day pass. */
        void day();

        /** Lets the days run, or stops them. */
        void run();

        /** On to the next day something happens. */
        void seek();

        /** On to the next case, or to what comes after the last one. */
        void next();
    }

    static final double WIDTH = 272;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter FIGURES_DAY = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY);

    private final Hands hands;
    private final VBox details = new VBox(12);
    private final ScrollPane scroll = new ScrollPane(details);
    private final VBox actions = new VBox(8);

    private final Label question = label("replay-question");
    private final Label event = label("replay-event");
    private final Label standing = label("replay-standing");
    private final Label standingEuros = label("replay-euros");
    private final HBox stands = new HBox(10, standing, standingEuros);
    private final GridPane figures = new GridPane();
    private final Label targetPercent = label("figure"), targetEuros = label("figure");
    private final Label stopPercent = label("figure"), stopEuros = label("figure");
    private final Label dayPercent = label("figure"), dayEuros = label("figure");
    private final List<Node> targetRow, stopRow, dayRow;
    private final VBox choices = new VBox(6);
    private final VBox result = new VBox(12);
    private ReplayReveal revealed;
    private List<ReplayChoice> offered = List.of();

    private final Button main = new Button();
    private final Button wait = new Button();
    private final IconButton run = new IconButton(Icons.PLAY, "Die Tage laufen lassen", "L");
    private final IconButton seek = new IconButton(Icons.SKIP_END, "Weiter, bis etwas passiert", "E");
    private final HBox time = new HBox(6, wait, run, seek);
    private final Button skip = new Button("Überspringen");
    private final Label passed = label("caption");
    private final ProgressBar progress = new ProgressBar(0);
    private final HBox clock = new HBox(8, progress, passed);
    private Runnable mainAction = () -> { };
    private boolean flat;

    ReplaySide(Hands hands) {
        this.hands = hands;
        getStyleClass().add("replay-side");
        question.setWrapText(true);
        event.setWrapText(true);
        stands.setAlignment(Pos.BASELINE_LEFT);

        figures.getStyleClass().add("replay-figures");
        figures.setHgap(10);
        figures.setVgap(7);
        ColumnConstraints names = new ColumnConstraints(), numbers = new ColumnConstraints(), euros = new ColumnConstraints();
        names.setHgrow(Priority.ALWAYS);
        numbers.setHalignment(HPos.RIGHT);
        euros.setHalignment(HPos.RIGHT);
        euros.setMinWidth(62);
        figures.getColumnConstraints().setAll(names, numbers, euros);
        targetRow = row(0, name("Ziel", "target", "Kurs, bei dem du mit Gewinn verkaufst"), targetPercent, targetEuros);
        stopRow = row(1, name("Stopp", "stop", "Kurs, bei dem die Aktie verkauft wird, damit der Verlust klein bleibt"), stopPercent, stopEuros);
        dayRow = row(2, name("Üblicher Tag", "", "So weit schwankt die Aktie an einem gewöhnlichen Tag. Ein Stopp, der näher liegt, wird leicht durch Zufall ausgelöst."),
                dayPercent, dayEuros);

        details.getStyleClass().add("replay-details");
        details.getChildren().addAll(question, stands, event, figures, choices, result);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("replay-scroll");
        scroll.setFocusTraversable(false);

        main.getStyleClass().addAll("primary", "replay-main");
        main.setOnAction(event -> mainAction.run());
        wait.setOnAction(event -> hands.day());
        run.setOnAction(event -> hands.run());
        seek.setOnAction(event -> hands.seek());
        skip.setOnAction(event -> hands.skip());
        for (Button button : List.of(main, wait, skip)) {
            button.setMaxWidth(Double.MAX_VALUE);
            button.setFocusTraversable(false);
            button.getStyleClass().add("replay-button");
        }
        for (IconButton button : List.of(run, seek)) {
            button.enlarge();
            button.getStyleClass().add("replay-time");
        }
        HBox.setHgrow(wait, Priority.ALWAYS);
        skip.setTooltip(new Tooltip("Diese Aktie nicht kaufen  (Ü)"));
        progress.getStyleClass().add("replay-progress");
        progress.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(progress, Priority.ALWAYS);
        clock.setAlignment(Pos.CENTER);
        actions.getStyleClass().add("replay-actions");
        actions.getChildren().addAll(main, time, skip, clock);
        getChildren().addAll(scroll, actions);
        setMinSize(0, 0);
    }

    private List<Node> row(int row, Node... cells) {
        figures.addRow(row, cells);
        return List.of(cells);
    }

    private static Label label(String style) {
        Label label = new Label();
        label.getStyleClass().add(style);
        label.setMinWidth(0);
        return label;
    }

    /** The name of a figure, with the colour of its line in the picture before it. */
    private static Label name(String text, String colour, String tip) {
        Label name = label("replay-name");
        name.setText(text);
        name.setTooltip(tip(tip));
        if (!colour.isEmpty()) {
            Region key = new Region();
            key.getStyleClass().addAll("key", colour);
            StackPane place = new StackPane(key);
            place.setMinWidth(12);
            name.setGraphic(place);
        }
        return name;
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(300);
        return tip;
    }

    // ---- what is shown

    /**
     * @param reached the last day in the picture; the result stays hidden until that is the day the case ended for the user
     * @param last    what the button that goes on is called
     */
    void show(ReplaySnapshot seen, int reached, Playback.Mode mode, String last) {
        boolean over = seen.over() && reached >= seen.today(), running = seen.over() && !over;
        boolean asking = seen.phase() == Phase.ASKING, holding = seen.phase() == Phase.HOLDING;
        Play play = seen.exercise().play();

        show(question, asking || holding && play == Play.HOLD);
        question.setText(seen.exercise().question());
        show(stands, holding);
        if (holding) {
            standing.setText(signed(seen.position().percent()));
            coloured(standing, seen.position().percent());
            standingEuros.setText(signedEuros(seen.stake().euros(seen.position().percent())));
        }
        String news = seen.over() ? "" : !seen.event().isEmpty() ? seen.event() : asking && seen.today() > 0 ? "Seit dem Start " + signed(seen.now().close() - 100) : "";
        show(event, !news.isEmpty());
        event.setText(news);
        event.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("quiet"), seen.event().isEmpty());
        figures(seen, asking || holding);
        choices(seen, asking && play == Play.NAME);
        show(result, over);
        if (over && revealed != seen.reveal()) {
            revealed = seen.reveal();
            result.getChildren().setAll(result(seen));
            scroll.setVvalue(0);
        }

        // The buttons.
        boolean trading = asking && play == Play.TRADE || holding;
        show(main, over || running || trading || asking && play == Play.STOP);
        main.setDisable(running);
        if (over || running) main(last, "Eingabetaste", hands::next);
        else if (holding) main("Verkaufen", "V", hands::sell);
        else main("Kaufen", "K", hands::buy);
        show(time, trading);
        wait.setText(holding ? "Halten" : "Warten");
        if (wait.getTooltip() == null) wait.setTooltip(new Tooltip("Einen Tag weiter  (Leertaste)"));
        boolean moving = mode == Playback.Mode.RUNNING;
        run.setIcon(moving ? Icons.PAUSE : Icons.PLAY);
        run.setTooltipText(moving ? "Anhalten  (L)" : "Die Tage laufen lassen  (L)");
        show(skip, asking && play == Play.TRADE);
        show(clock, trading || running);
        day(reached, seen.days());
        requestLayout();
    }

    /** The day the picture has reached. */
    void day(int day, int days) {
        progress.setProgress(day / (double) days);
        passed.setText("Tag " + day + " von " + days);
    }

    private void main(String text, String key, Runnable action) {
        main.setText(text);
        if (main.getTooltip() == null) main.setTooltip(new Tooltip());
        main.getTooltip().setText(text + "  (" + key + ")");
        mainAction = action;
    }

    private void figures(ReplaySnapshot seen, boolean open) {
        boolean stop = open && !Double.isNaN(seen.stop()), target = open && !Double.isNaN(seen.target());
        show(figures, stop || target);
        targetRow.forEach(node -> show(node, target));
        stopRow.forEach(node -> show(node, stop));
        dayRow.forEach(node -> show(node, stop));
        if (!stop && !target) return;
        ReplaySnapshot.Stake stake = seen.stake();
        if (target) {
            targetPercent.setText(signed(stake.atTarget()));
            targetEuros.setText(signedEuros(stake.euros(stake.atTarget())));
        }
        if (stop) {
            stopPercent.setText(signed(stake.atStop()));
            stopEuros.setText(signedEuros(stake.euros(stake.atStop())));
            CourseFigures past = CourseFigures.ofSeen(seen.bars());
            int now = past.size() - 1;
            double usual = past.usualRange(now) / past.close(now) * 100;
            dayPercent.setText("±" + percent(usual));
            dayEuros.setText("±" + com.aresstack.aitrader.domain.replay.ReplayWords.euros(stake.euros(usual)));
        }
    }

    private void choices(ReplaySnapshot seen, boolean asked) {
        show(choices, asked);
        if (!asked || offered.equals(seen.choices())) return;
        offered = seen.choices();
        choices.getChildren().clear();
        for (int i = 0; i < offered.size(); i++) {
            ReplayChoice choice = offered.get(i);
            Button button = new Button(choice.label());
            button.getStyleClass().addAll("replay-button", "replay-choice");
            button.setMaxWidth(Double.MAX_VALUE);
            button.setFocusTraversable(false);
            button.setTooltip(new Tooltip(choice.label() + "  (" + (i + 1) + ")"));
            button.setOnAction(event -> hands.answer(choice.id()));
            choices.getChildren().add(button);
        }
    }

    // ---- what came of it

    private List<Node> result(ReplaySnapshot seen) {
        ReplayReveal reveal = seen.reveal();
        ReplayResult result = reveal.result();
        List<Node> parts = new ArrayList<>();
        Label verdict = label("replay-verdict");
        verdict.setText(reveal.verdict());
        verdict.setWrapText(true);
        StackPane mark = new StackPane(Icons.of(result.right() ? Icons.CHECK : Icons.CLOSE, 12));
        mark.getStyleClass().addAll("replay-mark", result.right() ? "right" : "wrong");
        verdict.setGraphic(mark);
        parts.add(verdict);
        parts.add(outcome(seen, result));
        parts.add(company(seen, reveal));
        List<ReplayBars.Row> rows = compared(seen, reveal);
        if (rows.size() > 1) parts.add(new ReplayBars(rows));
        if (reveal.warrant() != null) parts.add(warrant(reveal.warrant()));
        parts.add(advisor(reveal.remarks()));
        if (!reveal.happenings().isEmpty()) parts.add(happenings(reveal.happenings()));
        return parts;
    }

    /** The figure the case ends with: the result of the trade, or what the price did where there was none. */
    private static Node outcome(ReplaySnapshot seen, ReplayResult result) {
        Label big = label("replay-outcome");
        Label beside = label("replay-euros");
        HBox line = new HBox(10, big, beside);
        line.setAlignment(Pos.BASELINE_LEFT);
        if (result.bought()) {
            big.setText(signed(result.percent()));
            coloured(big, result.percent());
            beside.setText(signedEuros(seen.stake().euros(result.percent())));
            Label risk = label("caption");
            risk.setText(risk(result.risk()));
            risk.setTooltip(tip("Ergebnis im Verhältnis zu dem, was du mit dem Stopp riskiert hast. +2 R heißt: doppelt so viel gewonnen wie riskiert."));
            line.getChildren().add(risk);
        } else {
            double change = result.ending() == ReplayResult.Ending.LEFT ? seen.bars().get(seen.bars().size() - 1).close() - 100 : result.afterwards();
            big.setText(signed(change));
            coloured(big, change);
            beside.setText("bis Tag " + seen.days());
        }
        return line;
    }

    private static Node company(ReplaySnapshot seen, ReplayReveal reveal) {
        Label name = label("replay-company");
        name.setText(reveal.name());
        Label kind = label("caption");
        kind.setMinWidth(USE_PREF_SIZE);
        kind.setText(reveal.invented() ? "erfunden" : reveal.marketName());
        if (reveal.invented()) {
            kind.setTooltip(tip("Diese Firma gibt es nicht. Echte Verläufe kommen dazu, sobald genug Kurse auf deinem Rechner liegen."));
        }
        HBox line = new HBox(8, name, kind);
        line.setAlignment(Pos.BASELINE_LEFT);
        LocalDate from = reveal.days().get(seen.first(0)), to = reveal.days().get(reveal.days().size() - 1);
        Label when = label("caption");
        when.setWrapText(true);
        when.setText((from.getYear() == to.getYear() ? SHORT_DAY : DAY).format(from) + " bis " + DAY.format(to));
        return new VBox(2, line, when);
    }

    /** The user's result beside what others would have made of the same share. */
    private static List<ReplayBars.Row> compared(ReplaySnapshot seen, ReplayReveal reveal) {
        ReplayResult result = reveal.result();
        List<ReplayBars.Row> rows = new ArrayList<>();
        if (seen.exercise().trades()) {
            rows.add(bar("Du", result.percent(), true, "Dein Ergebnis nach Gebühren"));
            rows.add(bar("Gehalten", result.held(), false, "Am Anfang gekauft und bis zum letzten Tag gehalten, nach Gebühren"));
            rows.add(bar("Zufall", result.chance(), false, "Im Schnitt, wenn Münze und Würfel entscheiden, nach Gebühren"));
        } else {
            rows.add(bar("Aktie", result.afterwards(), true, "Was der Kurs in den " + seen.days() + " Tagen danach tat"));
        }
        if (reveal.market() != null) {
            rows.add(bar("Markt", reveal.market().after(), false, "Was die anderen Aktien in dieser Zeit im Mittel taten"));
        }
        return rows;
    }

    static ReplayBars.Row bar(String name, double value, boolean own, String tip) {
        return new ReplayBars.Row(name, value, signed(value), own, tip);
    }

    private static Node warrant(ReplayWarrant warrant) {
        Label name = label("replay-name");
        name.setText("Mit Optionsschein");
        Node icon = Icons.of(Icons.WARRANT, 13);
        StackPane place = new StackPane(icon);
        place.setMinWidth(16);
        name.setGraphic(place);
        Label figure = label("figure");
        figure.setText(signed(warrant.percent()));
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        HBox line = new HBox(6, name, between, figure);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("replay-warrant");
        Tooltip tip = tip("Derselbe Handel mit gleichem Einsatz in einem üblichen Schein: Basispreis " + price(warrant.strike()) + ", " + warrant.weeks()
                + " Wochen Restlaufzeit, Omega " + price(warrant.leverage()) + ". Ein gerechneter Wert, diesen Schein gab es nicht.");
        name.setTooltip(tip);
        figure.setTooltip(tip);
        return line;
    }

    private static Node advisor(List<String> remarks) {
        Advisor trade = Advisor.staff().stream().filter(advisor -> advisor.id().equals(Advisor.TRADE)).findFirst().orElse(Advisor.staff().get(0));
        Label words = label("replay-words");
        words.setText(bound(String.join(" ", remarks)));
        words.setWrapText(true);
        words.setMinHeight(Region.USE_PREF_SIZE);
        HBox.setHgrow(words, Priority.ALWAYS);
        Node face = AdvisorPortrait.of(trade, 34);
        Tooltip.install(face, new Tooltip(trade.title()));
        HBox said = new HBox(10, face, words);
        said.setAlignment(Pos.TOP_LEFT);
        return said;
    }

    private static Node happenings(List<ReplayHappening> happenings) {
        GridPane list = new GridPane();
        list.setHgap(8);
        list.setVgap(3);
        for (int i = 0; i < Math.min(5, happenings.size()); i++) {
            ReplayHappening happening = happenings.get(i);
            Label day = label("caption"), text = label("replay-happening");
            day.setText(FIGURES_DAY.format(happening.day()));
            day.setMinWidth(USE_PREF_SIZE);
            text.setText(happening.text());
            text.setWrapText(true);
            GridPane.setValignment(day, javafx.geometry.VPos.TOP);
            list.addRow(i, day, text);
        }
        return list;
    }

    // ---- helpers

    /** The same text with every figure kept on one line with its unit. */
    static String bound(String text) {
        return text.replace(" %", "\u00a0%").replace(" €", "\u00a0€");
    }

    private static void coloured(Label label, double percent) {
        label.getStyleClass().removeAll("price-up", "price-down");
        String shown = signed(percent);
        if (shown.startsWith("+")) label.getStyleClass().add("price-up");
        else if (shown.startsWith("−")) label.getStyleClass().add("price-down");
    }

    private static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    // ---- layout

    /** Below the picture instead of beside it: the buttons then stand to the right of the rest. */
    void setFlat(boolean flat) {
        if (this.flat == flat) return;
        this.flat = flat;
        pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("flat"), flat);
        requestLayout();
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), top = snappedTopInset();
        double width = getWidth() - left - snappedRightInset(), height = getHeight() - top - snappedBottomInset();
        if (flat) {
            double buttons = Math.min(190, width * 0.42);
            double needed = Math.min(height, actions.prefHeight(buttons));
            scroll.resizeRelocate(left, top, Math.max(0, width - buttons - 12), Math.max(0, height));
            actions.resizeRelocate(left + width - buttons, top, buttons, needed);
        } else {
            double needed = Math.min(height, actions.prefHeight(width));
            scroll.resizeRelocate(left, top, width, Math.max(0, height - needed));
            actions.resizeRelocate(left, top + height - needed, width, needed);
        }
    }

    @Override protected double computePrefWidth(double height) {
        return WIDTH;
    }

    @Override protected double computePrefHeight(double width) {
        return 200;
    }

    // ---- for tests and for whoever points at something

    Button mainButton() {
        return main;
    }
}
