package demo.ui.fx.research.insight;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.adapter.warehouse.H2Warehouse;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundTask;
import com.aresstack.aitrader.application.insight.AnalysisCatalog;
import com.aresstack.aitrader.application.insight.Criterion;
import com.aresstack.aitrader.application.insight.HypothesisPage;
import com.aresstack.aitrader.application.insight.HypothesisWords;
import com.aresstack.aitrader.application.insight.InMemoryInsightStore;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Threshold;
import demo.ui.fx.DemoMode;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.ResearchSetup;
import javafx.application.Platform;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * Entry point of the feature "Investmentanalyse" (issue 50): hypotheses, the catalogue of analysis methods, the
 * stored and versioned reports and the data stock behind them. The application calls {@link #install} once at
 * start. The service is provided as {@link Insights}, so the window, the desk's tools and later a schedule use
 * the same one.
 */
public final class InsightFeature {
    private static final String FOLDER = "insight";
    /** Tokens for the assessment with its counter-scenarios. */
    private static final int CONCLUSION = 2500;
    /** The database as it is being opened since the program started; null when nobody began before {@link #install}. */
    private static volatile Opening opening;

    private record Opening(Path folder, CompletableFuture<H2Warehouse> warehouse) {
    }

    private InsightFeature() {
    }

    /**
     * Begins to open the database, which takes longer than anything else a feature does at the start.
     *
     * @param research the folder of the research features, as in {@link ResearchSetup#folder}
     */
    public static void prepare(Path research, Executor worker) {
        Path folder = research.resolve(FOLDER);
        opening = new Opening(folder, CompletableFuture.supplyAsync(() -> H2Warehouse.open(folder), worker));
    }

    /** The database that is already being opened, else a new one; a failure comes out as if it had happened here. */
    private static H2Warehouse warehouse(Path folder) {
        Opening begun = opening;
        opening = null;
        if (begun == null || !begun.folder().equals(folder)) return H2Warehouse.open(folder);
        try {
            return begun.warehouse().join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) throw cause;
            if (failure.getCause() instanceof Error cause) throw cause;
            throw failure;
        }
    }

    public static void install(ResearchSetup setup) {
        InMemoryInsightStore passing = null;
        H2Warehouse warehouse = null;
        String note = "";
        try {
            warehouse = warehouse(setup.folder(FOLDER));
            // Closed with the other research services when the application ends.
            setup.services().provide(H2Warehouse.class, warehouse);
        } catch (RuntimeException | LinkageError failure) {
            passing = new InMemoryInsightStore();
            note = "Der Analysespeicher ist nicht geöffnet; Berichte gehen beim Beenden verloren. " + failure.getMessage();
        }
        InsightModel model = new InsightModel() {
            /** Only when the user asks for an assessment, so it is counted and never stopped. */
            private BackgroundTask task(String brief, String material) {
                return BackgroundTask.of(PanelKind.INSIGHT.label(), brief, material).answer(CONCLUSION).withThoroughModel().wishedByUser();
            }

            private BackgroundModel background() {
                return setup.services().find(BackgroundModel.class).orElseThrow(() -> new IllegalStateException("Die KI im Hintergrund ist nicht gestartet."));
            }

            @Override public boolean available() {
                return Staff.modelChosen();
            }

            @Override public Price price(String brief, String material) {
                BackgroundModel.Quote quote = background().quote(task(brief, material));
                return new Price(quote.words(), quote.obstacle());
            }

            @Override public String conclude(String brief, String material) {
                return background().ask(task(brief, material)).text();
            }
        };
        Insights insights = warehouse != null
                ? new Insights(AnalysisCatalog.standard(), warehouse, warehouse, warehouse, warehouse,
                new DeskEvidence(setup.context(), setup.services()), model, setup.environment().clock(), note)
                : new Insights(AnalysisCatalog.standard(), passing, passing, passing, passing,
                new DeskEvidence(setup.context(), setup.services()), model, setup.environment().clock(), note);
        setup.services().provide(Insights.class, insights);
        if (DemoMode.active()) seed(insights, setup.environment().clock().instant());
        WindowMemory memory = new WindowMemory(new VersionedJsonFile(setup.folder(FOLDER).resolve("window.json"), 1, "1.0.0", null), setup.environment().worker());
        // Closed with the other research services, which stops its timer.
        InsightUpkeep upkeep = new InsightUpkeep(insights, setup.folder(FOLDER).resolve("upkeep.txt"),
                (page, criterion) -> setup.services().find(Notifications.class).ifPresent(notifications -> notifications.tell(refuted(page, criterion, insights.now(), () -> show(page.hypothesis(), memory)))));
        setup.services().provide(InsightUpkeep.class, upkeep);
        setup.views().panel(PanelKind.INSIGHT, (state, context, workspace) -> new AnalysisPanel(context,
                () -> workspace.state().panels().stream().map(PanelState::panelId).collect(Collectors.toSet()), () -> new HypothesesArea(insights, context, upkeep, memory), memory));
    }

    /** What the user has said would refute a hypothesis has happened. */
    static Notice refuted(HypothesisPage page, Criterion criterion, Instant now, Runnable open) {
        String title = "„" + page.hypothesis().title() + "“";
        return new Notice("hypothesis-" + page.hypothesis().id(), Notice.Kind.NEWS, "Spricht gegen " + title,
                HypothesisWords.wording(criterion) + ": " + HypothesisWords.state(criterion, HypothesisWords.today(now)) + ".", null, now, open)
                .saying("Bei deiner Hypothese " + title + " ist eingetreten, was dagegen spricht.");
    }

    private static void show(Hypothesis hypothesis, WindowMemory memory) {
        Platform.runLater(() -> memory.want(hypothesis.id()));
        Thread.ofVirtual().name("Hypothese zeigen").start(() -> Stagehand.get().open(PanelKind.INSIGHT.label(), ""));
    }

    /**
     * The demo starts with one invented hypothesis about two invented companies, so the window has something to
     * run without anybody typing first. It is saved once, into the demo's own data directory.
     */
    private static void seed(Insights insights, Instant now) {
        try {
            if (!insights.hypotheses().isEmpty()) return;
            List<Hypothesis.Security> securities = DemoCompanies.all().stream()
                    .filter(company -> company.branch().equals("Halbleiter") || company.branch().equals("Software")).limit(2)
                    .map(company -> new Hypothesis.Security(company.isin(), company.instrument().id(), company.instrument().name())).toList();
            // Worded three months back, so the review has a stretch of prices to measure.
            Threshold rising = new Threshold(securities.getFirst(), Threshold.Measure.CHANGE, true, BigDecimal.TEN);
            insights.save(new Hypothesis("", 0, "Zölle belasten Technologiewerte",
                    "Erfundenes Beispiel: Neue Zölle zwischen den USA und China verteuern Vorprodukte, und die Hersteller können das nicht ganz an ihre Kunden weitergeben.",
                    Hypothesis.Direction.FALLING, List.of("US", "CN"), List.of("Technologie"), securities, "6 Monate",
                    List.of(rising.wording(), "Die Zölle werden ausgesetzt"), Hypothesis.State.OPEN, Hypothesis.Origin.MANUAL, now.minus(Duration.ofDays(90))));
        } catch (RuntimeException failure) {
            // The demo works without its example; the window then starts empty.
        }
    }
}
