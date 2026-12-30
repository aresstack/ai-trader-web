package demo.ui.fx.research.insight;

import com.aresstack.aitrader.adapter.warehouse.H2Warehouse;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundTask;
import com.aresstack.aitrader.application.insight.AnalysisCatalog;
import com.aresstack.aitrader.application.insight.InMemoryInsightStore;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import demo.ui.fx.DemoMode;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.research.ResearchSetup;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Entry point of the feature "Investmentanalyse" (issue 50): hypotheses, the catalogue of analysis methods, the
 * stored and versioned reports and the data stock behind them. The application calls {@link #install} once at
 * start. The service is provided as {@link Insights}, so the window, the desk's tools and later a schedule use
 * the same one.
 */
public final class InsightFeature {
    /** Tokens for the assessment with its counter-scenarios. */
    private static final int CONCLUSION = 2500;

    private InsightFeature() {
    }

    public static void install(ResearchSetup setup) {
        InMemoryInsightStore memory = null;
        H2Warehouse warehouse = null;
        String note = "";
        try {
            warehouse = H2Warehouse.open(setup.folder("insight"));
            // Closed with the other research services when the application ends.
            setup.services().provide(H2Warehouse.class, warehouse);
        } catch (RuntimeException | LinkageError failure) {
            memory = new InMemoryInsightStore();
            note = "Der Analysespeicher ist nicht geöffnet; Berichte gehen beim Beenden verloren. " + failure.getMessage();
        }
        InsightModel model = new InsightModel() {
            @Override public boolean available() {
                return Staff.modelChosen();
            }

            @Override public String conclude(String brief, String material) {
                // Only when the user starts an analysis, so it is counted and never stopped.
                return setup.services().find(BackgroundModel.class).orElseThrow(() -> new IllegalStateException("Die KI im Hintergrund ist nicht gestartet."))
                        .ask(BackgroundTask.of("Investmentanalyse", brief, material).answer(CONCLUSION).withThoroughModel().wishedByUser()).text();
            }
        };
        Insights insights = warehouse != null
                ? new Insights(AnalysisCatalog.standard(), warehouse, warehouse, warehouse, warehouse,
                new DeskEvidence(setup.context(), setup.services()), model, setup.environment().clock(), note)
                : new Insights(AnalysisCatalog.standard(), memory, memory, memory, memory,
                new DeskEvidence(setup.context(), setup.services()), model, setup.environment().clock(), note);
        setup.services().provide(Insights.class, insights);
        if (DemoMode.active()) seed(insights, setup.environment().clock().instant());
        // Closed with the other research services, which stops its timer.
        InsightUpkeep upkeep = new InsightUpkeep(insights, setup.folder("insight").resolve("upkeep.txt"));
        setup.services().provide(InsightUpkeep.class, upkeep);
        setup.views().panel(PanelKind.INSIGHT, (state, context, workspace) -> new InsightPanel(insights, context.worker(), upkeep));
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
            insights.save(new Hypothesis("", 0, "Demo: Zölle belasten Technologiewerte",
                    "Erfundenes Beispiel: neue Zölle zwischen den USA und China verteuern Vorprodukte und belasten Technologiewerte.",
                    Hypothesis.Direction.FALLING, List.of("US", "CN"), List.of("Technologie"), securities, "6 Monate",
                    List.of("Die Zölle werden ausgesetzt", "Die Kurse steigen trotz Zöllen drei Monate lang"),
                    Hypothesis.State.OPEN, Hypothesis.Origin.MANUAL, now.minus(Duration.ofDays(90))));
        } catch (RuntimeException failure) {
            // The demo works without its example; the window then starts empty.
        }
    }
}
