package com.aresstack.aitrader.domain.journal;

import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * One trade: from the first purchase until no piece is left, with everything bought and sold in between.
 *
 * @param id      stays the same when better data about the same trade arrives, so notes keep their place
 * @param open    pieces still held; zero for a finished trade
 * @param result  euros gained or lost with the pieces that are gone, after the known fees; {@code null} when nothing is
 *                gone yet or an exchange rate is missing
 * @param cost    euros paid for the pieces that are gone, fees included; {@code null} like {@code result}
 */
public record JournalTrade(String id, String book, InstrumentRef instrument, JournalProduct product, List<JournalExecution> executions,
                           BigDecimal open, BigDecimal result, BigDecimal cost, JournalNote note) {
    /** What became of the planned stop. */
    public enum StopOutcome {
        /** Without a stop. */
        NONE,
        /** The price never made it necessary. */
        NOT_NEEDED,
        /** The stop ended the trade. */
        KEPT,
        /** The pieces were still held below it. */
        BROKEN
    }

    /** An exit this far below the stop is still the stop: the price slipped, nobody ignored anything. */
    private static final BigDecimal SLIP = new BigDecimal("0.985");

    public JournalTrade {
        Objects.requireNonNull(id, "id");
        executions = List.copyOf(executions);
        note = note == null ? JournalNote.EMPTY : note;
    }

    public JournalTrade with(JournalNote other) {
        return new JournalTrade(id, book, instrument, product, executions, open, result, cost, other);
    }

    public boolean closed() {
        return open.signum() == 0;
    }

    /** Finished, and its result can be told. */
    public boolean counted() {
        return closed() && result != null;
    }

    public JournalExecution first() {
        return executions.getFirst();
    }

    public JournalExecution last() {
        return executions.getLast();
    }

    public Instant opened() {
        return first().time();
    }

    /** When the last piece went; {@code null} while some are held. */
    public Instant ended() {
        return closed() ? last().time() : null;
    }

    public Duration held(Instant now) {
        Duration time = Duration.between(opened(), closed() ? ended() : now);
        return time.isNegative() ? Duration.ZERO : time;
    }

    /** Days between purchase and sale; within one day part of a day when both times are known. */
    public double days() {
        return held(opened()).toMinutes() / 1440.0;
    }

    /** Whether both ends are known to the minute. */
    public boolean timed() {
        return first().timeKnown() && last().timeKnown();
    }

    public BigDecimal bought() {
        return sum(JournalExecution::purchase);
    }

    private BigDecimal sum(Predicate<JournalExecution> which) {
        return executions.stream().filter(which).map(JournalExecution::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Average price of the purchases; {@code null} when one of them has none. */
    public BigDecimal entry() {
        return average(JournalExecution::purchase);
    }

    /** Average price of the sales; {@code null} when there is none or one has no price. */
    public BigDecimal exit() {
        return average(execution -> !execution.purchase());
    }

    private BigDecimal average(Predicate<JournalExecution> which) {
        BigDecimal pieces = BigDecimal.ZERO, value = BigDecimal.ZERO;
        for (JournalExecution execution : executions) {
            if (!which.test(execution)) continue;
            if (execution.price() == null) return null;
            pieces = pieces.add(execution.quantity());
            value = value.add(execution.quantity().multiply(execution.price()));
        }
        return pieces.signum() == 0 ? null : value.divide(pieces, 4, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    /** Sum of the known fees in euros. */
    public BigDecimal fees() {
        return executions.stream().map(JournalExecution::fee).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Whether every execution states its fee; otherwise the result is before some of them. */
    public boolean feesKnown() {
        return executions.stream().allMatch(execution -> execution.fee() != null);
    }

    /** The result as percent of what was paid; {@code null} without a result. */
    public BigDecimal percent() {
        return result == null || cost == null || cost.signum() <= 0 ? null
                : result.multiply(BigDecimal.valueOf(100)).divide(cost, 2, RoundingMode.HALF_UP);
    }

    public BigDecimal stop() {
        return note.stop();
    }

    /** What the planned stop would have cost in euros, fees not counted; {@code null} without a stop below the purchase. */
    public BigDecimal risk() {
        BigDecimal entry = entry();
        if (stop() == null || entry == null || cost == null || stop().compareTo(entry) >= 0) return null;
        return cost.multiply(entry.subtract(stop())).divide(entry, MathContext.DECIMAL64);
    }

    /** Result per euro of planned risk: 2 means twice what the stop would have cost; {@code null} when no risk was planned. */
    public BigDecimal perRisk() {
        BigDecimal risk = risk();
        return result == null || risk == null || risk.signum() <= 0 ? null : result.divide(risk, 2, RoundingMode.HALF_UP);
    }

    public StopOutcome stopOutcome() {
        if (stop() == null) return StopOutcome.NONE;
        if (last().kind() == JournalExecution.Kind.STOP) return StopOutcome.KEPT;
        BigDecimal exit = exit();
        boolean below = exit == null ? last().kind() == JournalExecution.Kind.KNOCK_OUT : exit.compareTo(stop().multiply(SLIP)) < 0;
        return closed() && below ? StopOutcome.BROKEN : StopOutcome.NOT_NEEDED;
    }

    /** Euros lost beyond what the stop would have cost; zero when it was kept. */
    public BigDecimal beyondStop() {
        BigDecimal risk = risk();
        return stopOutcome() != StopOutcome.BROKEN || risk == null || result == null ? BigDecimal.ZERO : result.negate().subtract(risk).max(BigDecimal.ZERO);
    }

    /** What the purchase was said to come from; empty when nothing is known. */
    public String origin() {
        return executions.stream().map(JournalExecution::origin).filter(text -> !text.isEmpty()).findFirst().orElse("");
    }

    /** Why it was bought: the user's sentence, else where the order came from. */
    public String why() {
        return note.why().isEmpty() ? origin() : note.why();
    }

    /** The reason to compare by: the user's choice, else the one the words name; {@code null} for none. */
    public JournalReason reason() {
        return note.reason() != null ? note.reason() : JournalReason.in(why());
    }

    /** Whether more was bought after the price had fallen below the first purchase. */
    public boolean averagedDown() {
        BigDecimal start = first().price();
        return start != null && executions.stream().skip(1).anyMatch(execution -> execution.purchase() && execution.price() != null
                && execution.price().compareTo(start.multiply(new BigDecimal("0.98"))) < 0);
    }
}
