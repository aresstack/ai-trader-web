package com.aresstack.aitrader.analysis.indicator;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The technical indicators the application offers. Each type knows its placement (over the
 * price or in its own pane), its parameters with defaults and ranges, and the reference lines
 * of its pane. Calculation lives behind {@link IndicatorEngine}; no UI type appears here.
 */
public enum IndicatorType {
    SMA("SMA", "Gleitender Durchschnitt", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 20)), new double[0], null),
    EMA("EMA", "Exponentieller Durchschnitt", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 20)), new double[0], null),
    BOLLINGER("Bollinger", "Bollinger-Bänder", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 20),
                    new IndicatorParameter("deviations", "Abweichungen", 0.5, 5, 0.5, 2)), new double[0], null),
    SUPERTREND("Supertrend", "Supertrend", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "ATR-Periode", 10),
                    new IndicatorParameter("multiplier", "Faktor", 1, 10, 0.5, 3)), new double[0], null),
    WMA("WMA", "Gewichteter Durchschnitt", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 14)), new double[0], null,
            "weighted moving average linear"),
    ENVELOPES("ENV", "Envelopes (Hüllkurven)", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 20),
                    new IndicatorParameter("percent", "Abstand in %", 0.1, 20, 0.1, 2)), new double[0], null,
            "envelope hüllkurve prozentband"),
    HIGHEST("Highest", "Höchstkurs der Periode", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 10)), new double[0], null,
            "hoch maximum höchster wert"),
    LOWEST("Lowest", "Tiefstkurs der Periode", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 10)), new double[0], null,
            "tief minimum niedrigster wert"),
    PARABOLIC_SAR("SAR", "Parabolic SAR", IndicatorPlacement.OVERLAY,
            List.of(new IndicatorParameter("step", "Beschleunigung", 0.01, 0.2, 0.01, 0.02),
                    new IndicatorParameter("maximum", "Maximale Beschleunigung", 0.05, 1, 0.05, 0.2)), new double[0], null,
            "psar stop and reverse"),
    WEIGHTED_CLOSE("WTC", "Gewichteter Schlusskurs", IndicatorPlacement.OVERLAY,
            List.of(new IndicatorParameter("weight", "Gewicht des Schlusskurses", 0, 10, 0.5, 2)), new double[0], null,
            "weighted close"),
    PIVOT_POINTS("PPT", "Pivot-Punkte (P, R1, R2, S1, S2)", IndicatorPlacement.OVERLAY, List.of(), new double[0], null,
            "pivot points pivotpunkte widerstand unterstützung resistance support vortag"),
    VOLUME("Vol", "Volumen (Umsatz je Kerze)", IndicatorPlacement.PANE, List.of(), new double[0], null,
            "volume umsatz stück handelsvolumen"),
    RSI("RSI", "Relative-Stärke-Index", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 14), IndicatorParameter.level("upper", "Obere Linie", 0, 100, 1, 70), IndicatorParameter.level("lower", "Untere Linie", 0, 100, 1, 30)),
            new double[] {30, 70}, new double[] {0, 100}),
    MACD("MACD", "MACD", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("fast", "Schnell", 12), IndicatorParameter.period("slow", "Langsam", 26),
                    IndicatorParameter.period("signal", "Signal", 9)), new double[] {0}, null),
    ATR("ATR", "Average True Range", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 14)), new double[0], null),
    ADX("ADX", "Trendstärke (ADX, +DI, -DI)", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 14)), new double[] {25}, new double[] {0, 100}),
    OBV("OBV", "On-Balance-Volumen", IndicatorPlacement.PANE, List.of(), new double[0], null),
    STOCHASTIC_FAST("FSTOC", "Stochastik schnell (%K, %D)", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 10),
                    new IndicatorParameter("signal", "Signal %D", 1, 50, 1, 3), IndicatorParameter.level("upper", "Obere Linie", 0, 100, 1, 80), IndicatorParameter.level("lower", "Untere Linie", 0, 100, 1, 20)),
            new double[] {20, 80}, new double[] {0, 100}, "stochastic oscillator fast"),
    STOCHASTIC_SLOW("SSTOC", "Stochastik langsam (%K, %D)", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 10),
                    new IndicatorParameter("smoothing", "Glättung %K", 1, 50, 1, 3),
                    new IndicatorParameter("signal", "Signal %D", 1, 50, 1, 3), IndicatorParameter.level("upper", "Obere Linie", 0, 100, 1, 80), IndicatorParameter.level("lower", "Untere Linie", 0, 100, 1, 20)),
            new double[] {20, 80}, new double[] {0, 100}, "stochastic oscillator slow"),
    CCI("CCI", "Commodity Channel Index", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 20), IndicatorParameter.level("upper", "Obere Linie", -500, 500, 5, 100), IndicatorParameter.level("lower", "Untere Linie", -500, 500, 5, -100)),
            new double[] {-100, 100}, null),
    AROON("Aroon", "Aroon Up/Down", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 25)), new double[] {30, 70}, new double[] {0, 100}),
    MOMENTUM("MOM", "Momentum", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 14)), new double[] {0}, null),
    ROC("ROC", "Rate of Change (%)", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 12)), new double[] {0}, null,
            "änderungsrate prozent"),
    WILLIAMS_R("%R", "Williams %R", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 10), IndicatorParameter.level("upper", "Obere Linie", -100, 0, 1, -20), IndicatorParameter.level("lower", "Untere Linie", -100, 0, 1, -80)),
            new double[] {-80, -20}, new double[] {-100, 0},
            "wpr williams percent range"),
    DMI("DMI", "Directional Movement Index (DX, +DI, -DI)", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 14)), new double[] {25}, new double[] {0, 100}),
    STANDARD_DEVIATION("StdAbw", "Standardabweichung", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 10),
                    new IndicatorParameter("deviations", "Faktor", 0.5, 5, 0.5, 1)), new double[0], null,
            "standard deviation stdev sigma"),
    HISTORICAL_VOLATILITY("SHV", "Historische Volatilität (%)", IndicatorPlacement.PANE,
            List.of(new IndicatorParameter("period", "Periode", 3, 500, 1, 20)), new double[0], null,
            "simple historical volatility volatilität"),
    ACCUMULATION_DISTRIBUTION("ADL", "Accumulation/Distribution Line", IndicatorPlacement.PANE, List.of(),
            new double[0], null, "akkumulation distribution volumen"),
    AD_OSCILLATOR("ADO", "Accumulation/Distribution Oscillator", IndicatorPlacement.PANE, List.of(),
            new double[] {0.5}, new double[] {0, 1}, "akkumulation distribution"),
    TREND_DETECTION("TDI", "Trend Detection Index (TDI, TD)", IndicatorPlacement.PANE,
            List.of(new IndicatorParameter("period", "Periode", 1, 250, 1, 20)), new double[] {0}, null,
            "trend detection index trenderkennung richtung"),
    TRADERS_DYNAMIC("TDYN", "Traders Dynamic Index", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("rsi", "RSI-Periode", 13),
                    new IndicatorParameter("price", "Kurslinie", 1, 50, 1, 2),
                    new IndicatorParameter("signal", "Signallinie", 1, 100, 1, 7),
                    IndicatorParameter.period("band", "Bandperiode", 34),
                    new IndicatorParameter("deviations", "Abweichungen", 0.5, 5, 0.0005, 1.6185)),
            new double[] {32, 50, 68}, new double[] {0, 100},
            "traders dynamic index tdi rsi volatilitätsband marktbasis"),
    // Company figures per fiscal year as the provider states them; see FundamentalIndicators.
    FUND_REVENUE("Umsatz", "Umsatz je Geschäftsjahr", IndicatorPlacement.PANE, List.of(), new double[0], null,
            "kennzahl fundamental fundamentaldaten revenue sales erlöse"),
    FUND_NET_INCOME("Gewinn", "Jahresüberschuss je Geschäftsjahr", IndicatorPlacement.PANE, List.of(), new double[] {0}, null,
            "kennzahl fundamental fundamentaldaten ergebnis net income jahresüberschuss"),
    FUND_EPS("EPS", "Ergebnis je Aktie", IndicatorPlacement.PANE, List.of(), new double[] {0}, null,
            "kennzahl fundamental fundamentaldaten gewinn je aktie earnings per share"),
    FUND_DIVIDEND("Div", "Dividende je Aktie", IndicatorPlacement.PANE, List.of(), new double[0], null,
            "kennzahl fundamental fundamentaldaten ausschüttung dividend"),
    FUND_DIVIDEND_YIELD("DivR", "Dividendenrendite (%)", IndicatorPlacement.PANE, List.of(), new double[0], null,
            "kennzahl fundamental fundamentaldaten dividend yield"),
    FUND_PE("KGV", "Kurs-Gewinn-Verhältnis", IndicatorPlacement.PANE, List.of(), new double[0], null,
            "kennzahl fundamental fundamentaldaten bewertung price earnings pe"),
    FUND_PB("KBV", "Kurs-Buchwert-Verhältnis", IndicatorPlacement.PANE, List.of(), new double[0], null,
            "kennzahl fundamental fundamentaldaten bewertung price book pb"),
    FUND_PS("KUV", "Kurs-Umsatz-Verhältnis", IndicatorPlacement.PANE, List.of(), new double[0], null,
            "kennzahl fundamental fundamentaldaten bewertung price sales ps"),
    FUND_EQUITY_RATIO("EKQ", "Eigenkapitalquote (%)", IndicatorPlacement.PANE, List.of(), new double[0], null,
            "kennzahl fundamental fundamentaldaten bilanz equity ratio"),
    FUND_CASH_FLOW("CF", "Cashflow je Geschäftsjahr", IndicatorPlacement.PANE, List.of(), new double[] {0}, null,
            "kennzahl fundamental fundamentaldaten cash flow");

    private final String shortName;
    private final String label;
    private final IndicatorPlacement placement;
    private final List<IndicatorParameter> parameters;
    private final double[] guides;
    private final double[] fixedRange;
    private final String keywords;

    IndicatorType(String shortName, String label, IndicatorPlacement placement, List<IndicatorParameter> parameters,
                  double[] guides, double[] fixedRange) {
        this(shortName, label, placement, parameters, guides, fixedRange, "");
    }

    IndicatorType(String shortName, String label, IndicatorPlacement placement, List<IndicatorParameter> parameters,
                  double[] guides, double[] fixedRange, String keywords) {
        this.keywords = keywords;
        this.shortName = shortName;
        this.label = label;
        this.placement = placement;
        this.parameters = parameters;
        this.guides = guides;
        this.fixedRange = fixedRange;
    }

    public String shortName() {
        return shortName;
    }

    public String label() {
        return label;
    }

    public IndicatorPlacement placement() {
        return placement;
    }

    public List<IndicatorParameter> parameters() {
        return parameters;
    }

    public Optional<IndicatorParameter> parameter(String key) {
        return parameters.stream().filter(parameter -> parameter.key().equals(key)).findFirst();
    }

    /** Further search terms, e.g. the English name, so the catalogue finds "stochastic" as well. */
    public String keywords() {
        return keywords;
    }

    /** Horizontal reference lines of the pane, e.g. 30 and 70 for the RSI. */
    public double[] guides() {
        return guides.clone();
    }

    /** Fixed value range of the pane, e.g. 0 to 100; null scales to the visible values. */
    public double[] fixedRange() {
        return fixedRange == null ? null : fixedRange.clone();
    }

    /**
     * True where the values come from whole trading days, whatever the chart's interval: the
     * caller hands the daily candles in through {@link IndicatorContext}.
     */
    public boolean needsDailyCandles() {
        return this == PIVOT_POINTS;
    }

    /**
     * True for a company figure: its values come from the provider's fiscal-year statements,
     * handed in through {@link IndicatorContext}, not from the candles.
     */
    public boolean fundamental() {
        return name().startsWith("FUND_");
    }

    /** Stable lower-case identifier for commands, e.g. {@code "rsi"}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<IndicatorType> parse(String text) {
        if (text == null) return Optional.empty();
        for (IndicatorType type : values()) {
            if (type.name().equalsIgnoreCase(text) || type.shortName.equalsIgnoreCase(text)) return Optional.of(type);
        }
        return Optional.empty();
    }
}
