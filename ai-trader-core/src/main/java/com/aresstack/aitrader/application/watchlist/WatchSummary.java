package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.BriefingText;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * A list in one sentence: how many of its values rise and fall, by how much on average, and which one leads each side.
 *
 * @param values    how many values are on the list
 * @param rising    how many stand above the close before
 * @param falling   how many stand below it
 * @param unchanged how many stand exactly there
 * @param average   the mean change in percent; 0 without any price
 * @param strongest the largest gain; null when nothing rises
 * @param weakest   the largest loss; null when nothing falls
 * @param urgent    how many values have a hint that asks for attention today
 */
public record WatchSummary(int values, int rising, int falling, int unchanged, double average, Extreme strongest, Extreme weakest,
                           int urgent) {
    /** The value at one end of the list. */
    public record Extreme(Watched value, double percent) {
        public String text() {
            return value.entry().instrumentName() + " " + BriefingText.signed(percent);
        }
    }

    public static WatchSummary of(Collection<Watched> list) {
        int rising = 0;
        int falling = 0;
        int unchanged = 0;
        int urgent = 0;
        double sum = 0;
        Extreme strongest = null;
        Extreme weakest = null;
        for (Watched value : list) {
            if (value.hint().map(WatchHint::attention).orElse(false)) urgent++;
            Optional<Double> change = value.change().map(java.math.BigDecimal::doubleValue);
            if (change.isEmpty()) continue;
            double percent = change.get();
            sum += percent;
            if (percent > 0) rising++;
            else if (percent < 0) falling++;
            else unchanged++;
            if (percent > 0 && (strongest == null || percent > strongest.percent())) strongest = new Extreme(value, percent);
            if (percent < 0 && (weakest == null || percent < weakest.percent())) weakest = new Extreme(value, percent);
        }
        int priced = rising + falling + unchanged;
        return new WatchSummary(list.size(), rising, falling, unchanged, priced == 0 ? 0 : sum / priced, strongest, weakest, urgent);
    }

    /** Values with a change that can be counted. */
    public int priced() {
        return rising + falling + unchanged;
    }

    /** E.g. "12 steigen, 5 fallen, im Mittel +0,4 %"; how many values there are as long as no price has come. */
    public String text() {
        return text("im Mittel ");
    }

    /** The same for a place that is too narrow for it: "12 steigen, 5 fallen, Ø +0,4 %". */
    public String brief() {
        return text("Ø ");
    }

    /** For a place that is hardly wider than a figure: "▲ 12  ▼ 5  Ø +0,4 %". */
    public String signs() {
        return priced() < 2 ? text() : "▲ " + rising + "  ▼ " + falling + "  Ø " + mean();
    }

    private String text(String average) {
        if (values == 0) return "Noch kein Wert auf der Liste";
        if (priced() == 0) return values == 1 ? "1 Wert" : values + " Werte";
        List<String> parts = new ArrayList<>();
        if (rising > 0) parts.add(rising == 1 ? "1 steigt" : rising + " steigen");
        if (falling > 0) parts.add(falling == 1 ? "1 fällt" : falling + " fallen");
        if (parts.isEmpty()) parts.add("alle unverändert");
        if (priced() > 1) parts.add(average + mean());
        return String.join(", ", parts);
    }

    private String mean() {
        String text = BriefingText.signed(average);
        return text.startsWith("0") ? "±0 %" : text;
    }
}
