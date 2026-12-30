package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.adapter.warehouse.H2EvidenceStore;
import com.aresstack.aitrader.analysis.evidence.EvidenceLab;
import com.aresstack.aitrader.analysis.evidence.SignalCatalog;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStore;
import com.aresstack.aitrader.application.evidence.EvidenceTools;
import com.aresstack.aitrader.application.evidence.InMemoryEvidenceStore;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import demo.ui.fx.DemoMode;
import demo.ui.fx.research.ResearchSetup;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Entry point of the measured record of patterns, signals and rules. Offers the service {@link Evidence},
 * asks the collector of daily prices for the full depth of every index and measures whatever arrives.
 */
public final class EvidenceFeature {
    private static final Logger LOG = Logger.getLogger(EvidenceFeature.class.getName());
    private static final String OWNER = "evidence";

    private EvidenceFeature() {
    }

    public static void install(ResearchSetup setup) {
        install(setup, DemoMode.active() ? EvidenceLab.Pace.immediate() : EvidenceLab.Pace.gentle());
    }

    static void install(ResearchSetup setup, EvidenceLab.Pace pace) {
        StoredPrices prices = new StoredPrices(setup.services(), setup.context() == null ? null : setup.context().securityInfo());
        EvidenceLab lab = new EvidenceLab(SignalCatalog.standard(), prices, store(setup), setup.environment().clock(), EvidenceLab.COSTS, pace);
        // Closed with the other research services when the application ends.
        setup.services().provide(Evidence.class, lab);
        EvidenceTools.register(setup.tools(), lab, new ShareReader(lab, prices, setup.services(), setup.context() == null ? null : setup.context().overview()));
        setup.services().find(HistoryKeeper.class).ifPresent(keeper -> follow(keeper, setup, prices, lab));
        lab.start();
    }

    private static EvidenceStore store(ResearchSetup setup) {
        try {
            return H2EvidenceStore.open(setup.folder("evidence"));
        } catch (RuntimeException | LinkageError failure) {
            LOG.log(Level.WARNING, "Die gemessenen Signale werden nur bis zum Beenden behalten.", failure);
            return new InMemoryEvidenceStore();
        }
    }

    /** The collector is the only one that reads whole markets; here is only said how far back they are needed. */
    private static void follow(HistoryKeeper keeper, ResearchSetup setup, StoredPrices prices, EvidenceLab lab) {
        Map<String, Integer> members = new ConcurrentHashMap<>();
        keeper.listen(new HistoryKeeper.Listener() {
            @Override public void progressed(HistoryKeeper.Progress progress) {
                Integer before = members.put(progress.groupId(), progress.total());
                if (before != null && before == progress.total()) return;
                prices.relist();
                setup.services().find(IndexUniverses.class).flatMap(universes -> universes.group(progress.groupId()))
                        .ifPresent(group -> lab.include(group.members().stream().map(HistoryGroup.Member::isin).toList()));
            }

            @Override public void updated(HistoryKeeper.Update update) {
                lab.changed(update.all());
            }
        });
        setup.services().find(IndexUniverses.class).ifPresent(universes -> {
            for (IndexUniverses.Definition market : universes.definitions()) keeper.want(OWNER, market.code(), HistoryKeeper.ALL_SESSIONS);
        });
    }
}
