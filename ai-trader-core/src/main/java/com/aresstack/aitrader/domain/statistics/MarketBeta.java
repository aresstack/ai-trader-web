package com.aresstack.aitrader.domain.statistics;

import java.time.LocalDate;
import java.util.Objects;

/**
 * How strongly a share follows its market, measured over its last trading days.
 *
 * @param index       the index that stands for the market, e.g. "S&P 500"
 * @param beta        1 moves like the index, 1.5 half as much again, 0 without regard to it; never below 0 or above 3
 * @param correlation how closely the two move together, from -1 to 1. With a low one the share has a life of its own and
 *                    beta explains little
 * @param sessions    common trading days it was measured on
 * @param asOf        the newest of them
 */
public record MarketBeta(String isin, String index, double beta, double correlation, int sessions, LocalDate asOf) {
    public MarketBeta {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(asOf, "asOf");
        index = index == null ? "" : index;
    }

    /** What the share would be expected to do when the index moves by so much; both in the same unit. */
    public double expected(double marketMove) {
        return beta * marketMove;
    }
}
