package com.aresstack.aitrader.application.briefing;

/**
 * A security's move next to that of its industry and its market: does it move alone or with everybody?
 *
 * @param own     move of the security in percent
 * @param sector  move of its industry in the same session; null when no industry is known
 * @param market  move of its main index in the same session; null when unknown
 * @param usual   what this security usually moves on a day; null when the history is too short
 * @param verdict the answer in one word
 */
public record MoveComparison(double own, Double sector, Double market, Double usual, Verdict verdict) {
    /** Share of the own move a benchmark has to make itself before it counts as the explanation. */
    private static final double EXPLAINS = 0.6;
    /** Below this share a benchmark says nothing about the move. */
    private static final double RELATED = 0.25;
    private static final double QUIET_WITHOUT_HISTORY = 0.5;
    private static final double OPPOSITE = 0.3;

    /** How the move relates to the surroundings. */
    public enum Verdict {
        /** Less than an ordinary day; nothing to explain. */
        QUIET,
        WITH_MARKET,
        WITH_SECTOR,
        /** Same direction as the industry, but clearly further. */
        BEYOND_SECTOR,
        BEYOND_MARKET,
        /** Against a market or industry that moves clearly the other way. */
        AGAINST,
        ALONE,
        /** Nothing to compare with. */
        UNKNOWN
    }

    public static MoveComparison of(double own, Double sector, Double market, Double usual) {
        return new MoveComparison(own, sector, market, usual, judge(own, sector, market, usual));
    }

    private static Verdict judge(double own, Double sector, Double market, Double usual) {
        double quiet = usual == null ? QUIET_WITHOUT_HISTORY : Math.max(0.2, usual * 0.4);
        if (Math.abs(own) < quiet) return Verdict.QUIET;
        if (sector == null && market == null) return Verdict.UNKNOWN;
        if (share(own, sector) >= EXPLAINS) return share(own, market) >= EXPLAINS ? Verdict.WITH_MARKET : Verdict.WITH_SECTOR;
        if (share(own, market) >= EXPLAINS) return Verdict.WITH_MARKET;
        if (share(own, sector) >= RELATED) return Verdict.BEYOND_SECTOR;
        if (share(own, market) >= RELATED) return Verdict.BEYOND_MARKET;
        if (opposite(own, sector) && (market == null || opposite(own, market)) || sector == null && opposite(own, market)) return Verdict.AGAINST;
        return Verdict.ALONE;
    }

    /** Which part of the own move the benchmark made itself; 0 when it moved the other way or is unknown. */
    private static double share(double own, Double benchmark) {
        if (benchmark == null || own == 0 || Math.signum(own) != Math.signum(benchmark)) return 0;
        return Math.abs(benchmark) / Math.abs(own);
    }

    private static boolean opposite(double own, Double benchmark) {
        return benchmark != null && Math.signum(own) == -Math.signum(benchmark) && Math.abs(benchmark) >= OPPOSITE;
    }

    /** The answer as a short German sentence without a full stop, e.g. "Fällt allein". */
    public String text() {
        String verb = own < 0 ? "Fällt" : "Steigt";
        return switch (verdict) {
            case QUIET -> "Bewegt sich kaum";
            case WITH_MARKET -> verb + " mit dem ganzen Markt";
            case WITH_SECTOR -> verb + " mit der Branche";
            case BEYOND_SECTOR -> verb + " stärker als die Branche";
            case BEYOND_MARKET -> verb + " stärker als der Markt";
            case AGAINST -> verb + " gegen den Markt";
            case ALONE -> verb + " allein";
            case UNKNOWN -> verb;
        };
    }

    /** How many ordinary days the move is worth; 0 without a history. */
    public double timesUsual() {
        return usual == null || usual <= 0 ? 0 : Math.abs(own) / usual;
    }

    /** What the move means in the scale of this security, e.g. "dreimal so viel wie üblich"; empty when unknown. */
    public String size() {
        double times = timesUsual();
        if (times == 0) return "";
        if (times < 0.7) return "weniger als üblich";
        if (times < 1.6) return "ein üblicher Tag";
        if (times < 2.5) return "etwa doppelt so viel wie üblich";
        if (times < 3.5) return "dreimal so viel wie üblich";
        return "viel mehr als üblich";
    }

    /** True when the surroundings explain the move, so no event of its own has to be looked for. */
    public boolean explained() {
        return verdict == Verdict.WITH_MARKET || verdict == Verdict.WITH_SECTOR;
    }
}
