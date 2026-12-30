package demo.ui.fx.research.statistics;

import com.aresstack.aitrader.analysis.statistics.LocalSecurityStatistics;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.CloseWatch;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.application.research.statistics.StatisticsTools;
import com.aresstack.aitrader.application.tools.ToolTopic;
import demo.ui.fx.DemoMode;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.DesktopContext;

/**
 * Offers {@link SecurityStatistics} to every window and to the advisors: how much a share fluctuates, how strongly it
 * follows its market and how its industry does. It has no window of its own.
 */
public final class StatisticsFeature {
    private StatisticsFeature() {
    }

    public static void install(ResearchSetup setup) {
        install(setup, DemoMode.active());
    }

    static void install(ResearchSetup setup, boolean demo) {
        DesktopContext context = setup.context();
        IndexDirectory indexes = context == null ? null : context.indices();
        StoredDays days = new StoredDays(setup.services(), new StoredDividends(setup.services(), context == null ? null : context.securityInfo()),
                () -> indexes == null ? null : indexes.catalog(), setup.environment().clock(), demo);
        SecurityStatistics statistics = new LocalSecurityStatistics(days, setup.environment().clock());
        setup.services().provide(SecurityStatistics.class, statistics);
        setup.tools().topic(ToolTopic.of("statistics", "how much a share fluctuates, how closely it follows its market and its industry, and whether the "
                        + "implied volatility of a warrant is dear or cheap", "",
                "schwank", "volatil", "vola", "beta", "riskant", "zu teuer", "aufgeld", "branchenvergleich", "gegenüber der branche"));
        setup.tools().register(StatisticsTools.security(statistics));
        // Every figure here is only as good as the stored days: a quote that contradicts them is worth a line in the log.
        if (context != null && context.overview() != null && setup.services().findOr(DailyHistory.class, null) instanceof CachedDailyHistory history) {
            context.overview().onQuote(new CloseWatch(history)::quoted);
        }
    }
}
