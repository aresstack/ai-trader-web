package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.util.List;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.watchlist.Watching.BERLIN;
import static com.aresstack.aitrader.application.watchlist.Watching.ENTRY;
import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;

/** Falls the test hands over instead of a radar that searches for them. */
final class FallsForTest {
    private Consumer<PullbackList> listener = list -> { };
    final WatchFalls falls;

    FallsForTest() {
        PullbackRadar radar = (PullbackRadar) Proxy.newProxyInstance(PullbackRadar.class.getClassLoader(), new Class<?>[]{PullbackRadar.class}, (proxy, method, arguments) -> {
            if (!method.getName().equals("follow")) throw new AssertionError("only followed, never asked: " + method.getName());
            @SuppressWarnings("unchecked") Consumer<PullbackList> told = (Consumer<PullbackList>) arguments[3];
            listener = told;
            return (Subscription) () -> { };
        });
        falls = new WatchFalls(radar, () -> PullbackUniverse.USA, Clock.fixed(EVENING.toInstant(), BERLIN), Runnable::run);
        falls.follow();
    }

    void tell(Pullback... rows) {
        listener.accept(new PullbackList(PullbackUniverse.USA, PullbackSpan.WEEK, List.of(rows), rows.length,
                new PullbackList.Progress(PullbackList.State.READY, 60, 60, 0, 0, ""), "Demo-Index", -0.4, TODAY, EVENING.toInstant()));
    }

    /** @param reason what the search has found; null before it has begun */
    Pullback fall(double percent, PullbackTrend.Turn turn, String reason) {
        CauseFinding finding = reason == null ? null : CauseFinding.of(List.of(new PullbackCause(CauseKind.SECTOR, reason, List.of(), 0.5)), List.of(), List.of(), EVENING.toInstant());
        PullbackVerdict verdict = reason == null ? null : new PullbackVerdict(PullbackVerdict.Stance.LOOK, "fängt sich");
        return new Pullback(new PullbackStock(ENTRY.isin(), ENTRY.instrumentName(), Watched.instrument(ENTRY), ENTRY.listing(), "", "us"), PullbackSpan.WEEK,
                new PullbackDrop(percent, 91.6, null, 100, TODAY.minusDays(7), TODAY, TODAY, percent), List.of(), null, null, finding, null, verdict, turn, null);
    }
}
