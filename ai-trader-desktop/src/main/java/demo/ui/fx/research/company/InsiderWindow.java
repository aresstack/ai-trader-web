package demo.ui.fx.research.company;

import com.aresstack.aitrader.adapter.finviz.insider.FinvizInsiderTable;
import com.aresstack.aitrader.adapter.finviz.news.FinvizNews;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.insider.InsiderChoice;
import com.aresstack.aitrader.application.insider.InsiderColumn;
import com.aresstack.aitrader.application.insider.InsiderList;
import com.aresstack.aitrader.application.insider.InsiderPeriod;
import com.aresstack.aitrader.application.insider.InsiderRow;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.insider.InsiderWords;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.research.briefing.BriefingDesk;
import demo.ui.fx.research.briefing.BriefingWatch;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * "Insidergeschäfte": whether the people who run a company, or own a large part of it, buy or sell its shares. One
 * sentence says it for the period the user looks at. Below it stands a row for each deal and behind each row, in plain
 * words, what the report says. Whatever belongs to the pay, to options and to taxes stays out until it is asked for.
 */
public final class InsiderWindow implements WorkspacePanel {
    private static final Set<BriefingFacts.Part<?>> PARTS = Set.of(BriefingFacts.INSIDERS, BriefingFacts.PRICES);
    /** The first answers take less than this; a turning wheel for that time would only flicker. */
    private static final Duration PATIENCE = Duration.millis(350);
    /** The source hands out reports of one year. */
    private static final int YEAR = 365;
    /** Where German companies' reports are found; read by people, not by this program. */
    private static final String BAFIN = "https://www.bafin.de/ref/19590874";

    private final class Look implements FoldList.Look<InsiderRow> {
        @Override public Object key(InsiderRow row) {
            return row.deal().id();
        }

        @Override public Region line(InsiderRow row) {
            return new InsiderLine(plan, () -> head.order().column(), row, today());
        }

        @Override public void fill(Region line, InsiderRow row) {
            ((InsiderLine) line).show(row, today());
        }

        @Override public Region details(InsiderRow row) {
            InsiderDetails details = new InsiderDetails(other -> list.open(key(other)));
            refill(details, row);
            return details;
        }

        @Override public void refill(Region details, InsiderRow row) {
            ((InsiderDetails) details).show(row, others(row), list.items(), today());
        }

        @Override public void fit(double width, List<Region> lines) {
            head.fit(width, lines);
        }
    }

    private final BriefingDesk desk;
    private final InsiderSettings settings;
    private final InsiderWork work;
    private final BriefingWatch<InsiderAnswers> watch;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.INSIDER_TRADES.label());
    private final ColumnPlan plan = InsiderLine.columns();
    private final SortHead<InsiderRow, InsiderColumn> head;
    private final FoldList<InsiderRow> list = new FoldList<>(new Look());
    private final Label said = Bits.wrapped("", "headline-strong");
    private final ChoiceMenu<InsiderPeriod> period = new ChoiceMenu<>("Zeitraum");
    private final ChoiceMenu<InsiderChoice> choice = new ChoiceMenu<>("Welche Meldungen");
    private final Label rest = Bits.wrapped("", "second");
    private final Button all = way(InsiderChoice.ALL.label() + " ansehen"), wider = way("");
    private final FlowPane ways = new FlowPane(14, 0, all, wider);
    private final VBox more = new VBox(rest, ways);
    private final BorderPane content = new BorderPane();
    private final EmptyState gap = new EmptyState(Icons.ANALYST, "");
    private final StackPane stage = new StackPane();
    private final SourceLine foot;
    private final BorderPane root = new BorderPane();
    private final PauseTransition waiting = new PauseTransition(PATIENCE);
    private final Presentable presentation = new InsiderPresentation(this);

    private Selection selection;
    private InsiderAnswers answers;
    private InsiderList shown;
    /** What is being read right now, for the last line; empty when nothing is. */
    private String reading = "";
    /** Why something the user wanted did not work, until he does something else. */
    private String trouble = "";
    /** The reports go back to this day, or as far as there are any. */
    private LocalDate reached;
    /** Counts the securities shown, so that nothing of the one before arrives late. */
    private volatile long page;
    private volatile boolean closed;

    public InsiderWindow(BriefingDesk desk, PanelState state, InsiderSettings settings) {
        this.desk = desk;
        this.settings = settings;
        work = new InsiderWork(() -> desk.context().research().find(InsiderTrades.class));
        head = new SortHead<>(plan, InsiderLine.WIDE, List.of(InsiderColumn.values()), settings.view().order(), order -> look(settings.view().order(order)));
        watch = new BriefingWatch<>(desk, PARTS, work::of, this::answered);
        foot = new SourceLine(desk.clock());
        said.setId("insider-summary");
        list.setId("insider-deals");
        head.menu().setId("insider-sorting");
        period.setId("insider-period");
        for (InsiderPeriod each : InsiderPeriod.values()) period.add(each, each.label());
        period.setOnChosen(chosen -> look(settings.view().period(chosen)));
        choice.setId("insider-choice");
        for (InsiderChoice each : InsiderChoice.values()) choice.add(each, each.label());
        choice.setOnChosen(chosen -> look(settings.view().choice(chosen)));
        rest.setId("insider-rest");
        all.setId("insider-all");
        all.setOnAction(event -> look(settings.view().choice(InsiderChoice.ALL)));
        wider.setId("insider-wider");
        wider.setOnAction(event -> wider().ifPresent(longer -> look(settings.view().period(longer))));
        more.getStyleClass().add("list-more");
        // The order leaves first: it is in the menu of the window as well.
        FitRow choices = new FitRow(6);
        choices.setAlignment(Pos.CENTER_LEFT);
        choices.getChildren().addAll(period, choice, choices.givesWay(head.menu(), 6));
        VBox top = new VBox(8, said, choices);
        top.getStyleClass().add("tab-top");
        content.setTop(new VBox(top, head.names()));
        content.setCenter(TabContent.sheet(new VBox(list, more)));
        content.setMinSize(0, 0);
        stage.setMinSize(0, 0);
        root.getStyleClass().addAll("briefing", "company");
        root.setId("insiders-" + state.panelId());
        root.setMinSize(0, 0);
        root.setTop(AccessHint.of(SourceCatalog.SEC.id(), "Die US-Börsenaufsicht nennt Insidergeschäfte nur, wenn sie deinen Namen kennt.").then(this::refresh));
        root.setCenter(stage);
        root.setBottom(foot);
        root.setOnContextMenuRequested(this::offer);
        waiting.setOnFinished(done -> {
            if (answers == null && selection != null) put(gap.loading("Wird geladen …").action(null, null));
        });
        paint();
    }

    /** Leads on to more of the same, and looks like a way and not like a tool. */
    private static Button way(String text) {
        Button way = new Button(text);
        way.getStyleClass().add("link-button");
        return AdvisorMay.press(way);
    }

    private LocalDate today() {
        return answers == null ? LocalDate.now(desk.clock()) : answers.deals().today();
    }

    // ── The security ──────────────────────────────────────────

    @Override public void selectionChanged(Selection next) {
        selection = next;
        if (watch.follow(next)) {
            page++;
            answers = null;
            shown = null;
            reached = null;
            reading = "";
            trouble = "";
            list.show(List.of());
            stage.getChildren().clear();
            waiting.playFromStart();
        }
        paint();
    }

    private void answered(InsiderAnswers next) {
        if (closed) return;
        answers = next;
        waiting.stop();
        paint();
        reachBack();
    }

    /** Another period, another choice of reports or another order, kept for the next time. */
    private void look(InsiderSettings.View next) {
        trouble = "";
        settings.view(next);
        paint();
        reachBack();
    }

    // ── What is shown ─────────────────────────────────────────

    private void paint() {
        if (closed) return;
        InsiderSettings.View view = settings.view();
        period.setWanted(view.period());
        choice.setWanted(view.choice());
        if (answers == null) {
            foot.show(TabContent.Origin.NONE, "");
            return;
        }
        if (answers.rows().isEmpty()) {
            shown = null;
            explain();
            return;
        }
        LocalDate today = today();
        shown = InsiderList.of(answers.rows(), view.period(), view.choice(), head.order(), today);
        said.setText(BriefingText.unbroken(answers.deals().tally(view.period().from(today), view.period().span()).text() + "."));
        list.show(shown.shown());
        head.show(!shown.shown().isEmpty());
        rest.setText(shown.restText());
        Bits.show(rest, !shown.rest().isEmpty());
        Bits.show(all, !shown.rest().isEmpty());
        // Only where nothing is left to read; otherwise the choice above is enough.
        Optional<InsiderPeriod> longer = shown.shown().isEmpty() ? wider() : Optional.empty();
        wider.setText(longer.map(next -> next.label() + " ansehen").orElse(""));
        Bits.show(wider, longer.isPresent());
        Bits.show(more, all.isManaged() || wider.isManaged());
        put(content);
        foot();
    }

    /** Where to look when there is nothing in this period: where something is known, or as far back as the source goes. */
    private Optional<InsiderPeriod> wider() {
        if (shown == null) return Optional.empty();
        return shown.wider().or(() -> settings.view().period().compareTo(InsiderPeriod.YEAR) < 0 ? Optional.of(InsiderPeriod.YEAR) : Optional.empty());
    }

    private void put(Node node) {
        if (stage.getChildren().size() != 1 || stage.getChildren().getFirst() != node) stage.getChildren().setAll(node);
    }

    private void foot() {
        InsiderTrades.Result result = answers.result();
        NewsSourceState state = result.state();
        boolean guessed = result.symbol().known() && !result.symbol().certain();
        foot.show(new TabContent.Origin(state.asOf(), result.source() + (guessed ? " · Kürzel " + result.symbol().symbol() + " geraten" : ""), ""), trouble.isEmpty() ? reading : trouble);
        foot.explain(guessed ? "Die Firma wurde nur über ihren Namen gefunden. Stimmt das Kürzel nicht, ändere es im Menü dieses Fensters."
                : state.status() == NewsSourceState.Status.STALE ? "Neuere Meldungen sind gerade nicht zu bekommen.\n" + state.message() : "");
    }

    /** Why there is nothing, and what helps. */
    private void explain() {
        BriefingFacts.Fact<?> fact = answers.briefing().facts().fact(BriefingFacts.INSIDERS);
        SymbolMatch symbol = answers.result().symbol();
        String none = switch (answers.briefing().subject().form()) {
            case INDEX -> "Ein Index hat keine Insider. Die gibt es bei den Aktien darin.";
            case FUND -> "Ein Fonds hat keine Insider. Die gibt es bei den Aktien darin.";
            case OTHER -> "Insidergeschäfte gibt es nur bei Aktien.";
            case STOCK, DERIVATIVE -> answers.company() == null ? "Insidergeschäfte gibt es nur bei Aktien." : "";
        };
        gap.action(null, null);
        if (!none.isEmpty()) {
            gap.show(Icons.ANALYST, none);
        } else if (fact.loading() || !reading.isEmpty()) {
            gap.loading("Meldungen werden geladen …");
        } else if (!symbol.known()) {
            String isin = answers.company().isin().strip().toUpperCase(Locale.ROOT);
            if (isin.startsWith("DE")) {
                gap.show(Icons.ANALYST, "Deutsche Firmen melden Geschäfte ihrer Insider der BaFin. AiTrader liest nur die US-Börsenaufsicht.").action("BaFin öffnen", () -> MarketIntelUi.browse(BAFIN));
            } else if (isin.startsWith("US") || isin.isEmpty()) {
                gap.show(Icons.ANALYST, "Unter welchem Kürzel wird diese Aktie in den USA gehandelt?").reason(symbol.note()).action("Eintragen", this::askSymbol);
            } else {
                gap.show(Icons.ANALYST, "Diese Firma meldet Geschäfte ihrer Insider in ihrem eigenen Land. AiTrader liest nur die US-Börsenaufsicht.");
            }
        } else if (answers.result().state().ok()) {
            gap.show(Icons.ANALYST, "Im letzten Jahr hat kein Insider dieser Firma etwas gemeldet.");
        } else {
            String reason = fact.problem().isBlank() ? answers.result().state().message() : fact.problem();
            gap.show(Icons.ANALYST, "Die Meldungen sind gerade nicht zu bekommen.").reason(reason).action("Noch einmal", this::refresh);
        }
        put(gap);
        foot.show(TabContent.Origin.NONE, "");
    }

    /** What else is known of the person behind a deal, whatever the list shows. */
    private List<InsiderRow> others(InsiderRow row) {
        if (answers == null) return List.of();
        Set<String> theirs = new HashSet<>();
        answers.deals().others(row.deal()).forEach(deal -> theirs.add(deal.id()));
        return answers.rows().stream().filter(other -> theirs.contains(other.deal().id())).toList();
    }

    // ── Reading ───────────────────────────────────────────────

    private interface Reading {
        void run(InsiderTrades trades, Instrument company, BooleanSupplier wanted);
    }

    /** Reads in the background, and says so in the last line; what is stored stays on screen meanwhile. */
    private void read(String going, Reading what) {
        InsiderTrades trades = desk.context().research().find(InsiderTrades.class).orElse(null);
        Instrument company = answers == null ? null : answers.company();
        if (trades == null || company == null || !reading.isEmpty()) return;
        long of = page;
        reading = going;
        Thread.ofVirtual().name("insider-reports").start(() -> {
            try {
                what.run(trades, company, () -> !closed && page == of);
            } catch (RuntimeException unreadable) {
                // What is stored stays, and the state of the source says why there is nothing new.
            }
            work.anew();
            Platform.runLater(() -> {
                if (closed || page != of) return;
                reading = "";
                watch.reckon();
            });
        });
    }

    /** As long as the period begins before the oldest report, older ones are asked for: they come in portions, the newest first. */
    private void reachBack() {
        if (answers == null || !answers.result().state().ok() || !reading.isEmpty() || answers.briefing().facts().fact(BriefingFacts.INSIDERS).loading()) return;
        LocalDate oldest = today().minusDays(YEAR), wanted = settings.view().period().from(today()), from = wanted.isBefore(oldest) ? oldest : wanted;
        if (reached != null && !from.isBefore(reached)) return;
        reached = from;
        if (answers.result().reaches(from)) return;
        long of = page;
        read("Ältere Meldungen werden geladen …", (trades, company, still) -> trades.loadBackTo(company, from, still, further -> {
            work.anew();
            Platform.runLater(() -> {
                if (!closed && page == of) watch.reckon();
            });
        }));
        paint();
    }

    @Override public void refresh() {
        if (answers == null) return;
        reached = null;
        read("Wird aktualisiert …", (trades, company, still) -> trades.load(company, true));
        paint();
    }

    // ── The menu ──────────────────────────────────────────────

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>(List.of(head.entries()));
        if (answers == null || answers.company() == null) return items;
        SymbolMatch symbol = answers.result().symbol();
        MenuItem assign = new MenuItem(symbol.known() ? "US-Kürzel " + symbol.symbol() + " ändern …" : "US-Kürzel eintragen …");
        assign.setOnAction(event -> askSymbol());
        items.add(assign);
        if (!symbol.known()) return items;
        MenuItem page = new MenuItem("Bei Finviz ansehen");
        page.setOnAction(event -> MarketIntelUi.browse(FinvizNews.COMPANY_PAGE + symbol.symbol()));
        MenuItem paste = new MenuItem("Kopierte Tabelle von Finviz übernehmen");
        paste.setOnAction(event -> paste());
        items.addAll(List.of(page, paste));
        return items;
    }

    private void askSymbol() {
        if (answers == null || answers.company() == null || !MarketIntelUi.askSymbol(root.getScene().getWindow(), answers.company(), answers.result().symbol())) return;
        work.anew();
        refresh();
        watch.reckon();
    }

    /** Takes over the table with the insiders' deals the user has copied from a page of Finviz. */
    private void paste() {
        Clipboard clipboard = Clipboard.getSystemClipboard();
        paste(clipboard.hasHtml() ? clipboard.getHtml() : null, clipboard.hasString() ? clipboard.getString() : null);
    }

    void paste(String html, String text) {
        InsiderTrades trades = desk.context().research().find(InsiderTrades.class).orElse(null);
        if (trades == null || answers == null || !answers.result().symbol().known()) return;
        SymbolMatch symbol = answers.result().symbol();
        try {
            List<InsiderTransaction> own = FinvizInsiderTable.read(html, text, symbol.symbol(), Instant.now()).stream().filter(line -> line.symbol().equalsIgnoreCase(symbol.symbol())).toList();
            if (own.isEmpty()) throw new IllegalArgumentException("Die Tabelle enthält nichts zu " + symbol.symbol() + ".");
            trades.importLines(symbol, FinvizInsiderTable.PROVIDER, own);
            trouble = "";
            work.anew();
            watch.reckon();
        } catch (RuntimeException unreadable) {
            trouble = unreadable.getMessage();
            paint();
        }
    }

    /** A right click offers what can be done with a security anywhere, and an alarm for the next purchase. */
    private void offer(ContextMenuEvent event) {
        if (selection == null) return;
        InstrumentActions.show(desk.context().research(), new InstrumentActions.Target(selection.instrument(), selection.listing(), null, PanelKind.INSIDER_TRADES, root),
                event.getScreenX(), event.getScreenY());
        event.consume();
    }

    // ── For an advisor ────────────────────────────────────────

    /** Everything that can be named here; the rows by who and when. */
    List<TabContent.Mark> marks() {
        if (shown == null) return List.of();
        List<TabContent.Mark> marks = new ArrayList<>(List.of(new TabContent.Mark("Übersicht", said.getText(), () -> Optional.of(TabContent.Mark.spot(said)))));
        if (!shown.shown().isEmpty()) {
            for (InsiderColumn column : InsiderColumn.values()) {
                marks.add(new TabContent.Mark(column.label(), column.meaning(), () -> head.spot(column, list, line -> ((InsiderLine) line).cell(column))));
            }
        }
        Set<String> taken = new HashSet<>();
        for (InsiderRow row : shown.shown()) {
            String name = InsiderWords.person(row.deal().line().person()) + ", " + BriefingText.shortDay(row.deal().day()), id = name;
            for (int number = 2; !taken.add(id); number++) id = name + " (" + number + ")";
            marks.add(TabContent.Mark.row(id, InsiderLine.spoken(row, today()), list, row.deal().id()));
        }
        if (!shown.rest().isEmpty()) marks.add(new TabContent.Mark("Weitere Meldungen", shown.restText(), () -> Optional.of(TabContent.Mark.spot(rest))));
        return marks;
    }

    /** Whether the window is still waiting for its first content. */
    boolean loading() {
        return selection != null && (answers == null || answers.rows().isEmpty() && (answers.briefing().facts().fact(BriefingFacts.INSIDERS).loading() || !reading.isEmpty()));
    }

    // ── Window ────────────────────────────────────────────────

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public Presentable presentable() {
        return presentation;
    }

    @Override public void apply(PanelState state) {
    }

    /** What the window shows, for tests; null until the first answers. */
    InsiderAnswers answers() {
        return answers;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        waiting.stop();
        watch.close();
    }
}
