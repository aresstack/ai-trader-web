package demo.ui.fx.trading;

import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.PastOfSecurity;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanIdeas;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import com.aresstack.aitrader.domain.trading.strategy.TryOut;
import com.aresstack.aitrader.domain.trading.strategy.TryOutFigures;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.InfoSign;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * One strategy at the security in focus, in euro: what it would have brought in the past years, how the money went, and
 * what another stop, another target or another holding time would have changed. A click on one of them applies it. With a
 * warrant every purchase is calculated with a typical one on the share.
 */
final class TryOutPage extends BorderPane implements AutoCloseable {
    /** What is bought. */
    enum Paper { SHARE, WARRANT }

    private static final String STRATEGY = "evaluation.strategy", YEARS = "evaluation.years", PAPER = "evaluation.paper", RULES = "evaluation.rules",
            PURCHASES = "evaluation.purchases", FIGURES = "evaluation.figures";
    private static final String PAPER_MEANS = "Womit gekauft wird";
    private static final String NO_PRICES = "Dazu gibt es keine Tageskurse.";
    private static final int DEFAULT_YEARS = 5;

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Supplier<Instrument> chosen;
    private final TradingDesk desk;
    private final WindowMemory memory;
    private final StrategySettings settings;
    private final Async reading;
    private final Async trying;
    private final Async comparing;
    private final List<Subscription> subscriptions = new ArrayList<>();

    private final ChoiceMenu<String> strategy = new ChoiceMenu<>("Strategie, die hier durchgerechnet wird");
    private final ChoiceMenu<Integer> years = new ChoiceMenu<>("Wie weit die Rechnung zurückreicht");
    private final ChoiceMenu<Paper> paper = new ChoiceMenu<>(PAPER_MEANS);
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Button toPlan = new Button("Handelsplan");
    private final Label sentence = TradingUi.muted("");
    private final BigFigure result = new BigFigure("evaluation-result", "Ergebnis");
    private final BigFigure hold = new BigFigure("evaluation-hold", StrategyDetail.HOLD_NAME);
    private final BigFigure won = new BigFigure("evaluation-won", "Käufe mit Gewinn");
    private final Label judgement = new Label();
    private final Label summary = new Label();
    private final MoneyChart chart = new MoneyChart("evaluation-money");
    private final SellRuleGrid grid = new SellRuleGrid(this::change);
    private final Hyperlink reset = new Hyperlink("Zurücksetzen");
    private final TryOutPurchases purchases = new TryOutPurchases();
    private final TryOutDetails details = new TryOutDetails();
    private final TitledPane purchasesFold = new TitledPane("Käufe", purchases);
    private final TitledPane detailsFold = new TitledPane("Mehr Zahlen", details);
    private final EmptyState empty = new EmptyState(Icons.LINE_CHART, "");
    private final ScrollPane content;

    private Instrument instrument;
    private Listing listing;
    private PastOfSecurity past;
    private TryOut shown;
    private SellRules rules;
    /** Why there is nothing to see, in the words of what went wrong; empty while nothing did. */
    private String trouble = "";
    private boolean closed;

    private record Loaded(PastOfSecurity past, String strategy, TryOut tryOut) {
    }

    /** @param chosen what the user has chosen in the window: the share that is looked at, or a warrant on it; {@code null} for nothing */
    TryOutPage(DesktopContext context, FxWorkspace workspace, Supplier<Instrument> chosen) {
        this.context = context;
        this.workspace = workspace;
        this.chosen = chosen;
        desk = context.trading();
        TradingWorkbench workbench = TradingWorkbench.of(context);
        memory = workbench.windows();
        settings = workbench.strategySettings();
        reading = new Async(context.worker());
        trying = new Async(context.worker());
        comparing = new Async(context.worker());
        rules = memory.read(RULES, SellRules.class).orElse(SellRules.OWN);
        setId("evaluation-strategy");
        getStyleClass().add("try-out");
        setTop(toolbar());
        content = TradingUi.scroll(body());
        content.setFitToHeight(true);
        empty.setId("evaluation-empty");
        setCenter(new StackPane(content, empty));
        chart.setLoading(busy::isVisible);

        context.research().find(TraderProfiles.class).ifPresent(profiles -> subscriptions.add(profiles.onChange(profile -> Platform.runLater(() -> {
            if (memory.read(PAPER, Paper.class).isEmpty()) paper.setWanted(usualPaper());
            read();
        }))));
        subscriptions.add(settings.onChange(this::calculate)::run);
        // Strategies on patterns look for them like the chart does, so its strictness changes what they find.
        subscriptions.add(PatternRules.observe(() -> Platform.runLater(this::calculate))::run);
        subscriptions.add(Offline.follow(context.connection(), this::login));
        fill();
    }

    private Toolbar toolbar() {
        strategy.setId("evaluation-strategy-choice");
        strategy.setLongest(40);
        strategy.entries(strategies(null));
        strategy.setOnChosen(picked -> {
            memory.keep(STRATEGY, picked);
            calculate();
        });
        years.setId("evaluation-years");
        years.add(1, "1 Jahr").add(3, "3 Jahre").add(5, "5 Jahre").add(10, "10 Jahre");
        years.setWanted(memory.read(YEARS, Integer.class).orElse(DEFAULT_YEARS));
        years.setOnChosen(picked -> {
            memory.keep(YEARS, picked);
            read();
        });
        paper.setId("evaluation-paper");
        paper.add(Paper.SHARE, "Aktie").add(Paper.WARRANT, "Typischer Optionsschein");
        paper.setWanted(memory.read(PAPER, Paper.class).orElseGet(this::usualPaper));
        paper.setOnChosen(picked -> {
            memory.keep(PAPER, picked);
            calculate();
        });
        busy.setId("evaluation-busy");
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        busy.setMinSize(14, 14);
        busy.setVisible(false);
        toPlan.setId("evaluation-to-plan");
        toPlan.getStyleClass().add("primary");
        toPlan.setMinWidth(Region.USE_PREF_SIZE);
        toPlan.setTooltip(PlanPriceField.tip("Öffnet den Handelsplan mit dieser Strategie und dem Stopp, dem Ziel und der Haltedauer von hier."));
        toPlan.setOnAction(action -> takeIntoPlan());
        Toolbar bar = new Toolbar(strategy, years, paper, busy);
        bar.spacer();
        bar.getChildren().addAll(toPlan, TradingUi.modeBadge(desk.mode()));
        return bar;
    }

    private VBox body() {
        sentence.setId("evaluation-sentence");
        sentence.setMinHeight(Region.USE_PREF_SIZE);
        FlowPane figures = new FlowPane(28, 4, result, hold, won);
        figures.setId("evaluation-figures");
        judgement.setId("evaluation-judgement");
        judgement.getStyleClass().add("strategy-judgement");
        judgement.setMinWidth(0);
        summary.setId("evaluation-summary");
        summary.setWrapText(true);
        summary.setMinHeight(Region.USE_PREF_SIZE);
        chart.setMinHeight(150);
        VBox.setVgrow(chart, Priority.ALWAYS);
        Label heading = new Label("Anders verkaufen");
        heading.getStyleClass().add("try-out-heading");
        heading.setMinWidth(Region.USE_PREF_SIZE);
        InfoSign about = new InfoSign("Jede Zahl sagt, was die Strategie mit genau dieser Änderung gebracht hätte. Ein Klick übernimmt sie, danach rechnen die anderen Zeilen damit weiter. "
                + "Was früher am meisten gebracht hätte, muss es künftig nicht: Trau einem Wert eher, wenn auch seine Nachbarn gut dastehen.");
        reset.setId("evaluation-reset");
        reset.getStyleClass().add("quiet-link");
        reset.setTooltip(PlanPriceField.tip("Wieder so verkaufen, wie die Strategie es sagt"));
        reset.setOnAction(action -> {
            reset.setVisited(false);
            use(SellRules.OWN);
        });
        AdvisorMay.press(reset);
        HBox head = new HBox(6, heading, about, reset);
        head.setAlignment(Pos.CENTER_LEFT);
        chart.setOnPicked(purchases::pick);
        purchases.setOnPicked(chart::pick);
        fold(purchasesFold, "evaluation-purchases-fold", PURCHASES);
        fold(detailsFold, "evaluation-details-fold", FIGURES);
        VBox body = new VBox(6, sentence, figures, judgement, summary, chart, head, grid, purchasesFold, detailsFold);
        body.setPadding(new Insets(8));
        VBox.setMargin(head, new Insets(6, 0, 0, 0));
        return body;
    }

    private void fold(TitledPane fold, String id, String remembered) {
        fold.setId(id);
        fold.getStyleClass().add("quiet-fold");
        fold.setAnimated(false);
        fold.setExpanded(memory.read(remembered, Boolean.class).orElse(false));
        fold.setMinHeight(Region.USE_PREF_SIZE);
        fold.expandedProperty().addListener((observable, before, open) -> memory.keep(remembered, open));
    }

    /** What the user buys most of the time. */
    private Paper usualPaper() {
        return context.research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard).preferred().derivative() ? Paper.WARRANT : Paper.SHARE;
    }

    /** The list of the strategies, each with what it brought as soon as that is known, the best first. */
    private List<ChoiceMenu.Entry<String>> strategies(StrategyReview all) {
        List<StrategyDefinition> buying = desk.strategies().catalog().stream()
                .filter(one -> one.kind() == StrategyDefinition.Kind.ENTRY && !one.id().equals(StrategyIds.S1_EVENT_REBOUND)).toList();
        if (all != null && all.complete()) {
            buying = buying.stream().sorted(Comparator.comparingDouble((StrategyDefinition one) -> all.trial(one.id()).filter(StrategyTrial::checked)
                    .map(trial -> -trial.result()).orElse(Double.MAX_VALUE)).thenComparing(StrategyDefinition::name)).toList();
        }
        return buying.stream().map(one -> new ChoiceMenu.Entry<>(one.id(), one.name(), all == null || !all.complete() ? "" : all.trial(one.id())
                .filter(StrategyTrial::checked).map(trial -> trial.trades().isEmpty() ? "nie gekauft" : euro(trial.result())).orElse(""), one.summary())).toList();
    }

    private String euro(double percent) {
        return MoneyChart.euro(Math.rint(percent * stake() / 100));
    }

    private double stake() {
        return past == null ? 0 : past.stake().amount().doubleValue();
    }

    // ---- reading and calculating ----

    /**
     * @param selected a share or an index, never a product on one
     * @param venue    {@code null} for the one the user prefers
     */
    void showInstrument(Instrument selected, Listing venue) {
        boolean same = Objects.equals(selected, instrument) && (venue == null || venue.equals(listing));
        if (same && instrument != null) return;
        instrument = selected;
        listing = venue;
        past = null;
        shown = null;
        strategy.entries(strategies(null));
        paper.setAvailable(Paper.SHARE, true, of(), "");
        read();
    }

    private void read() {
        trying.invalidate();
        comparing.invalidate();
        if (closed) return;
        if (instrument == null) {
            reading.invalidate();
            busy.setVisible(false);
            fill();
            return;
        }
        Instrument target = instrument;
        Listing venue = listing;
        int back = years.value();
        trouble = "";
        Money stake = context.research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard).stakePerTrade();
        DailyHistory kept = context.research().find(DailyHistory.class).orElse(null);
        Map<String, StrategySpec> specs = settings.changed();
        String wanted = wanted();
        SellRules selling = rules;
        boolean warrant = paper.value() == Paper.WARRANT;
        busy.setVisible(true);
        fill();
        reading.run(() -> {
            Listing at = venue != null ? venue : context.listingPreference().choose(target, desk.data().listings(InstrumentRef.of(target))).orElse(null);
            PastOfSecurity read = PastOfSecurity.read(desk, target, at, back, stake, kept);
            String first = wanted.isEmpty() ? best(read.check(desk, Optional.empty(), specs, SellRules.OWN, false)) : wanted;
            return new Loaded(read, first, read.tryOut(desk, Optional.empty(), specs, first, selling, warrant));
        }, this::show, this::failed);
    }

    /** What could not be read while nobody was logged in is read as soon as somebody is; a result stays until the new one is there. */
    private void login() {
        if (instrument != null && !Offline.is(context.connection())) read();
        else if (shown == null || !shown.complete()) fill();
    }

    /** The strategy the user looked at here last, or else the one chosen in "Strategien"; empty for none of them. */
    private String wanted() {
        List<String> known = strategies(null).stream().map(ChoiceMenu.Entry::value).toList();
        for (String last : List.of(memory.text(STRATEGY, ""), memory.text("strategies.picked.BUY", ""))) if (known.contains(last)) return last;
        return "";
    }

    /** What one looks at first: the best that has proven itself with the share, else the best with enough purchases to judge by. */
    private static String best(StrategyReview all) {
        Comparator<StrategyTrial> order = Comparator.comparing((StrategyTrial trial) -> !all.proven(trial)).thenComparing(trial -> !trial.enough())
                .thenComparingDouble(trial -> -trial.result());
        return all.trials().stream().filter(trial -> !trial.strategy().id().equals(StrategyIds.S1_EVENT_REBOUND)).min(order).orElseThrow().strategy().id();
    }

    private void show(Loaded loaded) {
        past = loaded.past();
        listing = past.listing();
        strategy.setWanted(loaded.strategy());
        show(loaded.tryOut());
        compare();
    }

    private void show(TryOut tryOut) {
        busy.setVisible(false);
        trouble = "";
        shown = tryOut;
        fill();
    }

    private void failed(Throwable failure) {
        busy.setVisible(false);
        trouble = failure.getMessage() == null ? "Die Rechnung hat nicht geklappt." : failure.getMessage();
        if (shown == null || !shown.complete()) fill();
    }

    private void change(SellRules.Limit limit, double value) {
        if (rules.value(limit) != value) use(rules.with(limit, value));
    }

    private void use(SellRules next) {
        rules = next;
        memory.keep(RULES, next);
        calculate();
    }

    /** The prices are the same, something else is not. */
    private void calculate() {
        if (closed || past == null) return;
        PastOfSecurity known = past;
        Map<String, StrategySpec> specs = settings.changed();
        String wanted = strategy.value();
        SellRules selling = rules;
        boolean warrant = paper.value() == Paper.WARRANT;
        busy.setVisible(true);
        // What was clicked is marked at once, its result follows.
        grid.show(rules, shown, stake());
        trying.run(() -> known.tryOut(desk, Optional.empty(), specs, wanted, selling, warrant), tryOut -> {
            show(tryOut);
            compare();
        }, this::failed);
    }

    /** What the others would have brought under the same rules, for the list to choose from. */
    private void compare() {
        PastOfSecurity known = past;
        Map<String, StrategySpec> specs = settings.changed();
        SellRules selling = rules;
        boolean warrant = paper.value() == Paper.WARRANT;
        comparing.run(() -> known.check(desk, Optional.empty(), specs, selling, warrant), all -> strategy.entries(strategies(all)), failure -> { });
    }

    /** Another window wants this strategy looked at, with these rules; {@code null} for whatever is set here. */
    void wish(TradingWorkbench.TryOutRequest request) {
        if (request.strategy() != null) memory.keep(STRATEGY, request.strategy());
        if (request.rules() != null) {
            rules = request.rules();
            memory.keep(RULES, rules);
        }
        if (request.warrant() != null) {
            paper.setWanted(request.warrant() ? Paper.WARRANT : Paper.SHARE);
            memory.keep(PAPER, paper.wanted());
        }
        if (request.strategy() != null) strategy.setWanted(request.strategy());
        boolean longer = request.years() != null && !request.years().equals(years.value());
        if (longer) {
            years.setWanted(request.years());
            memory.keep(YEARS, request.years());
        }
        if (past == null || longer) read();
        else calculate();
    }

    // ---- what is on screen ----

    private void fill() {
        boolean complete = shown != null && shown.complete();
        content.setVisible(complete);
        empty.setVisible(!complete);
        toPlan.setDisable(instrument == null);
        if (!complete) {
            missing();
            return;
        }
        ZoneId zone = past.calendar() == null ? ZoneId.systemDefault() : past.calendar().zone();
        StrategyTrial trial = shown.trial().orElseThrow();
        StrategyReview review = shown.review();
        TryOutFigures figures = TryOutFigures.of(shown, stake());
        boolean warrant = shown.warrant();
        sentence.setText(Ui.unitsKept(trial.strategy().summary() + " " + trial.sellRule()));
        paper.setTooltip(PlanPriceField.tip(PAPER_MEANS + (warrant ? "\n" + warrantMeans(shown) : "")));
        String stake = TradingText.wholeEuro(past.stake()), period = StrategyWords.period(review);
        result.show(MoneyChart.euro(Math.rint(figures.result())), (warrant ? "Was alle Käufe mit jedes Mal " + stake + " zusammen gebracht hätten, nach Kosten. " + warrantMeans(shown)
                : "Was aus " + stake + " geworden wäre, wenn jedes Mal alles wieder eingesetzt wird, nach Kosten: " + TradingText.signedPercent(trial.result()) + ". ")
                + "\n" + shown.costs().basis(), figures.result());
        result.meaning("mit " + (warrant ? "je " : "") + stake + " in " + period);
        hold.meaning(warrant ? of() + " einfach halten" : StrategyDetail.HOLD_NAME);
        hold.show(MoneyChart.euro(Math.rint(figures.held())), "Für " + stake + " am ersten Tag " + (instrument.isIndex() ? "den Index" : "die Aktie") + " gekauft und behalten, nach Kosten: " + TradingText.signedPercent(review.hold())
                + ". Dividenden sind nirgends dabei.", figures.held());
        won.show(StrategyWords.won(trial), "Beendete Käufe, die nach Kosten im Plus lagen.");
        judgement.setText(StrategyWords.judgement(shown, instrument.isIndex()));
        judgement.setTooltip(PlanPriceField.tip(StrategyWords.provenMeans(review) + (warrant ? "\nDarüber entscheidet " + (instrument.isIndex() ? "der Index" : "die Aktie")
                + " selbst: Ein Schein vervielfacht nur, was " + (instrument.isIndex() ? "er" : "sie") + " macht." : "")));
        summary.setText(Ui.unitsKept(StrategyWords.inMoney(trial, figures)));
        LocalDate last = shown.days().getLast();
        List<MoneyChart.Held> held = figures.purchases().stream().map(purchase -> held(purchase, zone, last)).toList();
        chart.show(shown.days(), euros(shown.money()), euros(shown.held()), held);
        grid.show(rules, shown, stake());
        reset.setVisible(!rules.equals(SellRules.OWN));
        purchases.show(figures.purchases(), zone, warrant ? of() : "");
        purchasesFold.setText("Käufe (" + figures.purchases().size() + ")");
        details.show(shown, figures);
    }

    /** Says why there is no result, and offers what helps. */
    private void missing() {
        empty.reason("").action(null, null);
        if (instrument == null) empty.show(Icons.LINE_CHART, "Wähle eine Aktie, dann steht hier, was eine Strategie mit ihr gebracht hätte.");
        else if (busy.isVisible()) empty.loading("Kurse werden geladen …");
        else if (Offline.is(context.connection()) && (past == null || past.daily().isEmpty())) Offline.show(empty, context.connection(), "Tageskurse");
        else if (!trouble.isEmpty()) empty.show(Icons.LINE_CHART, trouble);
        else empty.show(Icons.LINE_CHART, shown == null ? NO_PRICES : shown.trial().map(StrategyTrial::note).filter(note -> !note.isBlank()).orElse(NO_PRICES));
    }

    /** What is behind a warrant, in one word. */
    private String of() {
        return instrument != null && instrument.isIndex() ? "Index" : "Aktie";
    }

    private double[] euros(List<Double> percents) {
        return percents.stream().mapToDouble(percent -> percent * stake() / 100).toArray();
    }

    private static MoneyChart.Held held(TryOutFigures.Purchase purchase, ZoneId zone, LocalDate last) {
        ReviewTrade trade = purchase.trade();
        LocalDate from = LocalDate.ofInstant(trade.boughtAt(), zone), to = trade.open() ? last : LocalDate.ofInstant(trade.soldAt(), zone);
        return new MoneyChart.Held(from, to, "Gekauft " + StrategyWords.longDay(trade.boughtAt(), zone) + (trade.open() ? ", läuft noch: " : ", verkauft " + StrategyWords.longDay(trade.soldAt(), zone) + ": ")
                + MoneyChart.euro(Math.rint(purchase.result())));
    }

    /** What stands in for the warrant nobody knows the old prices of. */
    private static String warrantMeans(TryOut tryOut) {
        return "Gerechnet mit einem typischen Call: Basispreis beim Kauf nahe am Kurs, Laufzeit " + Math.round(tryOut.warrantTerm() / 30.4)
                + " Monate, 1,5 % Spanne. Alte Kurse echter Scheine gibt es nicht, deshalb kommen seine Preise aus einem Rechenmodell.";
    }

    Presentable presentation() {
        return chart.presentation();
    }

    // ---- into the plan ----

    private void takeIntoPlan() {
        if (instrument == null) return;
        TradingWorkbench.PlanRequest about = TradingActions.about(context, instrument, listing, chosen.get());
        Optional<StrategyTrial> trial = shown == null ? Optional.empty() : shown.trial().filter(StrategyTrial::checked);
        TradingActions.plan(context, workspace, trial.isEmpty() || past == null ? about : about.with(PlanIdeas.strategy(trial.get(), past.daily().closedCandles(), desk.strategies(), rules)));
    }

    /** Calculate now, e.g. in a test. */
    TryOut shown() {
        return shown;
    }

    SellRules rules() {
        return rules;
    }

    @Override public void close() {
        closed = true;
        subscriptions.forEach(Subscription::close);
        reading.close();
        trying.close();
        comparing.close();
    }
}
