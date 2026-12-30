package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.ideas.IdeaPreferences;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import demo.ui.fx.DemoDesk;

import java.util.List;

/**
 * Waits until the ideas of the demo rest on everything there is, so that nothing changes them in the middle of a test. The program
 * reads the years beyond the first a minute after the start; here they are asked for at once.
 */
final class IdeasAtRest {
    /** A run follows its cause within a second. */
    private static final long CALM = 2_000_000_000L;
    /** It takes some fifteen seconds, on a machine with other work to do a multiple of that. */
    private static final long PATIENCE = 180_000_000_000L;

    private IdeasAtRest() {
    }

    static void await(DemoDesk program) throws InterruptedException {
        IdeasDesk desk = program.services().find(IdeasDesk.class).orElseThrow();
        HistoryKeeper keeper = program.services().find(HistoryKeeper.class).orElseThrow();
        Evidence evidence = program.services().find(Evidence.class).orElseThrow();
        DailyHistory history = program.services().find(DailyHistory.class).orElseThrow();
        IdeaPreferences wanted = desk.ideas().preferences();
        List<IdeaSecurity> shares = desk.shares().securities(wanted);
        for (IdeaSecurity share : shares) {
            history.series(share.isin(), share.name(), desk.shares().home(share.market()), HistoryKeeper.ALL_SESSIONS);
        }

        long begun = System.nanoTime(), calmSince = 0;
        while (calmSince == 0 || System.nanoTime() - calmSince < CALM) {
            List<HistoryKeeper.Progress> read = wanted.markets().stream().flatMap(market -> keeper.progress(market).stream()).toList();
            EvidenceStatus measured = evidence.status();
            boolean calm = !read.isEmpty() && read.stream().allMatch(market -> market.deep() == market.reachable())
                    && measured.state() == EvidenceStatus.State.READY && measured.securities() >= shares.size() && desk.pending().isEmpty() && !desk.ideas().progress().running();
            if (!calm) calmSince = 0;
            else if (calmSince == 0) calmSince = System.nanoTime();
            if (!calm && System.nanoTime() - begun > PATIENCE) {
                throw new AssertionError("The ideas do not come to rest: " + read + ", " + measured + ", " + desk.pending() + ", " + desk.ideas().progress());
            }
            Thread.sleep(50);
        }
    }
}
