package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.Opinion;
import com.aresstack.aitrader.application.insight.Assessment;
import com.aresstack.aitrader.application.insight.Criterion;
import com.aresstack.aitrader.application.insight.HypothesisPage;
import com.aresstack.aitrader.application.insight.HypothesisWords;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.insight.PriceCourse;
import com.aresstack.aitrader.application.insight.ReportText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.assistant.Suggestions;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.finder.FinderDesk;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One hypothesis to read, from top to bottom: what was supposed, what the prices did since, what speaks for it and what
 * against it, what would refute it, what the advisors made of it, and the reports all of this is taken from.
 */
final class HypothesisView extends BorderPane implements Presentable {
    /** What the page asks of the window around it. JavaFX thread. */
    interface Host {
        void add();

        void edit(Hypothesis hypothesis);

        void state(Hypothesis hypothesis, Hypothesis.State state);

        /** Everything anew from data, which costs nothing. */
        void refresh(Hypothesis hypothesis);

        /** The advisors are to assess it, which costs credit. */
        void assess(Hypothesis hypothesis);

        /** The user wants to say how the companies are connected with the countries. */
        void links();
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm 'Uhr'", Locale.GERMAN);
    private static final double READING_WIDTH = 980, GAP = 10;
    /** So many earlier versions of a report are offered at the most, one for each day. */
    private static final int EARLIER = 20;

    /** Something on the page an advisor can point at. */
    private record Place(String text, Node node) {
    }

    private final Insights insights;
    private final DesktopContext context;
    private final Host host;

    private final Label title = Statements.text("", "report-title");
    private final Label meta = Statements.text("", "report-meta");
    private final HBox leading = new HBox();
    private final ChoiceMenu<Hypothesis.State> state = new ChoiceMenu<>("Stand der Hypothese");
    private final IconButton edit = new IconButton(InsightIcons.PENCIL, "Hypothese ändern");
    private final MenuButton renew = new MenuButton();
    private final MenuItem fromData = new MenuItem("Aus Daten, kostenlos");
    private final MenuItem byAdvisors = new MenuItem("Mit Einschätzung der Berater");
    private final ProgressBar progress = new ProgressBar(ProgressIndicator.INDETERMINATE_PROGRESS);
    private final Label trouble = Statements.text("", "report-trouble");
    private final VBox top = new VBox();
    private final VBox parts = new VBox(GAP);
    private final ScrollPane scroll = new ScrollPane();
    private final EmptyState empty = new EmptyState(null, "");
    private final Map<String, Place> places = new LinkedHashMap<>();
    /** What the user has opened on this page, so that new data does not close it again. */
    private final Set<String> opened = new HashSet<>();
    private HypothesisPage page;
    private HypothesisPage.Sheet single;
    /** An earlier assessment the user is reading; null for the newest. */
    private Report earlier;
    private String working = "";

    HypothesisView(Insights insights, DesktopContext context, Host host) {
        this.insights = insights;
        this.context = context;
        this.host = host;
        getStyleClass().add("report-page");
        setMinSize(0, 0);
        progress.getStyleClass().add("report-progress");
        progress.setMaxWidth(Double.MAX_VALUE);
        trouble.setId("hypothesis-trouble");
        trouble.setGraphic(Icons.of(Icons.ALERT, 14));
        trouble.setMaxWidth(Double.MAX_VALUE);
        trouble("");
        top.getChildren().addAll(head(), progress, trouble);
        setTop(top);
        parts.getStyleClass().add("parts");
        parts.setMaxWidth(READING_WIDTH);
        parts.setMinWidth(0);
        StackPane middle = new StackPane(parts);
        middle.setAlignment(Pos.TOP_CENTER);
        middle.getStyleClass().add("report-middle");
        middle.setOnContextMenuRequested(event -> {
            if (page == null && single == null) return;
            ContextMenu menu = new ContextMenu(asking(), copying());
            menu.setAutoHide(true);
            menu.show(middle, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        scroll.setContent(middle);
        scroll.setId("hypothesis-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        empty.setId("hypothesis-empty");
        empty.loading("Hypothesen werden gelesen");
        setCenter(empty);
        // What the user thinks of the market.
        Confidential.mark(title, meta, parts);
        working("");
        tools();
    }

    // ── The head ────────────────────────────────────────────────

    private HBox head() {
        title.setId("hypothesis-title");
        meta.setId("hypothesis-meta");
        VBox names = new VBox(1, title, meta);
        names.setMinWidth(0);
        names.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(names, Priority.ALWAYS);
        state.setId("hypothesis-state");
        for (Hypothesis.State each : Hypothesis.State.values()) state.add(each, Character.toUpperCase(each.label().charAt(0)) + each.label().substring(1));
        state.setOnChosen(chosen -> {
            if (page != null && page.hypothesis().state() != chosen) host.state(page.hypothesis(), chosen);
        });
        edit.setId("hypothesis-edit");
        edit.setOnAction(event -> {
            if (page != null) host.edit(page.hypothesis());
        });
        renew.setId("hypothesis-renew");
        renew.getStyleClass().add("icon-menu");
        renew.setGraphic(Icons.of(Icons.REFRESH, Ui.ICON_SIZE));
        renew.setFocusTraversable(false);
        renew.setTooltip(new Tooltip("Hypothese neu prüfen, mit den Daten von jetzt"));
        fromData.setId("hypothesis-renew-data");
        fromData.setOnAction(event -> host.refresh(page.hypothesis()));
        byAdvisors.setId("hypothesis-renew-advisors");
        byAdvisors.setOnAction(event -> host.assess(page.hypothesis()));
        renew.getItems().addAll(fromData, byAdvisors);
        renew.setOnShowing(event -> price());
        HBox tools = new HBox(4, state, edit, renew);
        tools.setAlignment(Pos.CENTER_RIGHT);
        tools.setMinWidth(Region.USE_PREF_SIZE);
        leading.setAlignment(Pos.CENTER);
        HBox head = new HBox(12, leading, names, tools);
        head.getStyleClass().addAll("report-head", "hypothesis-head");
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMinWidth(0);
        return head;
    }

    /** Something of the window around it that stands before everything else: the way to the list when it is hidden. */
    void leading(Node node) {
        leading.getChildren().setAll(node);
        leading.visibleProperty().bind(node.visibleProperty());
        leading.managedProperty().bind(node.visibleProperty());
    }

    /** One line below the head that says what is missing for new data; it hides itself when nothing is. */
    void hint(Node line) {
        line.getStyleClass().add("report-hint");
        top.getChildren().add(line);
    }

    /** What the advisors would cost is asked when somebody opens the menu; until the answer is here the last one stands. */
    private void price() {
        if (page == null) return;
        Hypothesis hypothesis = page.hypothesis();
        context.worker().execute(() -> {
            InsightModel.Price price = insights.price(hypothesis);
            Platform.runLater(() -> {
                byAdvisors.setText("Mit Einschätzung der Berater" + (price.possible() && !price.words().isEmpty() ? ", " + price.words() : ""));
                byAdvisors.setDisable(!price.possible());
                MenuTips.tip(byAdvisors, price.possible() ? "Ein Sprachmodell wägt die Befunde ab. Es bekommt die Hypothese und was hier steht, aber nichts aus deinem Depot." : price.obstacle());
            });
        });
    }

    /** What is being done for the hypothesis on the page, in words; empty when nothing is. */
    void working(String words) {
        boolean changed = words.isEmpty() != working.isEmpty();
        working = words;
        progress.setVisible(!words.isEmpty());
        renew.setDisable(!words.isEmpty());
        meta();
        // A price that is on its way is not one that does not exist.
        if (changed && page != null && !page.measured()) fill(true, this::cards);
    }

    void trouble(String text) {
        trouble.setText(text);
        trouble.setVisible(!text.isEmpty());
        trouble.setManaged(!text.isEmpty());
    }

    private void tools() {
        for (Node tool : List.of(state, edit, renew)) {
            tool.setVisible(page != null);
            tool.setManaged(page != null);
        }
    }

    private void meta() {
        String said = !working.isEmpty() ? working : page != null ? about(page) : single != null ? moment(single.report().createdAt()) : "";
        meta.setText(said);
        meta.setVisible(!said.isEmpty());
        meta.setManaged(!said.isEmpty());
    }

    private String about(HypothesisPage page) {
        Hypothesis hypothesis = page.hypothesis();
        List<String> said = new ArrayList<>(List.of(HypothesisWords.expected(hypothesis)));
        String time = HypothesisWords.time(page, today());
        if (!time.isEmpty()) said.add(time);
        said.add("aufgestellt am " + BriefingText.day(page.worded(), today()));
        if (hypothesis.origin() == Hypothesis.Origin.MACHINE_SUGGESTED) said.add("Vorschlag eines Beraters");
        return String.join(" · ", said);
    }

    private LocalDate today() {
        return HypothesisWords.today(insights.now());
    }

    private String moment(Instant at) {
        LocalDate day = HypothesisWords.today(at);
        return (day.equals(today()) ? "heute" : BriefingText.day(day, today())) + ", " + TIME.format(at.atZone(HypothesisPage.ZONE));
    }

    // ── What is on the page ─────────────────────────────────────

    /** There is no hypothesis at all. */
    void nothing() {
        page = null;
        single = null;
        title.setText("Hypothesen");
        tools();
        meta();
        empty.show(Icons.BULB, "Stell eine Vermutung auf, zum Beispiel „Neue Zölle belasten Autohersteller“. Das Programm misst sie an den Kursen.").action("Aufstellen", host::add);
        setCenter(empty);
    }

    void show(HypothesisPage next) {
        boolean same = page != null && page.hypothesis().id().equals(next.hypothesis().id());
        if (same && page.equals(next)) return;
        if (!same) begin();
        page = next;
        single = null;
        title.setText(next.hypothesis().title());
        state.setWanted(next.hypothesis().state());
        fill(same, this::cards);
    }

    private List<Node> cards() {
        List<Node> cards = new ArrayList<>();
        supposed().ifPresent(cards::add);
        cards.add(courses());
        if (!page.supporting().isEmpty() || !page.contradicting().isEmpty() || page.sheets().stream().anyMatch(sheet -> sheet.report().kind() == ReportKind.TECHNICAL)) cards.add(weighed());
        cards.add(criteria());
        if (page.assessment() != null) cards.add(assessed());
        if (!page.sheets().isEmpty()) cards.add(sheets());
        if (!page.missing().isEmpty()) cards.add(missing());
        return cards;
    }

    /** A report that belongs to no hypothesis. */
    void show(HypothesisPage.Sheet next) {
        boolean same = single != null && single.report().id().equals(next.report().id());
        if (same && single.equals(next)) return;
        if (!same) begin();
        page = null;
        single = next;
        title.setText(next.title() + (next.subject().isEmpty() ? "" : " · " + next.subject()));
        fill(same, () -> {
            VBox card = card("hypothesis-report", next.report().summary());
            card.getChildren().add(Statements.of(next.report(), insights::sourceName));
            int at = 0;
            for (Finding finding : next.report().findings()) place("report-" + at++, finding.text(), card);
            return List.of(card);
        });
    }

    private void begin() {
        opened.clear();
        earlier = null;
        trouble("");
    }

    /** Puts everything in place at once, so that new data never leaves a gap, and the reader where they were. */
    private void fill(boolean stay, Supplier<List<Node>> making) {
        tools();
        meta();
        double at = stay ? scroll.getVvalue() : 0;
        places.clear();
        parts.getChildren().setAll(making.get());
        if (getCenter() != scroll) setCenter(scroll);
        scroll.layout();
        scroll.setVvalue(at);
    }

    private VBox card(String id, String heading, Node... beside) {
        VBox card = new VBox();
        card.setId(id);
        card.getStyleClass().add("part");
        card.setMinWidth(0);
        Label name = Statements.text(heading, "part-title");
        HBox head = new HBox(8, name);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getChildren().addAll(beside);
        if (!heading.isEmpty()) card.getChildren().add(head);
        return card;
    }

    private void place(String id, String text, Node node) {
        places.put(id, new Place(text, node));
    }

    private Hyperlink link(String text, Runnable run) {
        Hyperlink link = new Hyperlink(text);
        link.setMinWidth(Region.USE_PREF_SIZE);
        link.setOnAction(event -> {
            link.setVisited(false);
            run.run();
        });
        return link;
    }

    /** The name of a security: a click opens its chart, the right button the common menu. */
    private Label name(Hypothesis.Security security) {
        Label name = Statements.text(security.name(), "security-name");
        name.setTooltip(new Tooltip("Chart öffnen"));
        name.setMaxWidth(Region.USE_PREF_SIZE);
        name.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) open(security);
        });
        name.setOnContextMenuRequested(event -> {
            event.consume();
            instrument(security, found -> InstrumentActions.show(context.research(), new InstrumentActions.Target(found, null, null, PanelKind.INSIGHT, name), event.getScreenX(), event.getScreenY()));
        });
        return name;
    }

    private void open(Hypothesis.Security security) {
        trouble("");
        String wanted = security.isin().isEmpty() ? security.name() : security.isin();
        context.worker().execute(() -> {
            try {
                Stagehand.get().open(PanelKind.CHART.label(), wanted);
            } catch (RuntimeException unknown) {
                Platform.runLater(() -> trouble(unknown.getMessage()));
            }
        });
    }

    private void instrument(Hypothesis.Security security, Consumer<Instrument> then) {
        if (context.overview() == null) return;
        String wanted = security.isin().isEmpty() ? security.name() : security.isin();
        context.worker().execute(() -> SelectionDefaults.instrument(context.overview().findInstruments(wanted).instruments(), wanted).ifPresent(found -> Platform.runLater(() -> then.accept(found))));
    }

    /** What was supposed, in the user's own words. */
    private Optional<Node> supposed() {
        Hypothesis hypothesis = page.hypothesis();
        List<String> where = new ArrayList<>(hypothesis.countries().stream().map(Countries::name).toList());
        where.addAll(hypothesis.sectors());
        if (hypothesis.statement().isBlank() && where.isEmpty()) return Optional.empty();
        VBox card = card("hypothesis-statement", "");
        if (!hypothesis.statement().isBlank()) card.getChildren().add(Statements.text(hypothesis.statement(), "supposed"));
        if (!where.isEmpty()) card.getChildren().add(Statements.text(String.join(" · ", where), "statement-source"));
        place("statement", hypothesis.statement().isBlank() ? hypothesis.title() : hypothesis.statement(), card);
        return Optional.of(card);
    }

    // ── The prices since ────────────────────────────────────────

    private Node courses() {
        Hypothesis hypothesis = page.hypothesis();
        VBox card = card("hypothesis-courses", "Kurse seit dem " + BriefingText.day(page.worded(), today()));
        if (hypothesis.instruments().isEmpty()) {
            card.getChildren().add(offer("Es ist noch kein Wertpapier dabei, an dem sie sich messen lässt.", "Hinzufügen"));
            return card;
        }
        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(11);
        grid.setMinWidth(0);
        ColumnConstraints names = new ColumnConstraints(), line = new ColumnConstraints(), result = new ColumnConstraints(), action = new ColumnConstraints();
        names.setHgrow(Priority.ALWAYS);
        names.setMinWidth(0);
        line.setPercentWidth(24);
        result.setHalignment(HPos.RIGHT);
        result.setMinWidth(Region.USE_PREF_SIZE);
        action.setMinWidth(Region.USE_PREF_SIZE);
        grid.getColumnConstraints().addAll(names, line, result, action);
        int row = 0;
        for (Hypothesis.Security security : hypothesis.instruments()) {
            PriceCourse course = page.courses().stream().filter(each -> each.security().equals(security)).findFirst().orElse(null);
            course(grid, row++, security, course, hypothesis.direction());
        }
        card.getChildren().add(grid);
        return card;
    }

    private void course(GridPane grid, int row, Hypothesis.Security security, PriceCourse course, Hypothesis.Direction direction) {
        VBox left = new VBox(1, name(security));
        left.setMinWidth(0);
        products(security, direction).ifPresent(products -> grid.add(products, 3, row));
        if (course == null) {
            String gap = working.isEmpty() ? "Seitdem liegt kein Schlusskurs vor" : "Kurse werden geholt …";
            left.getChildren().add(Statements.text(gap, "statement-source"));
            grid.add(left, 0, row, 3, 1);
            place("course-" + row, security.name() + ": " + gap, left);
            return;
        }
        String way = BriefingText.price(course.start().close(), course.currency()) + " → " + BriefingText.price(course.end().close(), course.currency());
        Label prices = Statements.text(way, "statement-source");
        prices.setTooltip(HypothesisList.tip(HypothesisWords.price(course, course.start(), today()) + "\n" + HypothesisWords.price(course, course.end(), today())
                + (course.late() ? "\nFrühere Kurse liegen nicht vor." : "")));
        left.getChildren().add(prices);
        Sparkline line = new Sparkline();
        line.show(course.points().stream().map(PriceCourse.Point::close).toList(), course.start().close());
        line.setPrefHeight(30);
        line.setMinHeight(30);
        Label change = new Label(BriefingText.signed(course.change()));
        change.getStyleClass().addAll("course-change", course.change() > 0 ? "up" : course.change() < 0 ? "down" : "flat");
        change.setMinWidth(Region.USE_PREF_SIZE);
        VBox right = new VBox(1, change);
        right.setAlignment(Pos.CENTER_RIGHT);
        right.setMinWidth(Region.USE_PREF_SIZE);
        String verdict = HypothesisWords.verdict(course, direction);
        if (!verdict.isEmpty()) {
            Label said = new Label(verdict);
            said.getStyleClass().add("statement-source");
            said.setMinWidth(Region.USE_PREF_SIZE);
            String against = HypothesisWords.against(course, direction);
            if (!against.isEmpty()) said.setTooltip(HypothesisList.tip(against));
            right.getChildren().add(said);
        }
        grid.add(left, 0, row);
        grid.add(line, 1, row);
        grid.add(right, 2, row);
        GridPane.setValignment(line, VPos.CENTER);
        place("course-" + row, security.name() + ": " + BriefingText.signed(course.change()) + (verdict.isEmpty() ? "" : ", " + verdict), right);
    }

    /** The way to warrants that gain when it comes as supposed, until the day the hypothesis is good for; only for one that is open and expects a direction. */
    private Optional<Node> products(Hypothesis.Security security, Hypothesis.Direction direction) {
        FinderDesk finder = direction == Hypothesis.Direction.OPEN || page.hypothesis().state() != Hypothesis.State.OPEN ? null : context.research().find(FinderDesk.class).orElse(null);
        if (finder == null) return Optional.empty();
        int days = (int) Math.max(0, page.until().map(end -> ChronoUnit.DAYS.between(today(), end)).orElse(0L));
        Opinion opinion = Opinion.usual(direction == Hypothesis.Direction.RISING ? Expectation.View.RISES : Expectation.View.FALLS).withDays(days);
        IconButton search = AdvisorMay.press(new IconButton(Icons.WARRANT, "Optionsscheine für " + direction.label() + " suchen"));
        search.setAccessibleText("Optionsscheine auf " + security.name() + " für " + direction.label() + " suchen");
        search.setOnAction(event -> instrument(security, found -> finder.open(FittingProducts.Request.of(found, opinion))));
        return Optional.of(search);
    }

    /** Something the user has not said yet, and the way to say it. */
    private Node offer(String sentence, String action) {
        HBox line = new HBox(4, Statements.text(sentence, "statement-missing"), link(action, () -> host.edit(page.hypothesis())));
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinWidth(0);
        return line;
    }

    // ── For and against ─────────────────────────────────────────

    private Node weighed() {
        boolean directed = page.directed();
        return new Halves(side("for", directed ? "Dafür" : "Für steigende Kurse", page.supporting()), side("against", directed ? "Dagegen" : "Für fallende Kurse", page.contradicting()), GAP);
    }

    /** @param heading what the findings speak for, e.g. "Dagegen" or "Für steigende Kurse" */
    private VBox side(String id, String heading, List<HypothesisPage.Side> sides) {
        int count = HypothesisPage.count(sides);
        Label number = new Label(count == 0 ? "" : String.valueOf(count));
        number.getStyleClass().add("part-count");
        VBox card = card("hypothesis-" + id, heading, number);
        if (count == 0) card.getChildren().add(Statements.text("In den Daten spricht nichts " + Character.toLowerCase(heading.charAt(0)) + heading.substring(1) + ".", "statement-missing"));
        int at = 0;
        for (HypothesisPage.Side side : sides) {
            VBox group = new VBox(3);
            group.setMinWidth(0);
            if (side.security() != null) group.getChildren().add(name(side.security()));
            Statements said = new Statements(side.findings(), insights::sourceName);
            group.getChildren().add(said);
            card.getChildren().add(group);
            for (Finding finding : side.findings()) place(id + "-" + at++, heading + ": " + (side.security() == null ? "" : side.security().name() + ": ") + finding.text(), said);
        }
        return card;
    }

    // ── What would refute it ────────────────────────────────────

    private Node criteria() {
        VBox card = card("hypothesis-refuted", "Widerlegt, wenn");
        if (page.criteria().isEmpty()) {
            card.getChildren().add(offer("Es ist noch nicht festgelegt, was gegen sie spräche.", "Festlegen"));
            return card;
        }
        int at = 0;
        for (Criterion criterion : page.criteria()) {
            boolean met = criterion.state() == Criterion.State.MET;
            Node sign = Icons.of(met ? Icons.ALERT : criterion.state() == Criterion.State.YOURS ? Icons.EYE : InsightIcons.CIRCLE, 15);
            StackPane place = new StackPane(sign);
            place.setMinWidth(18);
            place.setAlignment(Pos.TOP_CENTER);
            place.getStyleClass().add(met ? "criterion-met" : "criterion-open");
            String wording = HypothesisWords.wording(criterion);
            String stands = criterion.state() == Criterion.State.UNMEASURED && !working.isEmpty() ? "wird geprüft …" : HypothesisWords.state(criterion, today());
            VBox words = new VBox(Statements.text(wording, "statement"), Statements.text(Character.toUpperCase(stands.charAt(0)) + stands.substring(1), met ? "criterion-met-words" : "statement-source"));
            words.setMinWidth(0);
            HBox.setHgrow(words, Priority.ALWAYS);
            HBox line = new HBox(8, place, words);
            line.setMinWidth(0);
            card.getChildren().add(line);
            place("criterion-" + at++, "Widerlegt, wenn: " + wording + " (" + stands + ")", line);
        }
        return card;
    }

    // ── What the advisors made of it ────────────────────────────

    private Node assessed() {
        Assessment newest = page.assessment();
        Assessment shown = earlier == null || newest.versions().stream().noneMatch(version -> version.ref().equals(earlier.ref())) ? newest : newest.showing(earlier);
        VBox card = card("hypothesis-assessment", "Einschätzung der Berater", filler(), time(shown.report(), newest.versions().size() > 1, () -> newest.versions(), version -> {
            earlier = version;
            HypothesisPage same = page;
            page = null;
            show(same);
        }));
        if (shown.outdated()) card.getChildren().add(Statements.text("Seither gibt es neuere Daten.", "statement-source"));
        int at = 0;
        for (Assessment.Paragraph paragraph : shown.paragraphs()) {
            VBox said = new VBox(1);
            said.setMinWidth(0);
            if (!paragraph.heading().isEmpty()) said.getChildren().add(Statements.text(paragraph.heading(), "statement-heading"));
            said.getChildren().add(Statements.text(paragraph.text(), "assessment"));
            card.getChildren().add(said);
            place("assessment-" + at++, "Einschätzung der Berater: " + paragraph.text(), said);
        }
        return card;
    }

    private static Region filler() {
        Region filler = new Region();
        HBox.setHgrow(filler, Priority.ALWAYS);
        return filler;
    }

    /** When a report was made; a menu of the earlier versions where there are some. */
    private Node time(Report report, boolean several, Supplier<List<Report>> versions, Consumer<Report> choose) {
        if (!several) {
            Label when = new Label(moment(report.createdAt()));
            when.getStyleClass().add("report-meta");
            when.setMinWidth(Region.USE_PREF_SIZE);
            return when;
        }
        MenuButton menu = AdvisorMay.press(new MenuButton(moment(report.createdAt())));
        menu.getStyleClass().add("report-versions");
        menu.setTooltip(new Tooltip("Frühere Fassungen"));
        menu.setMinWidth(Region.USE_PREF_SIZE);
        menu.getItems().add(new MenuItem("Frühere Fassungen werden gelesen …"));
        menu.setOnShowing(event -> context.worker().execute(() -> {
            List<Report> kept = daily(versions.get());
            Platform.runLater(() -> menu.getItems().setAll(kept.stream().map(version -> {
                MenuItem item = new MenuItem(moment(version.createdAt()));
                item.setDisable(version.ref().equals(report.ref()));
                item.setOnAction(chosen -> choose.accept(version));
                return item;
            }).toList()));
        }));
        return menu;
    }

    /** The last version of every day; a report made every few hours would fill the menu otherwise. */
    static List<Report> daily(List<Report> versions) {
        Map<LocalDate, Report> days = new LinkedHashMap<>();
        for (Report version : versions) days.putIfAbsent(HypothesisWords.today(version.createdAt()), version);
        return days.values().stream().limit(EARLIER).toList();
    }

    // ── What all this is taken from ─────────────────────────────

    private Node sheets() {
        VBox card = card("hypothesis-sheets", "Berichte dazu");
        for (HypothesisPage.Sheet sheet : page.sheets()) card.getChildren().add(sheet(sheet, sheet.report()));
        return card;
    }

    private Region sheet(HypothesisPage.Sheet sheet, Report version) {
        String name = sheet.title() + (sheet.subject().isEmpty() ? "" : ", " + sheet.subject());
        VBox words = new VBox(1, Statements.text(name, "sheet-name"), Statements.text(version.summary(), "statement-source"));
        VBox box = new VBox();
        Node time = time(version, sheet.report().version() > 1, () -> insights.versions(version.id()), chosen -> {
            opened.add(name);
            box.getChildren().setAll(sheet(sheet, chosen));
        });
        if (time instanceof Label label && !sheet.freshness().current()) label.setTooltip(HypothesisList.tip(sheet.freshness().reason()));
        Fold fold = fold(name, words, time, () -> Statements.of(version, insights::sourceName));
        box.getChildren().add(fold);
        box.setMinWidth(0);
        place("sheet-" + sheet.report().id(), name + ": " + version.summary(), fold);
        return box;
    }

    private Node missing() {
        VBox card = card("hypothesis-missing", "");
        String name = "Was noch fehlt";
        int count = page.missing().size();
        Fold fold = fold(name, Statements.text(name + " (" + count + ")", "sheet-name"), null, () -> {
            VBox lines = new VBox(4);
            lines.setMinWidth(0);
            page.missing().forEach(gap -> lines.getChildren().add(Statements.text(gap, "statement")));
            if (!page.hypothesis().instruments().isEmpty() && !page.hypothesis().countries().isEmpty()) lines.getChildren().add(link("Länderbezüge eintragen", host::links));
            return lines;
        });
        card.getChildren().add(fold);
        place("missing", name + ": " + String.join(" ", page.missing()), fold);
        return card;
    }

    /** One that is open again when the page is filled with new data. */
    private Fold fold(String name, Region head, Node beside, Supplier<Region> more) {
        Fold fold = new Fold(name, head, beside, more);
        fold.onOpened(open -> {
            if (open) opened.add(name);
            else opened.remove(name);
        });
        fold.open(opened.contains(name));
        return fold;
    }

    // ── Taking it elsewhere ─────────────────────────────────────

    private String text() {
        return page != null ? ReportText.render(page, insights.now()) : ReportText.readable(single.report(), insights::sourceName, insights.now());
    }

    MenuItem copying() {
        MenuItem copy = new MenuItem(single != null ? "Bericht kopieren" : "Hypothese kopieren");
        copy.setDisable(page == null && single == null);
        copy.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(text());
            Clipboard.getSystemClipboard().setContent(content);
        });
        return copy;
    }

    private MenuItem asking() {
        MenuItem ask = new MenuItem("Berater fragen");
        ask.setOnAction(event -> {
            String name = title.getText();
            AdvisorComposer.get().attach(new AdvisorAttachment(Suggestions.HYPOTHESIS, name.length() <= 40 ? name : name.substring(0, 38).strip() + "…", text()));
        });
        return ask;
    }

    // ── What an advisor can point at ────────────────────────────

    @Override public String heading() {
        return "Was auf der Seite steht";
    }

    @Override public List<Item> items() {
        return places.entrySet().stream().map(place -> new Item(place.getKey(), place.getValue().text())).toList();
    }

    @Override public Optional<Spot> show(String id) {
        Place place = places.get(id);
        if (place == null) return Optional.empty();
        reveal(place.node());
        return Optional.of(new Spot(place.node(), () -> place.node().getLayoutBounds()));
    }

    private void reveal(Node node) {
        double view = scroll.getViewportBounds().getHeight(), whole = scroll.getContent().getLayoutBounds().getHeight();
        if (view <= 0 || whole <= view) return;
        Bounds at = scroll.getContent().sceneToLocal(node.localToScene(node.getLayoutBounds()));
        double first = scroll.getVvalue() * (whole - view);
        if (at.getMinY() >= first && at.getMaxY() <= first + view) return;
        scroll.setVvalue(Math.max(0, Math.min(1, (at.getMinY() - view * 0.2) / (whole - view))));
    }

    /** Pointing changes nothing on the page, so there is nothing to take back. */
    @Override public void release() {
    }

    @Override public boolean loading() {
        return page == null && single == null && getCenter() == empty && empty.icon() == null || !working.isEmpty();
    }
}
