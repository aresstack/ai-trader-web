package com.aresstack.aitrader.analysis.pattern;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Every tolerance of the recognition with its limits and its value per {@link PatternStrictness}.
 *
 * <p>Sizes of candles are compared with the average of the candles before the pattern and heights of
 * formations with the average candle range, so the same rule works for a share at 3 € and an index at
 * 20,000 points. A tolerance that is off has a value that excludes nothing: zero for a least size, a
 * very large one for a greatest distance.
 */
public enum PatternTolerance {
    // ── Candlestick patterns ───────────────────────────────────
    AVERAGE_PERIOD("average-period", Group.CANDLES, "Vergleichskerzen", Unit.CANDLES, 5, 50, 1, 10, 10, 10,
            "So viele Kerzen vor dem Muster bestimmen, was ein durchschnittlicher Körper und eine durchschnittliche Spanne ist."),
    LONG_BODY("long-body", Group.CANDLES, "Langer Körper ab", Unit.AVERAGE_BODIES, 0.5, 3, 0.1, 1.0, 1.0, 1.3,
            "Ab diesem Vielfachen des durchschnittlichen Körpers gilt ein Körper als lang."),
    SHORT_BODY("short-body", Group.CANDLES, "Kurzer Körper bis", Unit.AVERAGE_BODIES, 0.1, 1, 0.05, 0.5, 0.5, 0.4,
            "Bis zu diesem Vielfachen des durchschnittlichen Körpers gilt ein Körper als kurz."),
    DOJI_BODY("doji-body", Group.CANDLES, "Doji: Körper bis", Unit.AVERAGE_RANGES, 0.01, 0.5, 0.01, 0.1, 0.1, 0.06,
            "Bis zu diesem Anteil der durchschnittlichen Spanne gelten Eröffnung und Schluss als gleich."),
    SHORT_SHADOW("short-shadow", Group.CANDLES, "Kein Schatten bis", Unit.CANDLE, 0, 0.4, 0.01, 0.1, 0.1, 0.07,
            "Ein Schatten bis zu diesem Anteil der eigenen Spanne zählt als nicht vorhanden."),
    LONG_SHADOW("long-shadow", Group.CANDLES, "Langer Schatten ab", Unit.CANDLE, 0.4, 0.95, 0.05, 0.7, 0.7, 0.75,
            "Ab diesem Anteil der eigenen Spanne gilt ein Schatten als lang."),
    EQUAL_PRICE("equal-price", Group.CANDLES, "Gleicher Kurs innerhalb", Unit.AVERAGE_RANGES, 0, 0.5, 0.01, 0.05, 0.05, 0.03,
            "Zwei Kurse gelten innerhalb dieses Anteils der durchschnittlichen Spanne als gleich, etwa die beiden Tiefs eines Tweezer Bottom."),
    TREND_PERIOD("trend-period", Group.CANDLES, "Bewegung davor über", Unit.CANDLES, 2, 30, 1, 5, 5, 5,
            "So weit wird zurückgesehen, ob es vor einem Umkehrmuster überhaupt eine Bewegung gab."),
    TREND_MOVE("trend-move", Group.CANDLES, "Bewegung davor ab", Unit.AVERAGE_RANGES, 0, 5, 0.25, 1.0, 1.0, 1.5,
            "So weit muss sich der Schlusskurs in dieser Zeit bewegt haben, damit es etwas umzukehren gibt."),
    LEAST_RANGE("least-range", Group.CANDLES, "Kerze mindestens so groß wie", Unit.AVERAGE_RANGES, 0, 2, 0.05, 0, 0.75, 1.0,
            "Kleinere Kerzen sagen nichts, auch wenn ihre Form passt. Gilt für Muster aus einer Kerze."),
    EDGE("edge", Group.CANDLES, "Abstand zum Hoch oder Tief bis", Unit.AVERAGE_RANGES, 0, 10, 0.05, 10, 0.25, 0.1,
            "Ein Umkehrmuster muss am Hoch oder Tief der Bewegung davor stehen und nicht mitten darin."),
    QUIET_SHAPES("quiet-shapes", Group.CANDLES, "Häufige Kerzen nur am Ende einer Bewegung", Unit.SWITCH, 0, 1, 1, 0, 1, 1,
            "Doji, Spinning Top und lange Schatten kommen alle paar Kerzen vor. Etwas aussagen können sie nur am Hoch oder Tief einer Bewegung."),
    LEAST_GAP("least-gap", Group.CANDLES, "Kurslücke mindestens", Unit.AVERAGE_RANGES, 0, 2, 0.05, 0, 0.25, 0.5,
            "Kleinere Lücken zwischen zwei Kerzen sind im Chart kaum zu sehen."),
    ENGULFING_BODY("engulfing-body", Group.CANDLES, "Umschließende Kerze mindestens", Unit.AVERAGE_BODIES, 0, 3, 0.1, 0, 1.0, 1.5,
            "Umschließt eine kleine Kerze eine noch kleinere, ist das kein Umschwung."),
    TRADED_SHARE("traded-share", Group.CANDLES, "Gehandelte Kerzen mindestens", Unit.SHARE, 0, 1, 0.05, 0, 0.7, 0.9,
            "Stand der Kurs in mehr Vergleichskerzen still, ist der Handel zu dünn für Kerzenmuster."),
    PRICE_STEPS("price-steps", Group.CANDLES, "Preisstufen je Kerze mindestens", Unit.COUNT, 0, 20, 1, 0, 4, 6,
            "Eine Kerze aus zwei oder drei Preisstufen, etwa bei einem Schein für wenige Cent, hat keine Form."),

    // ── Chart formations ───────────────────────────────────────
    SWING_STRENGTH("swing-strength", Group.FORMATIONS, "Wendepunkt: Kerzen je Seite", Unit.CANDLES, 1, 15, 1, 3, 3, 3,
            "Ein Hoch zählt als Wendepunkt, wenn es über so vielen Kerzen davor und danach liegt. Gesucht wird zusätzlich mit dem Doppelten."),
    ATR_PERIOD("atr-period", Group.FORMATIONS, "Vergleichskerzen", Unit.CANDLES, 5, 50, 1, 14, 14, 14,
            "So viele Kerzen bestimmen die durchschnittliche Spanne, in der die Höhe einer Formation gemessen wird."),
    LEAST_HEIGHT("least-height", Group.FORMATIONS, "Höhe mindestens", Unit.AVERAGE_RANGES, 0.5, 10, 0.25, 2.0, 2.0, 3.0,
            "Eine flachere Formation ist im üblichen Auf und Ab nicht zu erkennen."),
    LEAST_WIDTH("least-width", Group.FORMATIONS, "Breite mindestens", Unit.CANDLES, 3, 50, 1, 3, 10, 15,
            "Eine schmalere Formation ist nur ein kurzes Zucken. Flaggen und Wimpel dürfen schmaler sein."),
    MOST_WIDTH("most-width", Group.FORMATIONS, "Breite höchstens", Unit.CANDLES, 30, 500, 10, 150, 150, 150,
            "Breitere Formationen werden nicht gesucht."),
    LEVEL("level", Group.FORMATIONS, "Gleiche Höhe innerhalb", Unit.HEIGHT, 0.02, 0.5, 0.01, 0.2, 0.2, 0.12,
            "So weit dürfen zwei Hochs oder zwei Tiefs auseinanderliegen, die auf einer Höhe sein sollen."),
    FLAT("flat", Group.FORMATIONS, "Waagerecht bis", Unit.HEIGHT, 0.02, 0.5, 0.01, 0.15, 0.15, 0.1,
            "Eine Begrenzung gilt als waagerecht, wenn sie über die Formation um höchstens diesen Anteil der Höhe steigt oder fällt."),
    BEYOND_BORDER("beyond-border", Group.FORMATIONS, "Schluss jenseits der Begrenzung bis", Unit.HEIGHT, 0, 10, 0.05, 10, 0.1, 0.05,
            "Schließt der Kurs innerhalb der Formation weiter außerhalb, hält die Begrenzung nicht."),
    EVEN_SWINGS("even-swings", Group.FORMATIONS, "Schwung mindestens", Unit.SWING, 0, 0.9, 0.05, 0, 0.4, 0.5,
            "Jeder Schwung muss mindestens diesen Anteil des vorigen erreichen. Sonst ist die Formation eine große Bewegung mit einem kleinen Zucken am Ende."),
    TOUCHES("touches", Group.FORMATIONS, "Dreieck: Berührungen mindestens", Unit.COUNT, 4, 5, 1, 4, 5, 5,
            "Vier Wendepunkte, deren Verbindungen zusammenlaufen, finden sich in fast jedem Auf und Ab. Mit dem fünften ist es ein Dreieck."),
    CONVERGENCE("convergence", Group.FORMATIONS, "Zusammenlaufend bis", Unit.OPENING, 0.2, 0.9, 0.05, 0.75, 0.65, 0.5,
            "Dreieck und Keil: Am Ende dürfen die Begrenzungen höchstens diesen Anteil ihres anfänglichen Abstands haben."),
    LEAD_IN("lead-in", Group.FORMATIONS, "Bewegung davor mindestens", Unit.HEIGHT, 0, 5, 0.25, 0, 0.5, 1.0,
            "Eine Umkehrformation braucht eine Bewegung, die sie umkehren kann. So weit muss sie über die Formation hinausreichen."),
    LEAST_QUALITY("least-quality", Group.FORMATIONS, "Übereinstimmung mindestens", Unit.PERCENT, 0, 95, 5, 0, 50, 70,
            "Formationen, die dem Lehrbuch weniger entsprechen, werden nicht gemeldet."),
    FOLLOW_UP("follow-up", Group.FORMATIONS, "Warten auf den Ausbruch", Unit.CANDLES, 5, 200, 5, 30, 30, 30,
            "So lange bleibt eine Formation mindestens offen, sonst so lange, wie sie breit ist."),
    POLE_HEIGHT("pole-height", Group.FORMATIONS, "Fahnenmast mindestens", Unit.AVERAGE_RANGES, 2, 15, 0.5, 4.0, 4.0, 5.0,
            "So weit muss der Kurs vor einer Flagge oder einem Wimpel gelaufen sein."),
    POLE_WIDTH("pole-width", Group.FORMATIONS, "Fahnenmast höchstens", Unit.CANDLES, 3, 60, 1, 20, 20, 15,
            "In so vielen Kerzen muss der Kurs den Mast gelaufen sein."),
    FLAG_RETRACE("flag-retrace", Group.FORMATIONS, "Flagge gibt zurück bis", Unit.POLE, 0.1, 0.8, 0.05, 0.5, 0.5, 0.4,
            "Gibt die Pause mehr vom Mast zurück, ist sie keine Flagge."),
    CUP_WIDTH("cup-width", Group.FORMATIONS, "Tasse mindestens", Unit.CANDLES, 10, 100, 5, 20, 20, 25,
            "Eine schmalere Tasse ist eine gewöhnliche Delle."),
    HANDLE_RETRACE("handle-retrace", Group.FORMATIONS, "Henkel gibt zurück bis", Unit.CUP, 0.1, 0.8, 0.05, 0.5, 0.5, 0.4,
            "Fällt der Henkel tiefer, ist es keiner."),

    // ── Trend ──────────────────────────────────────────────────
    TREND_STRENGTH("trend-strength", Group.TREND, "Wendepunkt: Kerzen je Seite", Unit.CANDLES, 2, 20, 1, 5, 5, 5,
            "Je mehr, desto weniger und größere Trends werden erkannt.");

    /** Which part of the recognition a tolerance belongs to. */
    public enum Group {
        CANDLES("Kerzenmuster"), FORMATIONS("Formationen"), TREND("Trend");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** The tolerances of this group in the order of the catalogue. */
        public List<PatternTolerance> tolerances() {
            List<PatternTolerance> found = new ArrayList<>();
            for (PatternTolerance tolerance : PatternTolerance.values()) if (tolerance.group == this) found.add(tolerance);
            return found;
        }
    }

    /** What the number counts; the label stands behind it. */
    public enum Unit {
        CANDLES("Kerzen", 1),
        COUNT("", 1),
        PERCENT("%", 1),
        SWITCH("", 1),
        SHARE("% der Kerzen", 100),
        AVERAGE_BODIES("% des durchschnittlichen Körpers", 100),
        AVERAGE_RANGES("% der durchschnittlichen Spanne", 100),
        CANDLE("% der Kerze", 100),
        HEIGHT("% der Höhe", 100),
        SWING("% des vorigen", 100),
        OPENING("% des Anfangs", 100),
        POLE("% des Masts", 100),
        CUP("% der Tiefe", 100);

        private final String label;
        private final int factor;

        Unit(String label, int factor) {
            this.label = label;
            this.factor = factor;
        }

        public String label() {
            return label;
        }

        /** The value is shown multiplied by this. */
        public int factor() {
            return factor;
        }
    }

    private final String id;
    private final Group group;
    private final String label;
    private final Unit unit;
    private final double least;
    private final double most;
    private final double step;
    private final double[] values;
    private final String explanation;

    PatternTolerance(String id, Group group, String label, Unit unit, double least, double most, double step,
                     double loose, double normal, double strict, String explanation) {
        this.id = id;
        this.group = group;
        this.label = label;
        this.unit = unit;
        this.least = least;
        this.most = most;
        this.step = step;
        this.values = new double[] {loose, normal, strict};
        this.explanation = explanation;
    }

    /** Stable key for settings. */
    public String id() {
        return id;
    }

    public Group group() {
        return group;
    }

    /** Name shown to the user. */
    public String label() {
        return label;
    }

    public Unit unit() {
        return unit;
    }

    public double least() {
        return least;
    }

    public double most() {
        return most;
    }

    /** Sensible distance between two values. */
    public double step() {
        return step;
    }

    /** What the value decides, in one or two sentences for the user. */
    public String explanation() {
        return explanation;
    }

    /** A yes or no instead of a number. */
    public boolean isSwitch() {
        return unit == Unit.SWITCH;
    }

    public double value(PatternStrictness strictness) {
        return values[strictness.ordinal()];
    }

    /** The nearest value that is allowed. */
    public double limit(double value) {
        if (Double.isNaN(value)) return value(PatternStrictness.NORMAL);
        return Math.max(least, Math.min(most, value));
    }

    public static Optional<PatternTolerance> byId(String id) {
        for (PatternTolerance tolerance : values()) if (tolerance.id.equals(id)) return Optional.of(tolerance);
        return Optional.empty();
    }
}
