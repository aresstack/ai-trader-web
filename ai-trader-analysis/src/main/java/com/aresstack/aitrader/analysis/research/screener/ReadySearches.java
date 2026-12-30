package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.Condition.PatternSeen;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

/** The searches everybody starts with. Made for someone who buys rising prices only and likes to buy them cheaper. */
public final class ReadySearches {
    static final IndicatorSpec LONG_TREND = IndicatorSpec.of(IndicatorType.SMA).with("period", 200);
    static final IndicatorSpec RSI = IndicatorSpec.of(IndicatorType.RSI).with("period", 14);

    public static final StockSearch PULLBACK = new StockSearch("pullback", "Rücksetzer im Aufwärtstrend",
            "Aktien, die seit Monaten steigen und gerade 5 bis 12 % unter ihrem letzten Hoch stehen. Der Trend heißt hier: Der Kurs liegt über der 200-Tage-Linie, und die steigt.",
            List.of(Comparison.above(Operand.of(Measure.PRICE), Operand.of(LONG_TREND)), Comparison.rising(Operand.of(LONG_TREND), 20),
                    Comparison.between(Operand.of(Measure.FROM_HIGH), -12, -5), Comparison.below(Operand.of(RSI), Operand.of(45))),
            Operand.of(RSI), false);
    public static final StockSearch FALLEN = new StockSearch("fallen", "Stark gefallen",
            "Aktien, die am letzten Handelstag mindestens 4 % verloren haben, die größten Verlierer zuerst.",
            List.of(Comparison.below(Operand.of(Measure.CHANGE), Operand.of(-4))), Operand.of(Measure.CHANGE), false);
    public static final StockSearch OVERSOLD = new StockSearch("oversold", "Überverkauft",
            "Aktien, die in kurzer Zeit fast nur gefallen sind: Der RSI über 14 Tage liegt höchstens bei 30. Oft folgt eine Erholung, aber nicht immer.",
            List.of(Comparison.below(Operand.of(RSI), Operand.of(30))), Operand.of(RSI), false);
    public static final StockSearch YEAR_LOW = new StockSearch("year-low", "Nahe am Jahrestief",
            "Aktien, die höchstens 5 % über ihrem tiefsten Kurs der letzten zwölf Monate stehen.",
            List.of(Comparison.below(Operand.of(Measure.FROM_YEAR_LOW), Operand.of(5))), Operand.of(Measure.FROM_YEAR_LOW), false);
    public static final StockSearch NEW_HIGH = new StockSearch("new-high", "Neues Jahreshoch",
            "Aktien, die in den letzten drei Handelstagen so viel gekostet haben wie seit einem Jahr nicht.",
            List.of(Comparison.below(Operand.of(Measure.DAYS_SINCE_YEAR_HIGH), Operand.of(2))), Operand.of(Measure.CHANGE_MONTH), true);
    public static final StockSearch BUSY = new StockSearch("busy", "Ungewöhnlich viel Umsatz",
            "Aktien, von denen mindestens zweieinhalbmal so viele Stücke gehandelt wurden wie an einem gewöhnlichen Tag. Meistens steckt eine Nachricht dahinter.",
            List.of(Comparison.above(Operand.of(Measure.VOLUME_RATIO), Operand.of(2.5))), Operand.of(Measure.VOLUME_RATIO), true);
    public static final StockSearch PATTERN = new StockSearch("pattern", "Muster erkannt",
            "Aktien mit einem Chartmuster, das üblicherweise für steigende Kurse steht und in den letzten fünf Handelstagen bestätigt wurde, zum Beispiel ein Doppelboden.",
            List.of(new PatternSeen(EnumSet.copyOf(PatternKind.of(PatternCategory.CHART)), PatternDirection.BULLISH, 5)), null, true);
    public static final StockSearch EARNINGS = new StockSearch("earnings", "Quartalszahlen diese Woche",
            "Unternehmen, die in den nächsten sieben Tagen Zahlen vorlegen. Danach springt der Kurs oft deutlich, nach oben oder nach unten.",
            List.of(Comparison.between(Operand.of(Measure.EARNINGS_IN), 0, 7)), Operand.of(Measure.EARNINGS_IN), false);
    public static final StockSearch DIVIDEND = new StockSearch("dividend", "Hohe Dividende",
            "Aktien, die in den letzten zwölf Monaten mindestens 4 % ihres heutigen Kurses als Dividende gezahlt haben.",
            List.of(Comparison.above(Operand.of(Measure.DIVIDEND_YIELD), Operand.of(4))), Operand.of(Measure.DIVIDEND_YIELD), true);

    private static final List<StockSearch> ALL = List.of(PULLBACK, FALLEN, OVERSOLD, YEAR_LOW, NEW_HIGH, BUSY, PATTERN, EARNINGS, DIVIDEND);

    private ReadySearches() {
    }

    /** In the order they are offered. */
    public static List<StockSearch> all() {
        return ALL;
    }

    public static Optional<StockSearch> find(String id) {
        return ALL.stream().filter(search -> search.id().equals(id)).findFirst();
    }
}
