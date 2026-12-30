package com.aresstack.aitrader.application.ideas;

/**
 * How much the word of one idea source counts, and why. A source whose ideas lose money and do worse than the
 * market counts half after {@value #HALF_AFTER} closed ideas and is switched off after {@value #OFF_AFTER}. The
 * user sees it and can decide otherwise.
 *
 * @param factor what its points are multiplied by, 0 to 1
 * @param chosen whether the user decided it rather than the results
 */
public record SourceWeight(double factor, String why, boolean chosen) {
    static final int HALF_AFTER = IdeaResults.Line.ENOUGH;
    static final int OFF_AFTER = 30;

    public static final SourceWeight FULL = new SourceWeight(1, "", false);

    public boolean off() {
        return factor == 0;
    }

    /** Whether the user wants the ideas of the source whatever its results are. */
    public boolean insisted() {
        return chosen && factor == 1;
    }

    /** @param line the source's results so far; {@code null} before its first idea */
    static SourceWeight of(IdeaResults.Line line, SourceChoice choice) {
        return switch (choice) {
            case FULL -> new SourceWeight(1, "Von dir auf volles Gewicht gestellt", true);
            case HALF -> new SourceWeight(0.5, "Von dir auf halbes Gewicht gestellt", true);
            case OFF -> new SourceWeight(0, "Von dir abgeschaltet", true);
            case AUTOMATIC -> earned(line);
        };
    }

    private static SourceWeight earned(IdeaResults.Line line) {
        if (line == null || line.closed() < HALF_AFTER) {
            int closed = line == null ? 0 : line.closed();
            return new SourceWeight(1, closed == 0 ? "Noch keine abgeschlossene Idee" : "Erst " + closed
                    + (closed == 1 ? " abgeschlossene Idee" : " abgeschlossene Ideen"), false);
        }
        boolean loses = line.mean() < 0;
        boolean worse = Double.isNaN(line.market()) || line.advantage() < 0;
        String so = "im Mittel " + IdeaText.percent(line.mean()) + " nach Kosten in " + line.closed() + " Ideen";
        if (!loses || !worse) return new SourceWeight(1, so, false);
        return line.closed() >= OFF_AFTER ? new SourceWeight(0, "Abgeschaltet: " + so, false) : new SourceWeight(0.5, "Halbes Gewicht: " + so, false);
    }
}
