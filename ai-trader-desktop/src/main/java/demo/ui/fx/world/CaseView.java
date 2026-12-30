package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.WorldImpact.Since;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.WorldCase;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * One event: what it is about, which countries take part, which shares it reaches with their prices since, why it does
 * so, and its reports.
 */
final class CaseView extends BorderPane {
    /** Wider than this the reasons stand beside the table, else below it. */
    private static final double BESIDE = 720;
    private static final int MOST_COUNTRIES = 9, LATER_DATES = 5;
    /** Lower than this the reasons below the table would leave neither of them a line to read. */
    private static final double ROOM_FOR_REASONS = 230;
    /** Below this width the small course of reports would squeeze the title. */
    private static final double ROOM_FOR_COURSE = 460;

    /** What the user can do here; the window carries it out. */
    interface Actions {
        void country(String code);

        /** Shows the impact for this direction instead of the reported one. */
        void assume(CaseDirection direction);

        void since(Since moment);

        /** Shows a date the event is heading for in the event calendar. */
        void date(CaseDates.Ahead date);

        void chart(Company share);

        void menu(Company share, Node at);

        /** A share was chosen in the table. */
        void looked(Company share);

        void back();
    }

    /**
     * Everything the page shows.
     *
     * @param reaction  the prices since the chosen moment; null until they are read
     * @param loading   true while prices are being read
     * @param ownShares how many shares the user holds or watches
     * @param about     how the event reaches the one share the list is about; null for none
     * @param dates     what the event is heading for, the next first
     */
    record State(CaseImpact impact, List<Since> moments, Since since, CaseMoves.Reaction reaction, boolean loading, int ownShares,
                 CaseImpact.CompanyStep about, List<CaseDates.Ahead> dates, Instant now) {
        private String share() {
            return about == null ? "" : about.company().isin();
        }
    }

    private final Actions actions;
    private final Companies companies;
    private final ZoneId zone;
    private final IconButton back = new IconButton(Icons.ARROW_LEFT, "Zurück");
    private final Label title = new Label();
    private final Label course = new Label();
    /** What the event is heading for next; a click opens the calendar there. */
    private final Hyperlink nextDate = new Hyperlink();
    private final Tooltip nextDateTip = tip("");
    private final CourseStrip strip = new CourseStrip();
    private final CompactComboBox<CaseDirection> assumption = new CompactComboBox<>();
    private final CompactComboBox<Since> since = new CompactComboBox<>(value -> value == null ? "" : value.label());
    private final ProgressIndicator loading = new ProgressIndicator();
    /** The two choices, followed by one chip per country; whatever does not fit goes to the next line. */
    private final FlowPane controls = new FlowPane(6, 5);
    private final List<Node> choices;
    private final ImpactTable table;
    private final ReasonPane reasons;
    private final SplitPane split;
    private final NewsInGerman german;
    private final ReportsView reports;
    private final Tab impactTab;
    private final Tab reportsTab;
    private final TabPane tabs;
    private State state;
    private boolean filling;
    private double beside = 0.6, below = 0.58;

    CaseView(Companies companies, ZoneId zone, NewsInGerman german, ContextMenu menu, Actions actions) {
        this.companies = companies;
        this.german = german;
        reports = new ReportsView(german);
        this.zone = zone;
        this.actions = actions;
        getStyleClass().add("case-view");
        setMinSize(0, 0);

        title.setId("world-title");
        title.getStyleClass().add("case-heading");
        title.setWrapText(true);
        course.getStyleClass().add("case-line");
        course.setWrapText(true);
        AdvisorMay.press(back).setOnAction(event -> actions.back());
        showBack(false, "Zurück");
        nextDate.setId("world-next-date");
        nextDate.getStyleClass().add("case-next");
        nextDate.setGraphic(Icons.of(Icons.CALENDAR, 12));
        nextDate.setWrapText(true);
        nextDate.setTooltip(nextDateTip);
        AdvisorMay.press(nextDate).setOnAction(event -> {
            nextDate.setVisited(false);
            if (state != null && !state.dates().isEmpty()) actions.date(state.dates().get(0));
        });
        VBox titles = new VBox(1, title, course, nextDate);
        titles.setMinWidth(0);
        HBox.setHgrow(titles, Priority.ALWAYS);
        HBox head = new HBox(6, back, titles, strip);
        head.setAlignment(Pos.TOP_LEFT);

        assumption.setId("world-assumption");
        assumption.setAccessibleText("Angenommene Richtung");
        assumption.setTooltip(tip("Für welche Richtung die Wirkung gezeigt wird. „Laut Meldungen“ ist, wohin die Meldungen gerade deuten. "
                + "Mit der anderen Richtung siehst du, wen es träfe, wenn es anders kommt."));
        assumption.valueProperty().addListener((observable, before, value) -> {
            if (!filling && value != null) actions.assume(value);
        });
        since.setId("world-since");
        since.setAccessibleText("Kurse seit");
        since.setTooltip(tip("Ab wann die Kursbewegung gemessen wird. Verglichen wird mit dem letzten Schlusskurs davor."));
        since.valueProperty().addListener((observable, before, value) -> {
            if (!filling && value != null) actions.since(value);
        });
        loading.setMinSize(12, 12);
        loading.setPrefSize(12, 12);
        loading.setMaxSize(12, 12);
        Tooltip.install(loading, new Tooltip("Kurse werden gelesen"));
        HBox prices = new HBox(5, caption("Kurse seit"), since, loading);
        prices.setAlignment(Pos.CENTER_LEFT);
        HBox assumed = new HBox(5, caption("Angenommen"), assumption);
        assumed.setAlignment(Pos.CENTER_LEFT);
        choices = List.of(assumed, prices);
        controls.getChildren().addAll(choices);
        controls.setRowValignment(javafx.geometry.VPos.CENTER);
        VBox top = new VBox(5, head, controls);
        top.getStyleClass().add("case-head");

        reasons = new ReasonPane(actions::chart, actions::menu);
        table = new ImpactTable(this::explain, actions::chart, menu);
        split = new SplitPane(table.node(), reasons);
        split.getStyleClass().add("case-split");
        split.setMinSize(0, 0);
        SplitPane.setResizableWithParent(reasons, true);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(below);
        split.widthProperty().addListener((observable, before, width) -> turn(width.doubleValue()));
        split.heightProperty().addListener((observable, before, height) -> explainWhereItFits());

        impactTab = new Tab("Wirkung", split);
        reportsTab = new Tab("Meldungen", reports);
        tabs = new TabPane(impactTab, reportsTab);
        tabs.setId("world-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.setMinSize(0, 0);
        setTop(top);
        setCenter(tabs);
        widthProperty().addListener((observable, before, width) -> {
            boolean room = width.doubleValue() >= ROOM_FOR_COURSE;
            if (strip.isVisible() == room) return;
            strip.setVisible(room);
            strip.setManaged(room);
        });
    }

    /** Beside the table when there is room, below it otherwise; the user's borders are kept for both. */
    private void turn(double width) {
        Orientation wanted = width >= BESIDE ? Orientation.HORIZONTAL : Orientation.VERTICAL;
        if (split.getOrientation() == wanted) return;
        if (split.getDividerPositions().length == 1) {
            if (wanted == Orientation.HORIZONTAL) below = split.getDividerPositions()[0];
            else beside = split.getDividerPositions()[0];
        }
        split.setOrientation(wanted);
        split.setDividerPositions(wanted == Orientation.HORIZONTAL ? beside : below);
        explainWhereItFits();
    }

    /** A very low window shows the table alone. */
    private void explainWhereItFits() {
        boolean room = split.getOrientation() == Orientation.HORIZONTAL || split.getHeight() >= ROOM_FOR_REASONS || split.getHeight() <= 0;
        if (room == split.getItems().contains(reasons)) return;
        if (room) {
            split.getItems().add(reasons);
            split.setDividerPositions(split.getOrientation() == Orientation.HORIZONTAL ? beside : below);
        } else {
            below = split.getDividerPositions()[0];
            split.getItems().remove(reasons);
        }
    }

    private static Label caption(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("case-caption");
        label.setMinWidth(USE_PREF_SIZE);
        return label;
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(360);
        return tip;
    }

    /** Where the page stands in place of something else, an arrow leads back there. */
    void showBack(boolean wanted, String where) {
        back.setVisible(wanted);
        back.setManaged(wanted);
        back.setTooltipText(where);
    }

    /** Turns to the reports and to this one among them, e.g. after a click on a headline. */
    void showReport(String id) {
        tabs.getSelectionModel().select(reportsTab);
        reports.reveal(id);
    }

    /** For tests: the report chosen among those of the event. */
    Optional<CaseReport> chosenReport() {
        return reports.chosen();
    }

    ImpactTable table() {
        return table;
    }

    ReasonPane reasons() {
        return reasons;
    }

    State state() {
        return state;
    }

    void show(State next) {
        State before = state;
        state = next;
        WorldCase worldCase = next.impact().worldCase();
        boolean other = before == null || !before.impact().worldCase().id().equals(worldCase.id());
        title.setText(worldCase.title());
        course.setText(CaseText.course(worldCase, next.now(), zone));
        course.setTooltip(worldCase.sources().isEmpty() ? null : tip("Quellen: " + String.join(", ", worldCase.sources())));
        strip.show(worldCase, next.now(), zone);
        date(next);
        filling = true;
        try {
            List<CaseDirection> directions = worldCase.twoWays() ? List.of(CaseDirection.TOWARDS, CaseDirection.BACK) : List.of(CaseDirection.TOWARDS);
            if (other || before.impact().worldCase().direction() != worldCase.direction()) {
                assumption.setLabel(value -> value == null ? "" : worldCase.words(value) + (value == worldCase.direction() ? " (laut Meldungen)" : ""));
                assumption.getItems().setAll(directions);
            }
            assumption.setValue(next.impact().assumed());
            if (!next.moments().equals(since.getItems())) since.getItems().setAll(next.moments());
            since.setValue(next.since());
        } finally {
            filling = false;
        }
        loading.setVisible(next.loading());
        loading.setManaged(next.loading());
        if (other || !before.impact().countries().equals(next.impact().countries())) countries(next.impact().countries());
        table.show(ImpactRow.of(next.impact(), next.reaction(), next.ownShares(), next.about()), "Seit " + CaseText.day(next.since().time(), zone));
        if (other || !next.share().equals(before.share())) {
            table.select(ImpactRow.findCompany(table.rows(), next.share()).or(() -> ImpactRow.first(table.rows())).map(ImpactRow::key).orElse(""));
        }
        explain(table.selected().orElse(null));
        reportsTab.setText("Meldungen (" + worldCase.reports().size() + ")");
        reports.show(worldCase.id(), worldCase.reports(), next.now(), zone);
    }

    private void date(State shown) {
        boolean known = !shown.dates().isEmpty();
        nextDate.setVisible(known);
        nextDate.setManaged(known);
        if (!known) return;
        CaseDates.Ahead date = shown.dates().get(0);
        nextDate.getStyleClass().remove("bare");
        if (!date.dayKnown()) nextDate.getStyleClass().add("bare");
        nextDate.setText("Nächster Termin " + date.line(today(shown)));
        String later = shown.dates().stream().skip(1).limit(LATER_DATES).map(other -> "\n" + other.line(today(shown))).collect(Collectors.joining());
        nextDateTip.setText(date.meaning() + "\nQuelle: " + date.publisher() + (later.isEmpty() ? "" : "\n\nDanach:" + later)
                + (date.dayKnown() ? "\n\nEin Klick öffnet den Ereigniskalender." : ""));
    }

    private LocalDate today(State shown) {
        return LocalDate.ofInstant(shown.now(), zone);
    }

    /** Shows why the event reaches the chosen line; for a group, and while none is chosen, what the event itself is about. */
    private void explain(ImpactRow row) {
        if (state == null) return;
        ImpactRow subject = row == null || row.effect() == null ? null : row;
        Company share = subject == null || subject.company() == null ? null : subject.company().company();
        List<CaseReasons.Step> steps = new ArrayList<>(CaseReasons.of(state.impact(), subject, state.reaction(), companies, zone, this::words));
        CaseReasons.Step ahead = CaseReasons.dates(state.dates(), today(state));
        if (ahead != null) steps.add(ahead);
        reasons.show(new ReasonPane.Subject(state.impact().worldCase().id() + "|" + (subject == null ? "" : subject.key()),
                subject == null ? "Worum es geht" : subject.name(), subject == null ? null : subject.effect(),
                subject == null ? null : subject.certainty(), share, subject == null ? "" : subject.priced(),
                subject == null || subject.move() == null ? "" : subject.move().verdict().meaning(subject.effect()), List.copyOf(steps)));
        if (share != null) actions.looked(share);
    }

    /** A headline among the reasons is on the screen, so its German version is asked for. */
    private String words(String headline) {
        german.wish(List.of(headline));
        return german.shown(headline);
    }

    private void countries(List<CaseImpact.CountryStep> steps) {
        List<Node> chips = new ArrayList<>(choices);
        for (CaseImpact.CountryStep step : steps.subList(0, Math.min(MOST_COUNTRIES, steps.size()))) {
            Button chip = new Button(step.name());
            chip.getStyleClass().add("country-chip");
            if (step.acting()) chip.getStyleClass().add("acting");
            chip.setFocusTraversable(false);
            chip.setMinWidth(USE_PREF_SIZE);
            chip.setTooltip(tip(step.name() + ": " + String.join(" ", step.reasons().stream().map(CaseImpact.Reason::text).toList())));
            AdvisorMay.press(chip).setOnAction(event -> actions.country(step.code()));
            chips.add(chip);
        }
        if (steps.size() > MOST_COUNTRIES) {
            List<CaseImpact.CountryStep> rest = steps.subList(MOST_COUNTRIES, steps.size());
            Label more = new Label("+" + rest.size());
            more.getStyleClass().add("case-line");
            more.setTooltip(tip(String.join(", ", rest.stream().map(CaseImpact.CountryStep::name).toList())));
            chips.add(more);
        }
        controls.getChildren().setAll(chips);
    }
}
