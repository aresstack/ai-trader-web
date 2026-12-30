package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the strategies are called on screen: a name and one sentence without a code or a technical
 * term. The names the catalogue is known by among traders stay as the {@linkplain
 * StrategyDefinition#code() code}, for a tooltip. All of them stand here, so they read alike.
 */
final class StrategyNames {
    /** @param summary one sentence, starting with what the strategy does: buys, sells, warns */
    record Plain(String name, String summary) {
    }

    private static final Map<String, Plain> ALL = new LinkedHashMap<>();

    static {
        put(StrategyIds.S1_EVENT_REBOUND, "Erholung nach einer Nachricht", "Kauft, wenn eine Aktie nach einer Nachricht gefallen ist und sich fängt.");
        put(StrategyIds.S2_TREND_PULLBACK, "Rücksetzer im Aufwärtstrend", "Kauft, wenn eine steigende Aktie kurz schwächelt.");
        put(StrategyIds.S3_BAND_REVERSION, "Zurück in die übliche Spanne", "Kauft, wenn der Kurs ungewöhnlich tief gefallen ist und sich fängt.");
        put(StrategyIds.S4_BREAKOUT_RETEST, "Ausbruch mit zweitem Anlauf", "Kauft, wenn der Kurs ein altes Hoch überwindet und sich darüber hält.");
        put(StrategyIds.S5_ENTRY_COMPARISON, "Sofort kaufen oder warten?", "Vergleicht drei Wege in dieselbe Idee: sofort, nach einer Bestätigung oder nach einem Rücklauf.");

        put(StrategyIds.E1_PARTIAL_PROFIT, "Einen Teil verkaufen", "Verkauft am ersten Ziel einen Teil und lässt den Rest laufen.");
        put(StrategyIds.E2_FAILED_BREAKOUT, "Zweiter Anlauf gescheitert", "Warnt, wenn der Kurs zweimal am selben Hoch abprallt.");
        put(StrategyIds.E3_NECKLINE_BREAK, "Doppeltes Hoch bestätigt", "Verkauft, wenn der Kurs nach zwei Hochs unter das Tief dazwischen fällt.");
        put(StrategyIds.E4_MONEY_STOP, "Höchstverlust in Euro", "Verkauft, sobald die Position einen festen Betrag verloren hat.");
        put(StrategyIds.E4_PERCENT_STOP, "Höchstverlust in Prozent", "Verkauft, sobald die Position um einen festen Anteil gefallen ist.");
        put(StrategyIds.E4_SWING_LOW, "Stopp unter dem letzten Tief", "Verkauft, wenn der Kurs unter seinem letzten deutlichen Tief schließt.");
        put(StrategyIds.E4_ATR_TRAIL, "Mitwandernder Stopp", "Verkauft, wenn der Kurs vom Höchststand weiter zurückfällt als sonst üblich.");
        put(StrategyIds.E4_TIME_REVIEW, "Erinnerung, wenn nichts passiert", "Erinnert ans Nachsehen, wenn der Kurs nach einigen Tagen nicht gestiegen ist.");
        put(StrategyIds.E4_TIME_EXIT, "Raus, wenn nichts passiert", "Verkauft, wenn der Kurs nach einigen Tagen nicht gestiegen ist.");
        put(StrategyIds.E5_THESIS_AND_DEADLINE, "Idee überholt oder Zeit abgelaufen", "Verkauft, wenn die Idee widerlegt, die Frist vorbei oder die Haltedauer erreicht ist.");
        put(StrategyIds.E6_PRIORITY, "Welcher Ausstieg zuerst gilt", "Prüft alle Ausstiege des Plans und nennt den wichtigsten zuerst.");

        pair(CatalogStrategyIds.BAR_UP_DOWN,
                "Kurslücke nach oben", "Kauft, wenn der Kurs höher eröffnet, als er gestern schloss, und weiter steigt.",
                "Kurslücke nach unten", "Verkauft, wenn der Kurs tiefer eröffnet, als er gestern schloss, und weiter fällt.");
        pair(CatalogStrategyIds.BOLLINGER_DIRECTED,
                "Von unten zurück in die Spanne", "Kauft, wenn der Kurs unter seiner üblichen Spanne lag und zurückkehrt.",
                "Von oben zurück in die Spanne", "Verkauft, wenn der Kurs über seiner üblichen Spanne lag und zurückkehrt.");
        pair(CatalogStrategyIds.CONSECUTIVE_UP_DOWN,
                "Mehrere Tage im Plus", "Kauft nach drei steigenden Schlusskursen hintereinander.",
                "Mehrere Tage im Minus", "Verkauft nach drei fallenden Schlusskursen hintereinander.");
        pair(CatalogStrategyIds.INSIDE_BAR,
                "Ruhiger Tag mit gutem Ende", "Kauft, wenn ein Tag ganz in der Spanne des Vortags bleibt und im Plus schließt.",
                "Ruhiger Tag mit schwachem Ende", "Verkauft, wenn ein Tag ganz in der Spanne des Vortags bleibt und im Minus schließt.");
        pair(CatalogStrategyIds.KELTNER_CHANNELS,
                "Über die übliche Spanne hinaus", "Kauft, wenn der Kurs stärker steigt, als er sonst schwankt.",
                "Unter die übliche Spanne gefallen", "Verkauft, wenn der Kurs stärker fällt, als er sonst schwankt.");
        pair(CatalogStrategyIds.MACD,
                "Schwung dreht nach oben", "Kauft, wenn der Kurs nach einer schwachen Phase wieder Fahrt aufnimmt.",
                "Schwung dreht nach unten", "Verkauft, wenn der Kurs nach einer starken Phase an Fahrt verliert.");
        pair(CatalogStrategyIds.MOMENTUM,
                "Kurs gewinnt an Fahrt", "Kauft, wenn der Kurs über dem Stand von vor zwölf Tagen liegt und schneller steigt.",
                "Kurs verliert an Fahrt", "Verkauft, wenn der Kurs unter dem Stand von vor zwölf Tagen liegt und schneller fällt.");
        pair(CatalogStrategyIds.MA_CROSSOVER,
                "Kurs über seinem Durchschnitt", "Kauft, wenn der Kurs über den Durchschnitt der letzten neun Tage steigt.",
                "Kurs unter seinem Durchschnitt", "Verkauft, wenn der Kurs unter den Durchschnitt der letzten neun Tage fällt.");
        pair(CatalogStrategyIds.OUTSIDE_BAR,
                "Bewegter Tag mit gutem Ende", "Kauft, wenn ein Tag über und unter den Vortag hinausging und im Plus schließt.",
                "Bewegter Tag mit schwachem Ende", "Verkauft, wenn ein Tag über und unter den Vortag hinausging und im Minus schließt.");
        pair(CatalogStrategyIds.PARABOLIC_SAR,
                "Mitlaufende Linie überholt", "Kauft, wenn der Kurs die Linie überholt, die ihm bisher von oben folgte.",
                "Mitlaufende Linie gebrochen", "Verkauft, wenn der Kurs unter die Linie fällt, die ihm bisher von unten folgte.");
        pair(CatalogStrategyIds.PIVOT_EXTENSION,
                "Boden erkannt", "Kauft, sobald nach einem Tief zwei Tage mit höheren Tiefs folgen.",
                "Gipfel erkannt", "Verkauft, sobald nach einem Hoch zwei Tage mit tieferen Hochs folgen.");
        pair(CatalogStrategyIds.PIVOT_REVERSAL,
                "Über das letzte Hoch", "Kauft, wenn der Kurs über seinem letzten deutlichen Hoch schließt.",
                "Unter das letzte Tief", "Verkauft, wenn der Kurs unter seinem letzten deutlichen Tief schließt.");
        pair(CatalogStrategyIds.PRICE_CHANNEL,
                "Neues Hoch der letzten Wochen", "Kauft, wenn der Kurs höher schließt als an den 20 Tagen davor.",
                "Neues Tief der letzten Wochen", "Verkauft, wenn der Kurs tiefer schließt als an den 20 Tagen davor.");
        pair(CatalogStrategyIds.RSI,
                "Stark gefallen und wieder gefragt", "Kauft, wenn ein Wert fast nur noch fiel und die Käufer zurückkommen.",
                "Stark gestiegen und müde", "Verkauft, wenn ein Wert fast nur noch stieg und die Käufer weniger werden.");
        pair(CatalogStrategyIds.STOCHASTIC_SLOW,
                "Dreht am unteren Rand", "Kauft, wenn der Kurs am unteren Rand der letzten Wochen nach oben dreht.",
                "Dreht am oberen Rand", "Verkauft, wenn der Kurs am oberen Rand der letzten Wochen nach unten dreht.");
        pair(CatalogStrategyIds.SUPERTREND,
                "Trend dreht nach oben", "Kauft, wenn ein Abwärtstrend in einen Aufwärtstrend wechselt.",
                "Trend dreht nach unten", "Verkauft, wenn ein Aufwärtstrend in einen Abwärtstrend wechselt.");
        pair(CatalogStrategyIds.TWO_MA_CROSSOVER,
                "Kurzer Schnitt über langem", "Kauft, wenn der Schnitt der letzten 9 Tage über den der letzten 21 Tage steigt.",
                "Kurzer Schnitt unter langem", "Verkauft, wenn der Schnitt der letzten 9 Tage unter den der letzten 21 Tage fällt.");
        pair(CatalogStrategyIds.VOLATILITY_EXPANSION,
                "Großer Sprung nach oben", "Kauft, wenn der Kurs an einem Tag ungewöhnlich stark steigt.",
                "Großer Sprung nach unten", "Verkauft, wenn der Kurs an einem Tag ungewöhnlich stark fällt.");
        pair(CatalogStrategyIds.CANDLE_PATTERNS,
                "Kaufmuster in den Kerzen", "Kauft, wenn die letzten Tage ein bekanntes Kaufmuster zeigen, etwa einen Hammer.",
                "Verkaufsmuster in den Kerzen", "Verkauft, wenn die letzten Tage ein bekanntes Verkaufsmuster zeigen, etwa einen Shooting Star.");
        pair(CatalogStrategyIds.CHART_PATTERNS,
                "Kaufmuster im Kursverlauf", "Kauft, wenn der Kurs ein Muster aus mehreren Wochen nach oben verlässt, etwa einen Doppelboden.",
                "Verkaufsmuster im Kursverlauf", "Verkauft, wenn der Kurs ein Muster aus mehreren Wochen nach unten verlässt, etwa ein Doppeltop.");
    }

    private StrategyNames() {
    }

    private static void put(String id, String name, String summary) {
        ALL.put(id, new Plain(name, summary));
    }

    /** The buying and the selling side of one chart rule. */
    private static void pair(String entryId, String buyName, String buys, String sellName, String sells) {
        put(entryId, buyName, buys);
        put(CatalogStrategyIds.exitOf(entryId), sellName, sells);
    }

    static Plain of(String id) {
        Plain plain = ALL.get(id);
        if (plain == null) throw new IllegalArgumentException("Strategy without a plain name: " + id);
        return plain;
    }

    /** The definition under its plain name; the name it came with becomes the code, "K9 MACD" as "K9 · MACD". */
    static StrategyDefinition plain(StrategyDefinition technical) {
        Plain plain = of(technical.id());
        return new StrategyDefinition(technical.id(), plain.name(), technical.kind(), technical.ruleVersion(), technical.description(),
                technical.entryRule(), technical.exitRule(), technical.parameters(), technical.requiredData(), technical.issues(),
                plain.summary(), technical.name().replaceFirst(" ", " · "));
    }
}
