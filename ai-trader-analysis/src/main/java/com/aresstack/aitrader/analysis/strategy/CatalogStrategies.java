package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition.Kind;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The chart strategies of the catalogue as definitions: one entry and one exit strategy per rule,
 * both on the same parameters. The entry buys on the rule's upward signal; its downward signal only
 * ever gets out of a purchase, nothing here bets on falling prices. Every default is the commonly
 * published setting of the rule and a test parameter, not a recommendation.
 */
final class CatalogStrategies {
    static final int RULE_VERSION = 1;

    /** @param sellingParameters the parameters that matter for the exit strategy */
    private record Entry(String id, String name, String description, String buyRule, String sellRule, List<StrategyParameter> parameters,
                         List<StrategyParameter> sellingParameters, String requiredData, Function<Run, CatalogRules.Marks> rule) {
        Entry(String id, String name, String description, String buyRule, String sellRule, List<StrategyParameter> parameters,
              String requiredData, Function<Run, CatalogRules.Marks> rule) {
            this(id, name, description, buyRule, sellRule, parameters, parameters, requiredData, rule);
        }
    }

    private static final StrategyParameter VALID_BARS = p("validBars", "Signal gültig für", "1", "20", "1", "1", "Kerzen");

    private CatalogStrategies() {
    }

    private static StrategyParameter p(String key, String label, String min, String max, String step, String value, String unit) {
        return new StrategyParameter(key, label, new BigDecimal(min), new BigDecimal(max), new BigDecimal(step), new BigDecimal(value), unit);
    }

    private static StrategyParameter period(String key, String label, String value) {
        return p(key, label, "2", "500", "1", value, "Kerzen");
    }

    private static final List<Entry> ENTRIES = List.of(
            new Entry(CatalogStrategyIds.BAR_UP_DOWN, "Bar Up/Down", "Einzelne Kerze mit Kurslücke in ihrer Richtung.",
                    "Kerze schließt über ihrer Eröffnung und eröffnet über dem Vorschluss.",
                    "Kerze schließt unter ihrer Eröffnung und eröffnet unter dem Vorschluss.", List.of(),
                    "2 abgeschlossene Kerzen", CatalogRules::barUpDown),
            new Entry(CatalogStrategyIds.BOLLINGER_DIRECTED, "Bollinger Bands Directed", "Rückkehr ins Bollinger-Band mit wählbarer Richtung.",
                    "Schluss unter dem unteren Band, danach Schluss wieder darüber.",
                    "Schluss über dem oberen Band, danach Schluss wieder darunter.",
                    List.of(period("period", "Bollinger-Periode", "20"), p("deviations", "Standardabweichungen", "0.5", "5", "0.5", "2", "")),
                    "21 abgeschlossene Kerzen", CatalogRules::bollingerDirected),
            new Entry(CatalogStrategyIds.CONSECUTIVE_UP_DOWN, "Consecutive Up/Down", "Folge steigender oder fallender Schlusskurse.",
                    "Die eingestellte Zahl steigender Schlusskurse in Folge ist erreicht.",
                    "Die eingestellte Zahl fallender Schlusskurse in Folge ist erreicht.",
                    List.of(p("upBars", "Steigende Schlusskurse", "1", "50", "1", "3", "Kerzen"), p("downBars", "Fallende Schlusskurse", "1", "50", "1", "3", "Kerzen")),
                    "4 abgeschlossene Kerzen", CatalogRules::consecutive),
            new Entry(CatalogStrategyIds.INSIDE_BAR, "Inside Bar", "Kerze vollständig innerhalb der Vorkerze.",
                    "Hoch unter dem Vorhoch, Tief über dem Vortief, Schluss über der Eröffnung.",
                    "Hoch unter dem Vorhoch, Tief über dem Vortief, Schluss unter der Eröffnung.", List.of(),
                    "2 abgeschlossene Kerzen", CatalogRules::insideBar),
            new Entry(CatalogStrategyIds.KELTNER_CHANNELS, "Keltner Channels", "Ausbruch aus dem Kanal um den exponentiellen Durchschnitt, Breite als Vielfaches der ATR.",
                    "Schluss kreuzt den oberen Kanal nach oben.", "Schluss kreuzt den unteren Kanal nach unten.",
                    List.of(period("emaPeriod", "EMA-Periode", "20"), period("atrPeriod", "ATR-Periode", "10"), p("multiple", "Kanalbreite", "0.1", "10", "0.1", "2", "ATR")),
                    "21 abgeschlossene Kerzen", CatalogRules::keltner),
            new Entry(CatalogStrategyIds.MACD, "MACD", "Kreuzen der MACD-Linie mit ihrer Signallinie.",
                    "MACD kreuzt die Signallinie nach oben.", "MACD kreuzt die Signallinie nach unten.",
                    List.of(period("fast", "Schnelle Periode", "12"), period("slow", "Langsame Periode", "26"), period("signal", "Signalperiode", "9")),
                    "35 abgeschlossene Kerzen", CatalogRules::macd),
            new Entry(CatalogStrategyIds.MOMENTUM, "Momentum", "Momentum und dessen Veränderung auf derselben Seite der Nulllinie.",
                    "Momentum über null und höher als auf der Vorkerze; gemeldet wird der Beginn.",
                    "Momentum unter null und tiefer als auf der Vorkerze; gemeldet wird der Beginn.",
                    List.of(period("period", "Momentum-Periode", "12")), "14 abgeschlossene Kerzen", CatalogRules::momentum),
            new Entry(CatalogStrategyIds.MA_CROSSOVER, "Moving Average Crossover", "Kurs kreuzt seinen gleitenden Durchschnitt.",
                    "Schluss wechselt über den Durchschnitt und bleibt für die Bestätigungskerzen darüber.",
                    "Schluss wechselt unter den Durchschnitt und bleibt für die Bestätigungskerzen darunter.",
                    List.of(period("period", "Durchschnitt", "9"), p("confirmBars", "Bestätigungskerzen", "1", "20", "1", "1", "Kerzen")),
                    "10 abgeschlossene Kerzen", CatalogRules::maCrossover),
            new Entry(CatalogStrategyIds.OUTSIDE_BAR, "Outside Bar", "Kerze umschließt die Vorkerze.",
                    "Hoch über dem Vorhoch, Tief unter dem Vortief, Schluss über der Eröffnung.",
                    "Hoch über dem Vorhoch, Tief unter dem Vortief, Schluss unter der Eröffnung.", List.of(),
                    "2 abgeschlossene Kerzen", CatalogRules::outsideBar),
            new Entry(CatalogStrategyIds.PARABOLIC_SAR, "Parabolic SAR", "Seitenwechsel des Parabolic SAR.",
                    "Der SAR wechselt von über dem Schluss auf unter den Schluss.", "Der SAR wechselt von unter dem Schluss auf über den Schluss.",
                    List.of(p("step", "Beschleunigung", "0.01", "0.2", "0.01", "0.02", ""), p("maximum", "Höchste Beschleunigung", "0.05", "1", "0.05", "0.2", "")),
                    "5 abgeschlossene Kerzen", CatalogRules::parabolicSar),
            new Entry(CatalogStrategyIds.PIVOT_EXTENSION, "Pivot Extension", "Einstieg an bestätigten Tief- und Hochpunkten.",
                    "Ein Tiefpunkt ist durch die eingestellte Zahl höherer Tiefs rechts bestätigt.",
                    "Ein Hochpunkt ist durch die eingestellte Zahl niedrigerer Hochs rechts bestätigt.",
                    List.of(p("leftBars", "Kerzen links", "1", "50", "1", "4", "Kerzen"), p("rightBars", "Kerzen rechts", "1", "50", "1", "2", "Kerzen")),
                    "7 abgeschlossene Kerzen", CatalogRules::pivotExtension),
            new Entry(CatalogStrategyIds.PIVOT_REVERSAL, "Pivot Reversal", "Ausbruch über den letzten bestätigten Hochpunkt oder unter den letzten Tiefpunkt.",
                    "Erster Schluss über dem zuletzt bestätigten Hochpunkt.", "Erster Schluss unter dem zuletzt bestätigten Tiefpunkt.",
                    List.of(p("leftBars", "Kerzen links", "1", "50", "1", "4", "Kerzen"), p("rightBars", "Kerzen rechts", "1", "50", "1", "2", "Kerzen")),
                    "8 abgeschlossene Kerzen", CatalogRules::pivotReversal),
            new Entry(CatalogStrategyIds.PRICE_CHANNEL, "Price Channel", "Ausbruch aus dem Hoch und Tief der letzten Kerzen (Donchian-Kanal).",
                    "Schluss über dem höchsten Hoch der vorangegangenen Kerzen; gemeldet wird der Beginn.",
                    "Schluss unter dem tiefsten Tief der vorangegangenen Kerzen; gemeldet wird der Beginn.",
                    List.of(period("period", "Kanallänge", "20")), "21 abgeschlossene Kerzen", CatalogRules::priceChannel),
            new Entry(CatalogStrategyIds.RSI, "RSI", "Verlassen der überverkauften oder überkauften Zone des RSI.",
                    "RSI kreuzt die untere Schwelle nach oben.", "RSI kreuzt die obere Schwelle nach unten.",
                    List.of(period("period", "RSI-Periode", "14"), p("oversold", "Untere Schwelle", "1", "50", "1", "30", ""), p("overbought", "Obere Schwelle", "50", "99", "1", "70", "")),
                    "16 abgeschlossene Kerzen", CatalogRules::rsi),
            new Entry(CatalogStrategyIds.STOCHASTIC_SLOW, "Stochastic Slow", "Kreuzen von %K und %D in den Extremzonen der langsamen Stochastik.",
                    "%K kreuzt %D nach oben, während %K unter der unteren Schwelle liegt.", "%K kreuzt %D nach unten, während %K über der oberen Schwelle liegt.",
                    List.of(period("period", "Stochastik-Periode", "14"), p("smoothing", "Glättung %K", "1", "50", "1", "3", "Kerzen"), p("signal", "Signal %D", "1", "50", "1", "3", "Kerzen"),
                            p("oversold", "Untere Schwelle", "1", "50", "1", "20", ""), p("overbought", "Obere Schwelle", "50", "99", "1", "80", "")),
                    "20 abgeschlossene Kerzen", CatalogRules::stochasticSlow),
            new Entry(CatalogStrategyIds.SUPERTREND, "Supertrend", "Richtungswechsel des Supertrend.",
                    "Der Supertrend wechselt vom Abwärtstrend in den Aufwärtstrend.", "Der Supertrend wechselt vom Aufwärtstrend in den Abwärtstrend.",
                    List.of(period("period", "ATR-Periode", "10"), p("multiplier", "Faktor", "1", "10", "0.5", "3", "ATR")),
                    "12 abgeschlossene Kerzen", CatalogRules::supertrend),
            new Entry(CatalogStrategyIds.TWO_MA_CROSSOVER, "Two Moving Averages Crossover", "Schneller kreuzt langsamen gleitenden Durchschnitt.",
                    "Der schnelle Durchschnitt kreuzt den langsamen nach oben.", "Der schnelle Durchschnitt kreuzt den langsamen nach unten.",
                    List.of(period("fast", "Schneller Durchschnitt", "9"), period("slow", "Langsamer Durchschnitt", "21")),
                    "22 abgeschlossene Kerzen", CatalogRules::twoMaCrossover),
            new Entry(CatalogStrategyIds.VOLATILITY_EXPANSION, "Volatility Expansion-Close", "Schluss weit vom Vorschluss entfernt, gemessen an der ATR.",
                    "Schluss liegt um mehr als das ATR-Vielfache über dem Vorschluss.", "Schluss liegt um mehr als das ATR-Vielfache unter dem Vorschluss.",
                    List.of(period("atrPeriod", "ATR-Periode", "5"), p("multiple", "Abstand", "0.1", "10", "0.05", "0.75", "ATR")),
                    "7 abgeschlossene Kerzen", CatalogRules::volatilityExpansion),
            new Entry(CatalogStrategyIds.CANDLE_PATTERNS, "Candlestick Patterns",
                    "Die Kerzenmuster, die auch im Chart markiert sind. Einzelne Kerzen, die alle paar Tage vorkommen, zählen nur, wenn man sie auswählt.",
                    "Ein Kaufmuster aus einer bis fünf Kerzen ist vollständig und dieselbe Kerze zeigt kein Verkaufsmuster.",
                    "Ein Verkaufsmuster aus einer bis fünf Kerzen ist vollständig und dieselbe Kerze zeigt kein Kaufmuster.",
                    PatternSignals.parameters(PatternCategory.CANDLE), PatternSignals.sellingParameters(PatternCategory.CANDLE),
                    PatternSignals.CANDLES_NEEDED + " abgeschlossene Kerzen", PatternSignals::candles),
            new Entry(CatalogStrategyIds.CHART_PATTERNS, "Chart Patterns",
                    "Die Formationen, die auch im Chart markiert sind, zum Beispiel Doppelboden, Dreieck und Flagge.",
                    "Der Kurs schließt über der Linie, die das Muster nach oben begrenzt.",
                    "Der Kurs schließt unter der Linie, die das Muster nach unten begrenzt.",
                    PatternSignals.parameters(PatternCategory.CHART), PatternSignals.sellingParameters(PatternCategory.CHART),
                    PatternSignals.FORMATION_NEEDED + " abgeschlossene Kerzen", PatternSignals::formations));

    static List<StrategyDefinition> definitions() {
        List<StrategyDefinition> all = new ArrayList<>();
        for (Entry entry : ENTRIES) {
            int number = CatalogStrategyIds.number(entry.id());
            List<StrategyParameter> entryParameters = new ArrayList<>(entry.parameters());
            entryParameters.add(VALID_BARS);
            all.add(StrategyNames.plain(new StrategyDefinition(entry.id(), "K" + number + " " + entry.name(), Kind.ENTRY, RULE_VERSION,
                    entry.description() + " Entschieden wird am Schluss der Kerze.",
                    entry.buyRule(), "Gegensignal: " + entry.sellRule(), entryParameters, List.of(entry.requiredData()), List.of(37))));
        }
        for (Entry entry : ENTRIES) {
            int number = CatalogStrategyIds.number(entry.id());
            all.add(StrategyNames.plain(new StrategyDefinition(CatalogStrategyIds.exitOf(entry.id()), "K" + number + " " + entry.name() + " (Ausstieg)",
                    Kind.EXIT, RULE_VERSION,
                    "Verkauft beim Gegensignal von „" + StrategyNames.of(entry.id()).name() + "“. Mit jeder Kaufstrategie kombinierbar.",
                    "", "Erstes Mal nach dem Kauf: " + entry.sellRule(), entry.sellingParameters(),
                    List.of("offene Position", entry.requiredData()), List.of(37))));
        }
        return all;
    }

    static Map<String, Consumer<Run>> rules() {
        Map<String, Consumer<Run>> rules = new LinkedHashMap<>();
        for (Entry entry : ENTRIES) {
            rules.put(entry.id(), run -> CatalogRules.entry(run, entry.rule()));
            rules.put(CatalogStrategyIds.exitOf(entry.id()), run -> CatalogRules.exit(run, entry.rule()));
        }
        return rules;
    }
}
