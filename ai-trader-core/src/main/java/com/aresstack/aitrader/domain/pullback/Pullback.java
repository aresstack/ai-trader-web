package com.aresstack.aitrader.domain.pullback;

import java.util.List;
import java.util.Objects;

/**
 * One fallen stock as a line of the list. Size and price are there at once; everything else follows
 * and is null until then.
 *
 * @param line       closes of the last weeks for a small picture, oldest first
 * @param parts      market, sector and company; null when there is not enough history
 * @param adjustment dividend or split within the span; null when there is none
 * @param finding    the reason, as far as the search has come
 * @param cases      what similar falls led to; null while it is not worked out and where no other fall compares, see {@link CauseFinding#grave()}
 * @param verdict    what to make of it; null while it is not worked out
 * @param turn       whether it still falls; null while unknown
 * @param mark       what the user did with it; null when nothing
 */
public record Pullback(PullbackStock stock, PullbackSpan span, PullbackDrop drop, List<Double> line, PullbackParts parts, PriceAdjustment adjustment,
                       CauseFinding finding, SimilarCases cases, PullbackVerdict verdict, PullbackTrend.Turn turn, PullbackMark mark) {
    public Pullback {
        Objects.requireNonNull(stock, "stock");
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(drop, "drop");
        line = line == null ? List.of() : List.copyOf(line);
        finding = finding == null ? CauseFinding.OPEN : finding;
    }

    public String isin() {
        return stock.isin();
    }

    /** True when a dividend or a split explains the lower price. */
    public boolean noLoss() {
        return adjustment != null && adjustment.explains(drop.percent());
    }

    /** True when the price moves that much every other time anyway; such a fall needs no reason. */
    public boolean slight() {
        return span.slight(drop.percent());
    }

    /** True when the fall is large enough to be looked at before smaller ones. */
    public boolean clear() {
        return span.clear(drop.percent());
    }

    public boolean dismissed() {
        return mark != null && mark.kind() == PullbackMark.Kind.DISMISSED;
    }

    /** Alone or with others, in the words of the list; empty while unknown. */
    public String company() {
        if (noLoss()) return adjustment.kind().label();
        return parts == null ? "" : parts.nature().label();
    }

    public Pullback with(CauseFinding found, PullbackVerdict judged) {
        return new Pullback(stock, span, drop, line, parts, adjustment, found, cases, judged, turn, mark);
    }

    public Pullback with(PullbackMark marked) {
        return new Pullback(stock, span, drop, line, parts, adjustment, finding, cases, verdict, turn, marked);
    }
}
