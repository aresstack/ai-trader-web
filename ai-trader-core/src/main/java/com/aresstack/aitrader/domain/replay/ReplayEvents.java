package com.aresstack.aitrader.domain.replay;

/** What makes a day worth stopping at while the time runs. Reads the day itself and the ones before it. */
final class ReplayEvents {
    private ReplayEvents() {
    }

    /**
     * @param stop      the stop in force; NaN without a position
     * @param boughtAt  day of the purchase; -1 without a position
     * @param firstStop the stop set at the purchase
     * @return a few words, or an empty text for an ordinary day
     */
    static String of(CourseFigures figures, int i, double stop, int boughtAt, double entry, double firstStop) {
        double usual = figures.usualRange(i - 1);
        double before = figures.close(i - 1);
        if (boughtAt >= 0 && earnedItsRisk(figures, i, boughtAt, 2 * entry - firstStop)) return "Dein Gewinn ist jetzt so groß wie dein Risiko";
        if (Math.abs(figures.open(i) - before) >= usual) {
            return "Kurssprung zur Eröffnung: " + ReplayWords.signed((figures.open(i) / before - 1) * 100);
        }
        double change = (figures.close(i) / before - 1) * 100;
        if (Math.abs(figures.close(i) - before) >= 1.8 * usual) return (change > 0 ? "Starker Tag: " : "Schwacher Tag: ") + ReplayWords.signed(change);
        double turnover = figures.turnover(i);
        if (turnover >= 2.5) return "Umsatz " + ReplayWords.number(turnover) + "-mal so hoch wie üblich";
        if (figures.low(i) - stop <= 0.35 * usual) return "Nur noch " + ReplayWords.percent((1 - stop / figures.close(i)) * 100) + " bis zum Stopp";
        if (first(figures, i, true)) return "Höchster Kurs seit 60 Tagen";
        if (first(figures, i, false)) return "Tiefster Kurs seit 60 Tagen";
        return crossed(figures, i);
    }

    private static boolean earnedItsRisk(CourseFigures figures, int i, int boughtAt, double goal) {
        if (figures.close(i) < goal) return false;
        for (int k = boughtAt + 1; k < i; k++) if (figures.close(k) >= goal) return false;
        return true;
    }

    /** A new extreme after at least ten days without one. */
    private static boolean first(CourseFigures figures, int i, boolean high) {
        if (i < 61 || !extreme(figures, i, high)) return false;
        for (int k = i - 10; k < i; k++) if (extreme(figures, k, high)) return false;
        return true;
    }

    private static boolean extreme(CourseFigures figures, int i, boolean high) {
        return high ? figures.high(i) > figures.highest(i - 1, 60) : figures.low(i) < figures.lowest(i - 1, 60);
    }

    /** The first close on the other side of the mean of 50 days after five on the same one. */
    private static String crossed(CourseFigures figures, int i) {
        if (i < 56) return "";
        boolean above = figures.close(i) > figures.average(i, 50);
        for (int k = i - 5; k < i; k++) if (figures.close(k) > figures.average(k, 50) == above) return "";
        return above ? "Schluss über der 50-Tage-Linie" : "Schluss unter der 50-Tage-Linie";
    }
}
