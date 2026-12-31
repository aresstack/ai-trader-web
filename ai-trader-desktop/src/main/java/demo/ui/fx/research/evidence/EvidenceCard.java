package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.evidence.SignalTerms;
import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceRanking;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.assistant.Suggestions;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Terms;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.ActiveDesk;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * "Trefferquote": what came of one signal in the past, on a small card. One sentence, a pair of bars for every
 * number of trading days (after the signal, and comparable shares without it), and the figures under them. The
 * situation can be widened, a click on a column puts its trading days into the sentence. Whoever trades warrants also
 * reads what one had made of the same purchases.
 *
 * <p>Any window can offer it with one line in a menu,
 *
 * <pre>{@code
 * menu.getItems().add(EvidenceCard.menuItem(services, chart, PatternSubjects.of(match), isin));
 * }</pre>
 *
 * open it at a place of its own with {@link #open}, or put the card into a page. The figures refer to daily
 * candles; in other intervals they say nothing.
 */
public final class EvidenceCard extends VBox implements AutoCloseable {
    private static final PseudoClass CHOSEN = PseudoClass.getPseudoClass("chosen");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy");
    /** Width of a column, wide enough for "schlechter", and of the two that name the rows. */
    private static final double COLUMN = 62, NAMES = 62, KINDS = 52;
    /** Its width as part of a window, and when it stands for itself the least one. */
    static final double WIDTH = NAMES + KINDS + 5 * COLUMN + 28;
    /** Longer lines than this are hard to read. */
    static final double LINE = 560;

    /** What is said before the first measurement. */
    static final String NOT_YET = "Trefferquoten gibt es, sobald Tageskurse gesammelt sind.";

    /** Between the card and the list it stands beside. */
    private static final double BESIDE = 6;

    /** Opened by an advisor; there is one at a time. */
    private static Popup presented;

    private final Evidence evidence;
    /** Whether the user trades warrants and wants to read about them. */
    private final boolean warrants;
    /** Told when the user picks other days; the window around the card has that choice and the one of the situation. Null for a card that stands for itself. */
    private final IntConsumer around;
    private final Subscription following;
    private final Label title = new Label();
    private final Label family = new Label();
    private final Label info = new Label();
    private final IconButton more = new IconButton(Icons.MORE, "Weitere Befehle");
    private final CompactComboBox<Situation> situations = new CompactComboBox<>(EvidenceCard::name);
    private final Label place = new Label();
    private final Label sentence = new Label();
    private final Label warrant = new Label();
    private final Label verdict = new Label();
    private final GridPane table = new GridPane();
    private final OutcomeBars bars = new OutcomeBars(COLUMN, 96);
    private final Label basis = new Label();
    private final MeasureState state;
    private final EmptyState nothing = new EmptyState(null, "");
    /** What was measured, in words and in figures. */
    private final VBox measured, figures;
    private final List<Region> columns = new ArrayList<>();

    private String subjectId = "";
    private Situation wanted = Situation.ANY;
    /** The user's own choice of a situation; null follows the share. */
    private Situation chosen;
    private int days = EvidenceReport.HEADLINE_DAYS;
    private EvidenceReport report;
    private boolean showing;
    private Supplier<List<MenuItem>> further = List::of;

    /** @param warrants whether the user trades warrants, see {@link #warrants(ResearchServices)} */
    public EvidenceCard(Evidence evidence, boolean warrants) {
        this(evidence, warrants, null);
    }

    /**
     * As a part of a window that has the choice of situation and days itself: the card shows what it is given with
     * {@link #show(EvidenceRanking.Row, Situation, int)}, and {@link #figures()} stand where the window puts them.
     *
     * @param around told when the user picks other days in the card
     */
    EvidenceCard(Evidence evidence, boolean warrants, IntConsumer around) {
        super(8);
        this.evidence = evidence;
        this.warrants = warrants;
        this.around = around;
        state = new MeasureState(evidence);
        getStyleClass().add("evidence-card");
        title.getStyleClass().add("heading");
        title.setId("evidence-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        family.getStyleClass().add("muted");
        family.setMinWidth(Region.USE_PREF_SIZE);
        info.setGraphic(Icons.of(Icons.INFO, 14));
        info.getStyleClass().add("info-sign");
        info.setId("evidence-info");
        more.setId("evidence-more");
        more.setOnAction(event -> commands().show(more, Side.BOTTOM, 0, 2));
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox head = new HBox(8, title, family, info, space, more);
        head.setAlignment(Pos.CENTER_LEFT);

        situations.setId("evidence-situation");
        situations.setMaxWidth(Double.MAX_VALUE);
        situations.setTooltip(new Tooltip("In welcher Lage gezählt wird"));
        situations.valueProperty().addListener((observable, before, value) -> {
            if (showing || value == null) return;
            chosen = value;
            refresh();
        });
        sentence.setId("evidence-sentence");
        sentence.setWrapText(true);
        sentence.setMinHeight(Region.USE_PREF_SIZE);
        warrant.setId("evidence-warrant");
        warrant.setWrapText(true);
        warrant.setMinHeight(Region.USE_PREF_SIZE);
        warrant.setTooltip(MeasureState.tip(EvidenceText.WARRANT));
        verdict.setId("evidence-verdict");
        verdict.getStyleClass().add("evidence-verdict");
        verdict.setWrapText(true);
        verdict.setMinHeight(Region.USE_PREF_SIZE);
        table.getStyleClass().add("evidence-table");
        table.setVgap(2);
        basis.getStyleClass().add("muted");
        basis.setId("evidence-basis");
        place.setId("evidence-place");
        place.getStyleClass().add("muted");
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        HBox foot = around == null ? new HBox(8, basis, between, state) : new HBox(basis);
        foot.setAlignment(Pos.CENTER_LEFT);
        // The card keeps its height when the button comes and goes.
        if (around == null) foot.setMinHeight(Ui.CONTROL_HEIGHT);
        figures = new VBox(8, table, foot);
        VBox words = new VBox(2, verdict, sentence, warrant);
        words.setMaxWidth(LINE);
        measured = new VBox(8, around == null ? situations : place, words);
        if (around == null) measured.getChildren().add(figures);
        // The list the signal was picked from says what kind of signal it is.
        show(family, around == null);
        nothing.setId("evidence-nothing");
        nothing.setPrefHeight(150);
        getChildren().addAll(head, measured, nothing);
        setPrefWidth(WIDTH);
        setMaxWidth(Region.USE_PREF_SIZE);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.LEFT) step(-1);
            else if (event.getCode() == KeyCode.RIGHT) step(1);
            else return;
            event.consume();
        });
        following = around == null ? evidence.observe(() -> Platform.runLater(this::refresh)) : () -> { };
        refresh();
    }

    // ---- offered to other windows ----

    /** Whether the user trades warrants; as long as nobody has said otherwise the answer is yes. */
    public static boolean warrants(ResearchServices services) {
        return services.find(TraderProfiles.class).map(profiles -> profiles.current().products().contains(TraderProfile.Product.WARRANT)).orElse(true);
    }

    /**
     * The entry for the right-click menu of a pattern, a hit or a case.
     *
     * @param isin the share it was found at, so that the card starts with the situation this share is in; may be null
     */
    public static MenuItem menuItem(ResearchServices services, Node owner, String subjectId, String isin) {
        MenuItem item = new MenuItem("Trefferquote");
        item.setId("evidence-open");
        item.setDisable(services == null || services.find(Evidence.class).flatMap(evidence -> evidence.subject(subjectId)).isEmpty());
        item.setOnAction(event -> {
            PopupWindow menu = item.getParentPopup();
            while (menu != null && menu.getOwnerWindow() instanceof PopupWindow parent) menu = parent;
            if (menu != null) open(services, owner, menu.getAnchorX(), menu.getAnchorY(), subjectId, isin);
            else open(services, owner, subjectId, isin);
        });
        return item;
    }

    /** Opens the card below a control. */
    public static Optional<Popup> open(ResearchServices services, Node anchor, String subjectId, String isin) {
        var bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        return bounds == null ? Optional.empty() : open(services, anchor, bounds.getMinX(), bounds.getMaxY() + 2, subjectId, isin);
    }

    /** Opens the card at a place on the screen until the user clicks elsewhere or presses Escape; empty without the service. */
    public static Optional<Popup> open(ResearchServices services, Node owner, double x, double y, String subjectId, String isin) {
        return open(services, owner, PopupWindow.AnchorLocation.WINDOW_TOP_LEFT, x, y, subjectId, isin);
    }

    /**
     * Opens the card beside a list of signals, their upper edges in line, so that both can be read: on its right or, where
     * the screen ends there, on its left. A click into the list leaves the card open.
     */
    public static Optional<Popup> openBeside(ResearchServices services, Node list, String subjectId, String isin) {
        Bounds place = list.localToScreen(list.getLayoutBounds());
        if (place == null) return Optional.empty();
        Optional<Popup> opened = open(services, list, PopupWindow.AnchorLocation.CONTENT_TOP_LEFT, place.getMaxX() + BESIDE, place.getMinY(), subjectId, isin);
        opened.ifPresent(popup -> {
            Node card = popup.getContent().getFirst();
            // The edge of the screen has pushed it over the list.
            if (card.localToScreen(card.getLayoutBounds()).getMinX() >= place.getMaxX()) return;
            popup.setAnchorLocation(PopupWindow.AnchorLocation.CONTENT_TOP_RIGHT);
            popup.setAnchorX(place.getMinX() - BESIDE);
            popup.setAnchorY(place.getMinY());
        });
        return opened;
    }

    private static Optional<Popup> open(ResearchServices services, Node owner, PopupWindow.AnchorLocation corner, double x, double y,
                                        String subjectId, String isin) {
        Evidence evidence = services.find(Evidence.class).orElse(null);
        if (evidence == null) return Optional.empty();
        EvidenceCard card = new EvidenceCard(evidence, warrants(services));
        card.offer(() -> card.compare(services));
        card.show(subjectId, isin == null || isin.isBlank() ? Situation.ANY : evidence.situation(isin));
        card.getStyleClass().add("search-popup");
        Popup popup = new Popup();
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        popup.setAnchorLocation(corner);
        popup.getContent().add(card);
        popup.setOnHidden(event -> card.close());
        popup.show(owner, x, y);
        // The theme reaches the card only now, and its letters are of another size.
        popup.sizeToScene();
        card.requestFocus();
        return Optional.of(popup);
    }

    /**
     * Opens the card in the middle of the program, for somebody who presents it. The one opened before goes.
     *
     * @return what the card shows; empty without the service or without a window
     */
    static Optional<EvidenceCard> present(ResearchServices services, String subjectId, String isin) {
        Window program = Window.getWindows().stream().filter(window -> window instanceof Stage && window.isShowing()).min(
                Comparator.comparing((Window window) -> !window.isFocused()).thenComparing(window -> -window.getWidth() * window.getHeight())).orElse(null);
        if (program == null) return Optional.empty();
        if (presented != null) presented.hide();
        presented = open(services, program.getScene().getRoot(), program.getX(), program.getY(), subjectId, isin).orElse(null);
        if (presented == null) return Optional.empty();
        presented.setX(program.getX() + (program.getWidth() - presented.getWidth()) / 2);
        presented.setY(program.getY() + (program.getHeight() - presented.getHeight()) / 2);
        return Optional.of((EvidenceCard) presented.getContent().get(0));
    }

    /** Shows a signal in a situation, or in the next wider one that has enough cases. */
    public void show(String subjectId, Situation situation) {
        this.subjectId = subjectId == null ? "" : subjectId;
        wanted = situation == null ? Situation.ANY : situation;
        chosen = null;
        days = EvidenceReport.HEADLINE_DAYS;
        refresh();
    }

    /** Shows exactly this record, in the window around the card. */
    void show(EvidenceRanking.Row row, Situation situation, int days) {
        subjectId = row.subject().id();
        wanted = situation;
        this.days = days;
        report = row.report().orElse(null);
        refresh();
    }

    /** The bars and the table under them, which a card in a window does not carry itself. */
    Region figures() {
        return figures;
    }

    /** What else can be done with the signal, for the card's menu; asked each time it opens. */
    void offer(Supplier<List<MenuItem>> further) {
        this.further = further;
    }

    /** The way from a single signal to all the others. */
    private List<MenuItem> compare(ResearchServices services) {
        HitRateDesk desk = services.find(HitRateDesk.class).orElse(null);
        ActiveDesk front = services.find(ActiveDesk.class).orElse(null);
        if (desk == null || front == null) return List.of();
        MenuItem all = new MenuItem("Alle Signale im Vergleich");
        all.setId("evidence-compare");
        all.setOnAction(event -> {
            HitRateDesk.Wish wish = new HitRateDesk.Wish(subjectId, report == null ? wanted : report.situation(), days);
            if (getScene() != null && getScene().getWindow() instanceof Popup popup) popup.hide();
            desk.show(front.get(), wish);
        });
        return List.of(all);
    }

    /** What the card says at the moment, in one line. */
    String read() {
        return report == null ? title.getText() + ": " + nothing.text() : title.getText() + ", " + EvidenceText.basis(report) + ": "
                + EvidenceText.sentence(report, report.after(days).orElseThrow());
    }

    /** What the sentence is about at the moment, for the window around the card and for tests. */
    public Optional<Outcome> shown() {
        return report == null ? Optional.empty() : report.after(days);
    }

    /** A popup asks for the height without naming a width; for the sentences that wrap it has to be the one the card has. */
    @Override protected double computePrefHeight(double width) {
        return super.computePrefHeight(width > 0 ? width : prefWidth(-1));
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override public void close() {
        following.close();
    }

    // ---- filling the card ----

    private void refresh() {
        showing = true;
        try {
            EvidenceSubject subject = evidence.subject(subjectId).orElse(null);
            if (subject == null) report = null;
            else if (around == null) report = (chosen != null ? evidence.report(subjectId, chosen) : evidence.closest(subjectId, wanted)).orElse(null);
            title.setText(subject == null ? "Trefferquote" : subject.label());
            family.setText(subject == null ? "" : subject.family().label());
            info.setTooltip(subject == null ? null : MeasureState.tip(subject.rule() + "\nÜbliche Lesart: " + subject.expectation().label() + ".\n\n"
                    + "Gekauft wird zum ersten Kurs am Tag danach. „ohne“ sind andere Aktien im selben Markt, in gleicher Trendlage und ähnlich "
                    + "unruhig, an denselben Tagen.\n\n" + EvidenceText.LIMITS));
            info.setVisible(subject != null);
            more.setVisible(subject != null);
            show(measured, report != null);
            show(figures, report != null);
            show(nothing, report == null);
            if (report == null) nothing(subject);
            else fill(subject);
        } finally {
            showing = false;
        }
    }

    private void nothing(EvidenceSubject subject) {
        EvidenceStatus status = evidence.status();
        if (subject == null) {
            nothing.show(Icons.FLASK, "Zu diesem Signal gibt es keine Messung.");
            return;
        }
        if (status.hasResults()) {
            nothing.show(Icons.FLASK, around == null ? "Das Signal kam in den gemessenen Kursen nicht vor." : "In dieser Lage kam das Signal bisher nicht vor.").reason("").action(null, null);
            return;
        }
        switch (status.state()) {
            case MEASURING -> nothing.loading("Die Trefferquoten werden gemessen" + (status.total() > 0 ? ": " + status.done() + " von " + status.total() + " Aktien" : ""))
                    .action("Anhalten", evidence::pause);
            case WAITING, READY -> nothing.show(Icons.FLASK, status.message().isEmpty() ? NOT_YET : status.message()).reason("").action(null, null);
            case PAUSED -> nothing.show(Icons.PAUSE, status.message()).action("Fortsetzen", evidence::resume);
        }
    }

    private void fill(EvidenceSubject subject) {
        if (around == null) {
            situations.getItems().setAll(situations(report.situation()));
            situations.setValue(report.situation());
        } else {
            place.setText(name(report.situation()));
        }
        if (report.after(days).isEmpty()) days = report.headline().days();
        Outcome outcome = report.after(days).orElseThrow();
        Optional<WarrantOutcome> bought = warrant(outcome);
        verdict.setText(conclusion(report, outcome) + (outcome.verdict() == Verdict.BETTER && bought.isPresent() && bought.get().mean() <= 0
                ? ", für einen Optionsschein zu wenig" : ""));
        verdict.pseudoClassStateChanged(PseudoClass.getPseudoClass("measurable"), measurable(outcome));
        sentence.setText(Ui.unitsKept(EvidenceText.figures(report, outcome)));
        sentence.setTooltip(outcome.enough() ? MeasureState.tip(EvidenceText.certainty(outcome) + " Im späteren Prüfzeitraum waren es "
                + EvidenceText.percent(outcome.checkAdvantage()).replace(" %", "") + " Punkte in " + EvidenceText.number(outcome.checkCases()) + " Fällen.") : null);
        warrant.setText(bought.isPresent() ? Ui.unitsKept(EvidenceText.warrant(report, outcome)) : "");
        show(warrant, bought.isPresent());
        rows(subject.expectation());
        // A table full of dashes says no more than the sentence above it.
        show(table, report.outcomes().stream().anyMatch(Outcome::enough));
        basis.setText(EvidenceText.number(report.securities()) + (report.securities() == 1 ? " Aktie, " : " Aktien, ") + MONTH.format(report.from()) + " bis " + MONTH.format(report.to()));
        EvidenceStatus status = evidence.status();
        basis.setTooltip(status.hasResults() ? new Tooltip("Gemessen am " + DAY.format(status.measuredAt().atZone(ZoneId.systemDefault()))
                + ", Kurse bis " + DAY.format(status.newestDay())) : null);
        state.show(status);
    }

    /** In a few words, for the days the user looks at. */
    static String conclusion(EvidenceReport report, Outcome outcome) {
        String after = "Nach " + EvidenceText.tradingDays(outcome.days()) + " ";
        return switch (outcome.verdict()) {
            case BETTER -> after + (outcome.advantage() > report.costs() ? "messbar besser als sonst" : "messbar besser als sonst, aber weniger als die Kosten");
            case WORSE -> after + "messbar schlechter als sonst";
            case NO_DIFFERENCE -> after + (report.subject().expectation() == Expectation.HIGHER ? "kein messbarer Vorteil" : "kein messbarer Unterschied");
            case TOO_FEW -> "Noch keine Aussage möglich";
        };
    }

    /** What a warrant had brought, for somebody who trades them. */
    private Optional<WarrantOutcome> warrant(Outcome outcome) {
        return warrants ? outcome.warrantIfEnough() : Optional.empty();
    }

    private void rows(Expectation expectation) {
        List<Outcome> outcomes = report.outcomes();
        boolean bought = outcomes.stream().anyMatch(outcome -> warrant(outcome).isPresent());
        table.getChildren().clear();
        table.getColumnConstraints().setAll(wide(NAMES), wide(KINDS));
        columns.clear();
        for (int i = 0; i < outcomes.size(); i++) {
            table.getColumnConstraints().add(wide(COLUMN));
            table.add(column(outcomes.get(i)), 2 + i, 0, 1, bought ? 10 : 8);
        }
        bars.show(outcomes);
        table.add(bars, 2, 0, outcomes.size(), 1);
        boolean falls = expectation == Expectation.LOWER;
        name("Handelstage", 1, 2);
        name("Im Mittel", 2, 1);
        kind("mit", "signal", 2, "Nach dem Signal");
        kind("ohne", "usual", 3, "Vergleichbare Aktien ohne das Signal, an denselben Tagen");
        name(falls ? "Tiefer in" : "Höher in", 4, 1);
        kind("mit", "signal", 4, "Nach dem Signal");
        kind("ohne", "usual", 5, "Vergleichbare Aktien ohne das Signal, an denselben Tagen");
        name("Messbar", 6, 2);
        name("Fälle", 7, 2);
        if (bought) {
            name("Schein", 8, 1).setTooltip(MeasureState.tip("Was mit einem Optionsschein statt der Aktie im Mittel herausgekommen wäre.\n\n" + EvidenceText.WARRANT));
            kind("mit", "signal", 8, "Nach dem Signal");
            kind("ohne", "usual", 9, "Scheine auf vergleichbare Aktien ohne das Signal, an denselben Tagen");
        }
        for (int i = 0; i < outcomes.size(); i++) {
            Outcome outcome = outcomes.get(i);
            boolean enough = outcome.enough();
            figure(String.valueOf(outcome.days()), i, 1, "days");
            figure(enough ? EvidenceText.percent(outcome.mean()) : "–", i, 2, null);
            figure(enough ? EvidenceText.percent(outcome.usualMean()) : "–", i, 3, "muted");
            figure(enough ? EvidenceText.share(outcome.hits(expectation)) : "–", i, 4, null);
            figure(enough ? EvidenceText.share(outcome.usualHits(expectation)) : "–", i, 5, "muted");
            figure(word(outcome.verdict()), i, 6, measurable(outcome) ? "measurable" : "muted");
            figure(EvidenceText.number(outcome.cases()), i, 7, "muted");
            if (!bought) continue;
            Optional<WarrantOutcome> warrant = warrant(outcome);
            figure(warrant.map(one -> EvidenceText.whole(one.mean())).orElse("–"), i, 8, null);
            figure(warrant.map(one -> EvidenceText.whole(one.usualMean())).orElse("–"), i, 9, "muted");
        }
    }

    private static String word(Verdict verdict) {
        return switch (verdict) {
            case BETTER -> "besser";
            case WORSE -> "schlechter";
            case NO_DIFFERENCE -> "nein";
            case TOO_FEW -> "–";
        };
    }

    private static boolean measurable(Outcome outcome) {
        return outcome.verdict() == Verdict.BETTER || outcome.verdict() == Verdict.WORSE;
    }

    /** Lies behind the figures of one number of days, from the bars down to the cases. */
    private Region column(Outcome outcome) {
        Region column = new Region();
        column.getStyleClass().add("evidence-column");
        column.setId("evidence-days-" + outcome.days());
        column.pseudoClassStateChanged(CHOSEN, outcome.days() == days);
        column.setAccessibleRole(AccessibleRole.BUTTON);
        column.setAccessibleText(EvidenceText.row(report, outcome));
        Tooltip.install(column, MeasureState.tip(EvidenceText.facts(report, outcome) + (outcome.enough() ? " " + EvidenceText.certainty(outcome) : "")
                + (warrant(outcome).isPresent() ? "\n" + EvidenceText.warrant(report, outcome) : "")));
        column.setOnMouseClicked(event -> choose(outcome.days()));
        columns.add(column);
        return column;
    }

    private void choose(int days) {
        if (around != null) {
            around.accept(days);
            return;
        }
        this.days = days;
        refresh();
    }

    private void step(int by) {
        if (report == null) return;
        List<Integer> all = report.outcomes().stream().map(Outcome::days).toList();
        int next = all.indexOf(days) + by;
        if (next >= 0 && next < all.size()) choose(all.get(next));
    }

    private Label name(String text, int row, int span) {
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        table.add(label, 0, row, span, 1);
        return label;
    }

    private void kind(String text, String colour, int row, String explanation) {
        Region mark = new Region();
        mark.getStyleClass().addAll("evidence-mark", colour);
        Label label = new Label(text, mark);
        label.setGraphicTextGap(5);
        label.setTooltip(new Tooltip(explanation));
        table.add(label, 1, row);
    }

    private void figure(String text, int index, int row, String style) {
        Label label = new Label(text);
        label.getStyleClass().add("evidence-figure");
        if (style != null) label.getStyleClass().add(style);
        label.setMouseTransparent(true);
        label.setMinWidth(Region.USE_PREF_SIZE);
        GridPane.setHalignment(label, HPos.CENTER);
        table.add(label, 2 + index, row);
    }

    /** The situations worth a look: the one of the share, step by step wider, and each trend for all shares. */
    private List<Situation> situations(Situation shown) {
        Set<Situation> all = new LinkedHashSet<>(wanted.widening());
        for (Situation.Trend trend : Situation.Trend.values()) all.add(new Situation(Situation.Market.ANY, trend, Situation.Phase.ANY));
        all.add(shown);
        return all.stream().filter(one -> one.equals(shown) || evidence.report(subjectId, one).isPresent()).toList();
    }

    private static String name(Situation situation) {
        String text = situation.text();
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private ContextMenu commands() {
        MenuItem ask = new MenuItem("Berater fragen");
        ask.setId("evidence-ask-advisor");
        ask.setOnAction(event -> ask());
        ContextMenu menu = new ContextMenu(ask);
        evidence.subject(subjectId).flatMap(EvidenceCard::question).ifPresent(menu.getItems()::add);
        menu.getItems().addAll(further.get());
        menu.setId("evidence-commands");
        return menu;
    }

    /** "Was ist das?", which opens the glossary at the pattern, indicator or strategy behind a signal; empty where that has no entry. */
    static Optional<MenuItem> question(EvidenceSubject signal) {
        String term = SignalTerms.of(signal);
        return Terms.of(term).map(known -> Terms.question(term));
    }

    /** Lays the shown record in front of the advisors, for a question about it. */
    void ask() {
        AdvisorComposer.get().attach(attachment());
    }

    AdvisorAttachment attachment() {
        EvidenceSubject subject = evidence.subject(subjectId).orElseThrow();
        StringBuilder details = new StringBuilder("Gemessene Trefferquote von „").append(subject.label()).append("“, Kennung ").append(subject.id()).append(".\n");
        if (report != null) {
            details.append("Lage: ").append(EvidenceText.basis(report)).append(".\n");
            report.after(days).ifPresent(outcome -> {
                details.append(EvidenceText.sentence(report, outcome)).append('\n');
                if (warrant(outcome).isPresent()) details.append(EvidenceText.warrant(report, outcome)).append('\n');
            });
        }
        details.append("evidence_ask liefert alle Zahlen dazu, auch für andere Lagen.");
        return new AdvisorAttachment(Suggestions.SIGNAL, subject.label(), details.toString());
    }

    private static ColumnConstraints wide(double width) {
        return new ColumnConstraints(width, width, width);
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }
}
