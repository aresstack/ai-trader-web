package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Finds stocks that have fallen and says why, and what usually became of such falls. Shared by the
 * window "Rücksetzer", the morning overview, the trade ideas and the advisors; found through
 * {@code ResearchServices.find(PullbackRadar.class)}.
 *
 * <p>Whoever only wants to show something follows it: the list stands at once and gets its reasons
 * by and by.
 *
 * <pre>{@code
 * Subscription running = radar.follow(PullbackUniverse.byClock(clock.instant()), PullbackSpan.TODAY, 40,
 *         list -> Platform.runLater(() -> show(list.interesting(5))));   // row.finding().brief() is the reason
 * …
 * running.close();
 * }</pre>
 */
public interface PullbackRadar {
    /** The falls as far as they are known; returns at once and goes on working in the background. */
    PullbackList list(PullbackUniverse universe, PullbackSpan span, int limit);

    /** The same, but waits until nothing more is on its way, at most for the given time. Blocking. */
    PullbackList await(PullbackUniverse universe, PullbackSpan span, int limit, Duration patience);

    /**
     * Tells the list now and whenever it has changed, on any thread. The falls first, then parts and
     * cases, then the reasons; running prices keep it up to date.
     */
    Subscription follow(PullbackUniverse universe, PullbackSpan span, int limit, Consumer<PullbackList> listener);

    /**
     * Rows somebody is looking at: their reasons are looked for as well. Without a wish the radar only asks about
     * the largest falls, so that a list nobody scrolls through costs the sources little.
     */
    default void wish(PullbackUniverse universe, PullbackSpan span, Collection<String> isins) {
    }

    /** Look for the reasons once more: the user has set up a source, or one that was silent answers again. */
    default void askAgain() {
    }

    /**
     * Look at once whether anything has changed that prices do not tell: somebody has logged in or out, or another stock is
     * in the watchlist or in the depot. Without this the radar notices it by itself within half a minute.
     */
    default void lookAgain() {
    }

    /** One stock with everything there is to know; empty when it has no price history. Blocking. */
    Optional<PullbackCase> explain(Instrument instrument, PullbackSpan span);

    /** How far a stock has moved over each span in percent, from its prices alone; empty without prices. Blocking. */
    Map<PullbackSpan, Double> changes(Instrument instrument);

    /**
     * Tells everything about one stock as soon as it is known, on any thread: prices first, the
     * reasons later. The last telling is complete.
     *
     * @param nothing called when the stock has no price history, with a sentence for the user
     */
    Subscription examine(Instrument instrument, PullbackSpan span, Consumer<PullbackCase> listener, Consumer<String> nothing);

    /** Remember what the user did with this fall; null forgets it. */
    void mark(Pullback pullback, PullbackMark.Kind kind);

    /** Forget what the user did with a fall, also with one of weeks ago that no list shows any more. */
    default void forget(PullbackMark mark) {
    }

    /** What became of the falls the user marked, the newest first. Blocking. */
    List<PullbackReview> reviews();
}
