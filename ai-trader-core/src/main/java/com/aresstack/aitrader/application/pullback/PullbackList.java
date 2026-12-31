package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackNature;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import com.aresstack.aitrader.domain.pullback.SimilarCases;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The fallen stocks of a universe as far as they are known at a moment.
 *
 * @param rows     the largest fall first
 * @param fallen   how many stocks fell at all, also beyond the ones listed
 * @param market   what stands for the market, e.g. "S&P 500"; empty while unknown
 * @param change   change of the market over the same span in percent; null while unknown
 * @param day      trading day of the newest prices; null while there are none
 */
public record PullbackList(PullbackUniverse universe, PullbackSpan span, List<Pullback> rows, int fallen, Progress progress,
                           String market, Double change, LocalDate day, Instant at) {
    /**
     * How far the work has come.
     *
     * @param members  stocks of the universe
     * @param read     stocks whose prices are there
     * @param searched rows whose reason was looked for
     * @param toSearch rows whose reason is looked for by itself
     * @param note     why it does not go on, in one sentence; empty while it does
     */
    public record Progress(State state, int members, int read, int searched, int toSearch, String note) {
        public Progress {
            Objects.requireNonNull(state, "state");
            note = note == null ? "" : note;
        }

        /** Nothing more is on its way. */
        public boolean settled() {
            return state != State.LOADING && searched >= toSearch;
        }
    }

    public enum State {
        LOADING,
        READY,
        /** No connection; what is stored is shown. */
        OFFLINE,
        /** The members of the universe are not known. */
        UNKNOWN
    }

    public PullbackList {
        Objects.requireNonNull(universe, "universe");
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(progress, "progress");
        rows = rows == null ? List.of() : List.copyOf(rows);
        market = market == null ? "" : market;
    }

    /** The same with only some of its rows, e.g. without the small falls. */
    public PullbackList with(List<Pullback> some) {
        return new PullbackList(universe, span, some, fallen, progress, market, change, day, at);
    }

    /**
     * The falls that deserve a look first: real losses of a single company with a known reason,
     * that no longer fall and after whose like the price recovered better than usual. What is no more
     * than the usual up and down, what the user dismissed and companies that may be lost are left out. A small fall comes behind every
     * {@link Pullback#clear() clear} one: that there is nothing against it does not make it worth a look.
     */
    public List<Pullback> interesting(int count) {
        return rows.stream().filter(row -> !row.dismissed() && !row.noLoss() && !row.slight() && row.finding().grave().isEmpty())
                .sorted(Comparator.comparing(Pullback::clear).thenComparingDouble(PullbackList::interest).reversed())
                .limit(Math.max(0, count)).toList();
    }

    private static double interest(Pullback row) {
        double score = Math.min(20, Math.abs(row.drop().percent())) / 4;
        if (row.verdict() != null) {
            score += row.verdict().stance() == PullbackVerdict.Stance.LOOK ? 6 : row.verdict().stance() == PullbackVerdict.Stance.AVOID ? -6 : 0;
        }
        if (row.turn() != null) score += row.turn() == PullbackTrend.Turn.TURNED ? 2 : row.turn() == PullbackTrend.Turn.STEADYING ? 1 : 0;
        if (row.parts() != null && row.parts().nature() == PullbackNature.ALONE) score += 1;
        CauseFinding finding = row.finding();
        if (finding.state() == CauseFinding.State.FOUND) {
            score += 2;
            if (finding.causes().getFirst().kind().reach() == CauseKind.Reach.LASTING) score -= 2;
        }
        if (row.cases() != null && row.cases().enough()) {
            score += row.cases().after(20).map(SimilarCases.Outcome::edge).map(edge -> Math.max(-3, Math.min(3, edge))).orElse(0.0);
        }
        return score;
    }
}
