package com.aresstack.aitrader.domain.trading.plan;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * The reasoning behind a plan, written down before the chart confirms anything. Bad news alone
 * is no buy signal: the thesis says why the reaction may be exaggerated, what still holds and
 * what would refute it. A thesis is never edited; a change is a new plan version.
 *
 * @param event               the event the thesis rests on
 * @param publishedAt         when the event was published; {@code null} when unknown
 * @param noticedAt           when the user learned of it
 * @param source              where it was read, e.g. a headline id or URL
 * @param overreaction        why the market reaction may be exaggerated
 * @param persistingAssumption fundamental assumption that still holds
 * @param invalidation        what refutes the thesis
 * @param counterArguments    arguments against it
 * @param expectedMovePercent expected move of the underlying in percent
 * @param targetPrice         price target of the underlying; {@code null} when only a move is stated
 * @param deadline            day by which the move is expected
 * @param marketRegime        the user's reading of the market environment
 * @param maxHoldingDays      planned maximum holding time in trading days
 * @param origin              who formulated it
 */
public record Thesis(String event, Instant publishedAt, Instant noticedAt, String source, String overreaction,
                     String persistingAssumption, String invalidation, List<String> counterArguments,
                     Direction direction, BigDecimal expectedMovePercent, BigDecimal targetPrice, LocalDate deadline,
                     String marketRegime, int maxHoldingDays, Origin origin) {
    /** A manual judgement and a machine suggestion stay distinguishable for good. */
    public enum Origin { MANUAL, MACHINE_SUGGESTED }

    public Thesis {
        event = event == null ? "" : event;
        Objects.requireNonNull(noticedAt, "noticedAt");
        source = source == null ? "" : source;
        overreaction = overreaction == null ? "" : overreaction;
        persistingAssumption = persistingAssumption == null ? "" : persistingAssumption;
        invalidation = invalidation == null ? "" : invalidation;
        counterArguments = counterArguments == null ? List.of() : List.copyOf(counterArguments);
        Objects.requireNonNull(direction, "direction");
        marketRegime = marketRegime == null ? "" : marketRegime;
        origin = origin == null ? Origin.MANUAL : origin;
    }
}
