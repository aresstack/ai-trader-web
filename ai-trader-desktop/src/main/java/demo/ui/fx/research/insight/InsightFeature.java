package demo.ui.fx.research.insight;

import com.aresstack.aitrader.adapter.warehouse.H2Warehouse;
import com.aresstack.aitrader.application.insight.AnalysisCatalog;
import com.aresstack.aitrader.application.insight.InMemoryInsightStore;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the feature "Investmentanalyse" (issue 50): hypotheses, the catalogue of analysis methods, the
 * stored and versioned reports and the data stock behind them. The application calls {@link #install} once at
 * start. The service is provided as {@link Insights}, so the window, the desk's tools and later a schedule use
 * the same one.
 */
public final class InsightFeature {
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
                return Staff.ask(brief, material);
            }
        };
        Insights insights = warehouse != null
                ? new Insights(AnalysisCatalog.standard(), warehouse, warehouse, warehouse, warehouse,
                new DeskEvidence(setup.context(), setup.services()), model, setup.environment().clock(), note)
                : new Insights(AnalysisCatalog.standard(), memory, memory, memory, memory,
                new DeskEvidence(setup.context(), setup.services()), model, setup.environment().clock(), note);
        setup.services().provide(Insights.class, insights);
        // Closed with the other research services, which stops its timer.
        InsightUpkeep upkeep = new InsightUpkeep(insights, setup.folder("insight").resolve("upkeep.txt"));
        setup.services().provide(InsightUpkeep.class, upkeep);
        setup.views().panel(PanelKind.INSIGHT, (state, context, workspace) -> new InsightPanel(insights, context.worker(), upkeep));
    }
}
