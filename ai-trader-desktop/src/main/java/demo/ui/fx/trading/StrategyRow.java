package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Optional;

/**
 * One line of the strategy list.
 *
 * @param strategy {@code null} for the line that stands for simply holding
 * @param now      what it says at the moment, short
 * @param tip      the same as a sentence, or why it cannot be checked
 * @param doubt    why what it says is not worth much at this security; empty when it is, or when nobody knows
 * @param signal   whether it says to act right now
 * @param usable   false while there is nothing to say about it at this security
 * @param result   in percent; {@code null} when it has no past
 * @param ahead    how much better than holding, in percentage points; {@code null} when it has no past
 * @param inPlan   whether the plan on this security sells by it
 * @param since    the newest signal of a selling strategy; {@code null} without one
 * @param measured whether a selling strategy can be asked without a position
 */
record StrategyRow(StrategyDefinition strategy, Optional<StrategyTrial> trial, String now, String tip, String doubt, boolean signal,
                   boolean usable, Double result, Double ahead, String won, boolean inPlan, Instant since, boolean measured) {
    static final String HOLD_ID = "hold";

    /** What earned most comes first, what could not be checked last. */
    static final Comparator<StrategyRow> BEST_FIRST = Comparator.comparing((StrategyRow row) -> row.result() == null)
            .thenComparing(row -> row.result() == null ? 0 : -row.result()).thenComparing(row -> !row.usable());

    /** What says to sell now, then what the plan sells by, then the newest signals; what only works on a position comes last. */
    static final Comparator<StrategyRow> SELLING_FIRST = Comparator.comparing((StrategyRow row) -> !row.signal()).thenComparing(row -> !row.inPlan())
            .thenComparing(StrategyRow::since, Comparator.nullsLast(Comparator.<Instant>naturalOrder().reversed()))
            .thenComparing(row -> !row.measured());

    static StrategyRow buy(StrategyDefinition strategy, StrategyReview review, LocalDate today, ZoneId zone) {
        Optional<StrategyTrial> trial = review == null ? Optional.empty() : review.trial(strategy.id());
        if (trial.isEmpty()) return new StrategyRow(strategy, trial, "", "", "", false, true, null, null, "", false, null, true);
        StrategyTrial made = trial.get();
        boolean measured = made.checked() && review.complete();
        return new StrategyRow(strategy, trial, StrategyWords.now(made), StrategyWords.nowSentence(made, today, zone), StrategyWords.doubt(made, review),
                made.state() == StrategyTrial.State.BUY, made.state() != StrategyTrial.State.NOT_CHECKED, measured ? made.result() : null,
                measured ? made.result() - review.hold() : null, measured ? StrategyWords.won(made) : "", false, made.since(), measured);
    }

    static StrategyRow hold(StrategyReview review) {
        return new StrategyRow(null, Optional.empty(), "", StrategyDetail.HOLD_SUMMARY, "", false, true, review.hold(), 0.0, "", false, null, true);
    }

    static StrategyRow sell(StrategyDefinition strategy, StrategyReview review, Optional<TradePlan> plan, LocalDate today, ZoneId zone) {
        boolean inPlan = plan.isPresent() && plan.get().current().exits().stream().anyMatch(exit -> exit.strategyId().equals(strategy.id()));
        Optional<StrategySignal> last = review == null ? Optional.empty() : review.lastSell(strategy.id());
        boolean measured = CatalogStrategyIds.entryOf(strategy.id()).isPresent();
        boolean now = last.isPresent() && LocalDate.ofInstant(last.get().confirmedAt(), zone).equals(review.to());
        String text = now ? "Verkaufssignal" : last.map(signal -> StrategyWords.lastSell(signal, today, zone))
                .orElse(!measured ? "nach dem Kauf" : review != null && review.complete() ? "kein Signal" : "");
        String tip = now ? "Verkaufssignal bei " + TradingText.price(last.get().referencePrice()) + ". " + String.join(" ", last.get().explanation())
                : measured ? "" : "Rechnet mit deinem Kaufkurs und gilt, sobald sie im Handelsplan steht.";
        return new StrategyRow(strategy, Optional.empty(), text, tip, "", now, true, null, null, "", inPlan,
                last.map(StrategySignal::confirmedAt).orElse(null), measured);
    }

    /** Whether a buying strategy did better than holding here, often and long enough to count on it. */
    boolean proven() {
        return measured && trial.isPresent() && doubt.isEmpty();
    }

    /** A signal to look at first. */
    boolean convincing() {
        return signal && (trial.isEmpty() || proven());
    }

    /** Too few purchases to make anything of the figures. */
    boolean rare() {
        return result != null && trial.isPresent() && !trial.get().enough();
    }

    boolean holding() {
        return strategy == null;
    }

    String id() {
        return strategy == null ? HOLD_ID : strategy.id();
    }

    String name() {
        return strategy == null ? StrategyDetail.HOLD_NAME : strategy.name();
    }

    String summary() {
        return strategy == null ? StrategyDetail.HOLD_SUMMARY : strategy.summary();
    }
}
