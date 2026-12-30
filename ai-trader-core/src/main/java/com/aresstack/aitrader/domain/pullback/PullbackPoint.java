package com.aresstack.aitrader.domain.pullback;

import java.util.Objects;

/**
 * One argument for or against an entry, taken from data.
 *
 * @param speaksFor true for an entry, false against it
 * @param weight    how much it counts, 1 to 3; the heaviest come first
 * @param text      the argument in a few words
 * @param basis     where it comes from, e.g. "Tageskurse" or "Bilanz 2025"
 */
public record PullbackPoint(boolean speaksFor, int weight, String text, String basis) {
    public PullbackPoint {
        Objects.requireNonNull(text, "text");
        basis = basis == null ? "" : basis;
    }

    public static PullbackPoint pro(int weight, String text, String basis) {
        return new PullbackPoint(true, weight, text, basis);
    }

    public static PullbackPoint contra(int weight, String text, String basis) {
        return new PullbackPoint(false, weight, text, basis);
    }
}
