package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.adapter.warehouse.H2EvidenceStore;
import com.aresstack.aitrader.analysis.evidence.EvidenceLab;
import com.aresstack.aitrader.analysis.evidence.SignalCatalog;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceSearch;
import com.aresstack.aitrader.application.evidence.EvidenceStore;
import com.aresstack.aitrader.application.evidence.EvidenceTools;
import com.aresstack.aitrader.application.evidence.InMemoryEvidenceStore;
import com.aresstack.aitrader.application.evidence.ShareReading;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import demo.ui.fx.DemoMode;
import demo.ui.fx.research.ResearchSetup;
import javafx.application.Platform;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Entry point of the measured record of patterns, signals and rules. Offers the service {@link Evidence},
 * asks the collector of daily prices for the full depth of every index and measures whatever arrives.
 */
public final class EvidenceFeature {
    private static final Logger LOG = Logger.getLogger(EvidenceFeature.class.getName());
    private static final String OWNER = "evidence";

    /** Measures anew whenever the user recognises patterns more or less strictly. */
    private record Following(Runnable end) implements AutoCloseable {
        @Override public void close() {
            end.run();
        }
    }

    private EvidenceFeature() {
    }

    public static void install(ResearchSetup setup) {
        install(setup, DemoMode.active() ? EvidenceLab.Pace.immediate() : EvidenceLab.Pace.gentle());
    }

    static void install(ResearchSetup setup, EvidenceLab.Pace pace) {
        StoredPrices prices = new StoredPrices(setup.services(), setup.context() == null ? null : setup.context().securityInfo());
        EvidenceLab lab = new EvidenceLab(SignalCatalog.standard(), prices, store(setup), setup.environment().clock(), EvidenceLab.COSTS, pace);
        ShareReader reader = new ShareReader(lab, prices, setup.services(), setup.context() == null ? null : setup.context().overview());
        // Closed with the other research services when the application ends.
        setup.services().provide(Evidence.class, lab);
        setup.services().provide(ShareReading.Reader.class, reader);
        setup.services().provide(Following.class, new Following(PatternRules.observe(() -> lab.use(SignalCatalog.standard()))));
        EvidenceTools.register(setup.tools(), lab, reader);
        setup.tools().register(show(setup, lab));
        setup.services().provide(HitRateDesk.class, new HitRateDesk());
        setup.views().panel(PanelKind.HIT_RATES, HitRatePanel::new);
        setup.services().find(HistoryKeeper.class).ifPresent(keeper -> follow(keeper, setup, prices, lab));
        lab.start();
    }

    /** For an advisor who explains a track record: the user sees the same figures and the graphic. */
    private static DeskTool show(ResearchSetup setup, Evidence evidence) {
        return new DeskTool("evidence_show", "Shows the user the card with the measured track record of one signal, figures and a small graphic, in the "
                + "middle of the program. Use it when you explain how often a signal was right.",
                List.of(new DeskTool.Parameter("signal", "Name or id of the signal, as in evidence_ask.", DeskTool.Kind.TEXT, true),
                        new DeskTool.Parameter("isin", "ISIN of a share: the card starts with the situation this share is in.", DeskTool.Kind.TEXT, false)),
                arguments -> {
                    String wanted = String.valueOf(arguments.get("signal"));
                    List<EvidenceSubject> found = EvidenceSearch.find(evidence.subjects(), wanted);
                    if (found.isEmpty()) throw new IllegalArgumentException("Kein gemessenes Signal heißt „" + wanted + "“. evidence_ask nennt ähnliche.");
                    Object isin = arguments.get("isin");
                    CompletableFuture<String> shown = new CompletableFuture<>();
                    Platform.runLater(() -> {
                        try {
                            shown.complete(EvidenceCard.present(setup.services(), found.get(0).id(), isin == null ? "" : isin.toString().strip())
                                    .map(EvidenceCard::read).orElse("Gerade ist kein Fenster offen, in dem die Karte erscheinen könnte."));
                        } catch (RuntimeException failure) {
                            shown.completeExceptionally(failure);
                        }
                    });
                    return DeskToolResult.text(shown.get(15, TimeUnit.SECONDS));
                });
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
