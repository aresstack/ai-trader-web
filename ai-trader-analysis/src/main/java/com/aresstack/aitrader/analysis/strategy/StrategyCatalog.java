package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.CoverageRow;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition.Kind;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter.Choice;

import java.math.BigDecimal;
import java.util.List;

/**
 * The built-in strategies in words and numbers. Every default is a test parameter that a run
 * records with its version; none is a trading rule or a promise of returns.
 */
final class StrategyCatalog {
    static final int RULE_VERSION = 1;

    private StrategyCatalog() {
    }

    private static StrategyParameter p(String key, String label, String min, String max, String step, String value, String unit) {
        return new StrategyParameter(key, label, new BigDecimal(min), new BigDecimal(max), new BigDecimal(step), new BigDecimal(value), unit);
    }

    private static StrategyParameter offOrOn(String key, String label) {
        return StrategyParameter.choice(key, label, List.of(Choice.of(0, "aus"), Choice.of(1, "an")));
    }

    private static final StrategyParameter VALID_BARS = p("validBars", "Signal gültig für", "1", "20", "1", "1", "Kerzen");
    private static final StrategyParameter ATR_PERIOD = p("atrPeriod", "ATR-Periode", "2", "100", "1", "14", "Kerzen");
    private static final StrategyParameter SWING = p("swingStrength", "Kerzen links und rechts eines Hoch- oder Tiefpunkts", "1", "10", "1", "2", "Kerzen");

    /** The strategies under their plain names, see {@link StrategyNames}; the names below are the ones among traders. */
    static List<StrategyDefinition> definitions() {
        return technical().stream().map(StrategyNames::plain).toList();
    }

    private static List<StrategyDefinition> technical() {
        return List.of(
                new StrategyDefinition(StrategyIds.S1_EVENT_REBOUND, "S1 Ereignis-Rebound", Kind.ENTRY, RULE_VERSION,
                        "Erholung einer Aktie nach einem Ereignis, zu dem eine positive These dokumentiert ist. Eine negative Nachricht allein ist kein Kaufsignal.",
                        "Bei der These das Hoch der letzten abgeschlossenen Kerzen als Referenz fixieren. Fällt ein Schlusskurs um den Mindestrückgang darunter, beginnt die Beobachtung und das Tief wird fortgeschrieben. Erst eine spätere abgeschlossene Kerze über dem Hoch der Vorperiode und über ihrer eigenen Eröffnung bestätigt. Bei widerlegter These oder abgelaufener Frist kein Einstieg.",
                        "", List.of(p("lookback", "Kerzen für das Referenzhoch", "2", "250", "1", "20", "Kerzen"),
                        p("dropPercent", "Mindestrückgang auf Schlusskursbasis", "0.1", "50", "0.1", "2", "%"), VALID_BARS),
                        List.of("Handelsplan mit aktiver Long-These", "20 abgeschlossene Kerzen vor der These"), List.of(37, 50, 60, 53)),
                new StrategyDefinition(StrategyIds.S2_TREND_PULLBACK, "S2 Rücksetzer im Aufwärtstrend", Kind.ENTRY, RULE_VERSION,
                        "Rücksetzer eines Index innerhalb eines übergeordneten Aufwärtstrends. Im Tagesintervall wird die mehrtägige Variante gerechnet; beide sind getrennt auszuwerten.",
                        "Trend: letzter abgeschlossener Tagesschluss über dem EMA und EMA höher als einige Handelstage zuvor. Intraday beginnt die Beobachtung, wenn der Schluss mindestens das ATR-Vielfache unter dem bisherigen Sitzungshoch liegt; bestätigt wird auf einer späteren Kerze, die über dem Hoch der Vorperiode und über ihrer eigenen Eröffnung schließt, zum Sitzungsende verfällt die Beobachtung. Mehrtägig zählt der Abstand zum Hoch der letzten Tage und die Beobachtung verfällt nach einigen Tageskerzen.",
                        "", List.of(p("emaPeriod", "EMA-Periode (Tage)", "5", "250", "1", "50", "Tage"),
                        p("slopeDays", "EMA-Vergleich zurück", "1", "30", "1", "5", "Handelstage"), ATR_PERIOD,
                        p("atrMultiple", "Mindestabstand zum Hoch", "0.1", "10", "0.1", "1", "ATR"),
                        p("swingLookback", "Mehrtägig: Tage für das Hoch", "2", "60", "1", "10", "Tage"),
                        p("maxWatchBars", "Mehrtägig: Beobachtung höchstens", "1", "30", "1", "5", "Tageskerzen"), VALID_BARS),
                        List.of("55 abgeschlossene Tageskerzen", "15 abgeschlossene Kerzen im Signalintervall", "Handelskalender für das Sitzungsende"),
                        List.of(37, 56, 52)),
                new StrategyDefinition(StrategyIds.S3_BAND_REVERSION, "S3 Rückkehr ins Bollinger-Band", Kind.ENTRY, RULE_VERSION,
                        "Statistische Gegenprobe ohne These: Rückkehr ins Bollinger-Band nach einem Schluss darunter. Der RSI ist ein zuschaltbarer Filter und wird in jedem Fall mitgeschrieben.",
                        "Schluss unter dem unteren Band, danach der erste Schluss zurück im Band. Ziel ist das beim Signal fixierte Mittelband.",
                        "", List.of(p("period", "Bollinger-Periode", "5", "200", "1", "20", "Kerzen"),
                        p("deviations", "Standardabweichungen", "0.5", "5", "0.5", "2", ""),
                        offOrOn("useRsi", "RSI-Filter"),
                        p("rsiPeriod", "RSI-Periode", "2", "100", "1", "14", "Kerzen"),
                        p("rsiMax", "RSI höchstens", "1", "99", "1", "30", ""), VALID_BARS),
                        List.of("20 abgeschlossene Kerzen", "mit RSI-Filter 15 abgeschlossene Kerzen"), List.of(37, 57)),
                new StrategyDefinition(StrategyIds.S4_BREAKOUT_RETEST, "S4 Ausbruch mit Rücktest", Kind.ENTRY, RULE_VERSION,
                        "Bestätigter Ausbruch über einen Widerstand statt Einstieg am ersten Hoch.",
                        "Widerstand aus bestätigten Hochpunkten fixieren. Schluss über Widerstand plus ATR-Anteil, danach innerhalb weniger Kerzen ein Rücklauf mit Tief am Niveau und Schluss wieder darüber. Ohne Rücktest kein Signal.",
                        "", List.of(ATR_PERIOD, p("breakoutAtr", "Ausbruch über Widerstand", "0", "5", "0.05", "0.25", "ATR"),
                        p("retestBars", "Rücktest innerhalb von", "1", "30", "1", "5", "Kerzen"),
                        p("retestAtr", "Toleranz des Rücktests", "0", "5", "0.05", "0.25", "ATR"), SWING,
                        p("lookback", "Hochpunkte aus den letzten", "5", "500", "1", "60", "Kerzen"), VALID_BARS),
                        List.of("15 abgeschlossene Kerzen", "mindestens ein bestätigter Hochpunkt"), List.of(37, 58)),
                new StrategyDefinition(StrategyIds.S5_ENTRY_COMPARISON, "S5 Einstiegsvergleich", Kind.COMPARISON, RULE_VERSION,
                        "Drei getrennte Läufe für dieselbe zeitlich fixierte These. Ausgebliebene Signale und entgangene Bewegungen werden mitgezählt.",
                        "Einstieg zum ersten ausführbaren Kurs nach der These, nach Chartbestätigung (Einstiegsstrategie des Plans, sonst „Erholung nach einer Nachricht“ oder „Rücksetzer im Aufwärtstrend“) oder nach Rücktest („Ausbruch mit zweitem Anlauf“).",
                        "", List.of(StrategyParameter.choice("confirmation", "Bestätigung durch",
                                List.of(Choice.of(1, "Erholung nach einer Nachricht"), Choice.of(2, "Rücksetzer im Aufwärtstrend")))),
                        List.of("Handelsplan mit These", "Daten der verglichenen Strategien"), List.of(37)),
                new StrategyDefinition(StrategyIds.E1_PARTIAL_PROFIT, "E1 Teilgewinn", Kind.EXIT, RULE_VERSION,
                        "Teilgewinnmitnahme am ersten Ziel. Stückzahl, Volumen und Gebühren beider Verkäufe prüft die Kostenplanung; die Restplanung beginnt erst nach tatsächlicher Teilausführung.",
                        "", "Schluss erreicht den Einstiegskurs plus Zielabstand: Teilverkauf des angegebenen Anteils vorschlagen.",
                        List.of(p("targetPercent", "Erstes Ziel über Einstieg", "0.1", "500", "0.1", "5", "%"),
                                p("fractionPercent", "Anteil der Stücke", "1", "100", "1", "50", "%")),
                        List.of("offene Position", "Kerzen des gehaltenen Instruments"), List.of(37, 14)),
                new StrategyDefinition(StrategyIds.E2_FAILED_BREAKOUT, "E2 Zweiter gescheiterter Ausbruch", Kind.EXIT, RULE_VERSION,
                        "Warnung, wenn ein zweiter Anlauf auf ein früheres Hoch scheitert.",
                        "", "Zwei bestätigte Hochs (je zwei niedrigere Hochs links und rechts) innerhalb der Toleranz, dazwischen ein Tief deutlich unter dem niedrigeren Hoch; das zweite Hoch schließt zurück unter das erste oder die Bestätigungskerze liegt darunter. Gewarnt wird frühestens mit der zweiten rechten Kerze des zweiten Hochs. Ein Schluss über der Toleranz verwirft die Formation.",
                        doubleTopParameters(), List.of("15 abgeschlossene Kerzen", "zwei bestätigte Hochpunkte"), List.of(37, 32)),
                new StrategyDefinition(StrategyIds.E3_NECKLINE_BREAK, "E3 Bruch der Nackenlinie", Kind.EXIT, RULE_VERSION,
                        "Ausstieg, wenn das Doppeltop durch den Bruch der Nackenlinie bestätigt wird.",
                        "", "Dieselbe Formation wie bei „Zweiter Anlauf gescheitert“. Die Nackenlinie ist das tiefste Tief zwischen den Hochs; erst der erste bestätigte Schluss darunter liefert das Signal, nie rückdatiert.",
                        doubleTopParameters(), List.of("15 abgeschlossene Kerzen", "zwei bestätigte Hochpunkte"), List.of(37, 32)),
                new StrategyDefinition(StrategyIds.E4_MONEY_STOP, "E4 Fester Euroverlust", Kind.EXIT, RULE_VERSION,
                        "Schutz über den Verlust der Gesamtposition nach Kosten.", "",
                        "Einsatz minus Verkaufswert zum Schlusskurs plus Verkaufskosten erreicht die Grenze. Auf den Kerzen des gehaltenen Produkts auswerten.",
                        List.of(p("maxLoss", "Höchstverlust der Position", "1", "1000000", "1", "100", "€"),
                                p("exitCosts", "Angenommene Verkaufskosten", "0", "1000", "0.01", "0", "€")),
                        List.of("offene Position mit Stückzahl und Einsatz"), List.of(37, 66)),
                new StrategyDefinition(StrategyIds.E4_PERCENT_STOP, "E4 Prozentualer Verlust", Kind.EXIT, RULE_VERSION,
                        "Schutz über den prozentualen Verlust des gehaltenen Scheins.", "",
                        "Schluss liegt um den Prozentsatz oder mehr unter dem Einstiegskurs.",
                        List.of(p("lossPercent", "Verlust ab Einstieg", "0.1", "100", "0.1", "25", "%")),
                        List.of("offene Position"), List.of(37, 66)),
                new StrategyDefinition(StrategyIds.E4_SWING_LOW, "E4 Schluss unter Swing-Tief", Kind.EXIT, RULE_VERSION,
                        "Technischer Schutz am zuletzt bestätigten Swing-Tief.", "",
                        "Schluss unter dem zuletzt bestätigten Tiefpunkt.", List.of(SWING),
                        List.of("offene Position", "5 abgeschlossene Kerzen"), List.of(37, 53)),
                new StrategyDefinition(StrategyIds.E4_ATR_TRAIL, "E4 ATR-Nachlauf", Kind.EXIT, RULE_VERSION,
                        "Nachgezogener Schutz ab dem höchsten bestätigten Schluss seit Einstieg.", "",
                        "Niveau ist der höchste Schluss seit Einstieg minus ATR-Vielfaches; es steigt nur. Schluss unter dem Niveau der Vorkerze löst aus.",
                        List.of(ATR_PERIOD, p("atrMultiple", "Abstand", "0.5", "20", "0.5", "3", "ATR")),
                        List.of("offene Position", "15 abgeschlossene Kerzen"), List.of(37, 66)),
                new StrategyDefinition(StrategyIds.E4_TIME_REVIEW, "E4 Zeitprüfung", Kind.EXIT, RULE_VERSION,
                        "Prüfung nach einigen Handelstagen ohne Zielbewegung. Nur ein Hinweis, kein zwingender Verkauf.", "",
                        "Nach der Zahl von Handelstagen seit Einstieg hat kein Schluss die Mindestbewegung erreicht.",
                        List.of(p("days", "Handelstage seit Einstieg", "1", "250", "1", "2", "Handelstage"),
                                p("minMovePercent", "Mindestbewegung", "0", "500", "0.1", "1", "%")),
                        List.of("offene Position", "Handelskalender"), List.of(37, 53)),
                new StrategyDefinition(StrategyIds.E4_TIME_EXIT, "E4 Zwingender Zeitausstieg", Kind.EXIT, RULE_VERSION,
                        "Zwingender Ausstieg nach einigen Handelstagen ohne Zielbewegung; eigene Variante neben der Zeitprüfung.", "",
                        "Nach der Zahl von Handelstagen seit Einstieg hat kein Schluss die Mindestbewegung erreicht.",
                        List.of(p("days", "Handelstage seit Einstieg", "1", "250", "1", "3", "Handelstage"),
                                p("minMovePercent", "Mindestbewegung", "0", "500", "0.1", "1", "%")),
                        List.of("offene Position", "Handelskalender"), List.of(37, 53)),
                new StrategyDefinition(StrategyIds.E5_THESIS_AND_DEADLINE, "E5 These und Frist", Kind.EXIT, RULE_VERSION,
                        "Widerlegung der These, Frist, geplante Haltedauer, geplanter Intraday-Schluss und Bewertungstag als getrennte Ereignisse.", "",
                        "Je Ereignis ein eigenes Signal: manuelle Widerlegung, Ablauf der Frist, Ende der geplanten Haltedauer in Handelstagen, geplanter Schluss vor Sitzungsende, Nähe des Bewertungstags. Eine Verlängerung braucht eine neue Planversion mit Begründung.",
                        List.of(offOrOn("intradayClose", "Geplanter Intraday-Schluss"),
                                p("closeMinutes", "Schluss vor Sitzungsende", "0", "240", "1", "15", "Minuten"),
                                p("noticeDays", "Hinweis vor dem Bewertungstag", "0", "365", "1", "5", "Tage")),
                        List.of("Handelsplan", "für Haltedauer und Intraday-Schluss die offene Position"), List.of(37, 50)),
                new StrategyDefinition(StrategyIds.E6_PRIORITY, "E6 Rangfolge der Ausstiege", Kind.EXIT, RULE_VERSION,
                        "Wertet alle Ausstiege des Plans aus und ordnet gleichzeitige Signale.", "",
                        "Rangfolge: Produktende, Risikoverkauf, These, Zeit, Chartsignal, Teilgewinn, Gewinnziel. Fallen ein Risiko- und ein Gewinnsignal in dieselbe Kerze, wird der Fall gekennzeichnet und beide Ausgänge werden genannt. Den Bestandsabgleich und die eine Verkaufsabsicht je Bestand übernimmt die Positionsüberwachung.",
                        List.of(), List.of("Handelsplan mit Ausstiegsstrategien"), List.of(37, 12)));
    }

    private static List<StrategyParameter> doubleTopParameters() {
        return List.of(ATR_PERIOD, SWING, p("toleranceAtr", "Zweites Hoch innerhalb von", "0.05", "5", "0.05", "0.5", "ATR"),
                p("depthAtr", "Zwischentief mindestens", "0.1", "10", "0.1", "1", "ATR"),
                p("lookback", "Erstes Hoch höchstens zurück", "5", "500", "1", "60", "Kerzen"),
                p("maxBarsAfter", "Formation verfolgen für", "1", "500", "1", "40", "Kerzen"));
    }

    /** The 23 strategy kinds of issue #37 plus the event rebound. */
    static List<CoverageRow> coverage() {
        String both = "Als Einstieg und als Ausstieg (Gegensignal) im Katalog, Entscheidung am Schluss der Kerze.";
        return List.of(
                row(1, "Bar Up/Down", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.BAR_UP_DOWN, "Steigende bzw. fallende Kerze mit Eröffnung jenseits des Vorschlusses. " + both),
                row(2, "Bollinger Bands", CoverageRow.Status.IMPLEMENTED, StrategyIds.S3_BAND_REVERSION, "Kaufseite als „Zurück in die übliche Spanne“ mit der Mitte der Spanne als Ziel; Bänder aus Ta4j."),
                row(3, "Bollinger Bands Directed", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.BOLLINGER_DIRECTED, "Wie 2 mit wählbarer Richtung: Rückkehr über das untere bzw. unter das obere Band. " + both),
                row(4, "Channel Breakout", CoverageRow.Status.IMPLEMENTED, StrategyIds.S4_BREAKOUT_RETEST, "Als „Ausbruch mit zweitem Anlauf“ über bestätigte Hochpunkte; der Einstieg ohne Rücktest ist die Sofortvariante in „Sofort kaufen oder warten?“."),
                row(5, "Consecutive Up/Down", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.CONSECUTIVE_UP_DOWN, "n steigende bzw. fallende Schlusskurse in Folge. " + both),
                row(6, "Greedy", CoverageRow.Status.NOT_DEFINABLE, "", "Herstellerspezifisches Skript ohne belastbare öffentliche Regel; Folgeaufgabe: eigene, gekennzeichnete Alternative (Eröffnungslücke mit Gewinnziel)."),
                row(7, "Inside Bar", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.INSIDE_BAR, "Kerze innerhalb der Vorkerze, Richtung nach Schluss gegen Eröffnung. " + both),
                row(8, "Keltner Channels", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.KELTNER_CHANNELS, "Kanal aus EMA plus/minus ATR-Vielfachem, im Regelwerk gerechnet; Signal ist der Schluss außerhalb. " + both),
                row(9, "MACD", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.MACD, "MACD-Linie kreuzt die Signallinie. " + both),
                row(10, "Momentum", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.MOMENTUM, "Momentum und dessen Veränderung auf derselben Seite von null. " + both),
                row(11, "Moving Average Crossover", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.MA_CROSSOVER, "Schluss kreuzt den gleitenden Durchschnitt, mit einstellbaren Bestätigungskerzen. " + both),
                row(12, "Outside Bar", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.OUTSIDE_BAR, "Kerze umschließt die Vorkerze, Richtung nach Schluss gegen Eröffnung. " + both),
                row(13, "Parabolic SAR", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.PARABOLIC_SAR, "Seitenwechsel des Parabolic SAR. " + both),
                row(14, "Pivot Extension", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.PIVOT_EXTENSION, "Bestätigter Tiefpunkt kauft, bestätigter Hochpunkt verkauft; Kerzen links und rechts einstellbar. " + both),
                row(15, "Pivot Reversal", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.PIVOT_REVERSAL, "Erster Schluss über dem letzten bestätigten Hochpunkt bzw. unter dem letzten Tiefpunkt, statt Stopp-Order innerhalb der Kerze. " + both),
                row(16, "Price Channel", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.PRICE_CHANNEL, "Schluss über dem Hoch bzw. unter dem Tief der vorangegangenen n Kerzen (Donchian). " + both),
                row(17, "Rob Booker – ADX Breakout", CoverageRow.Status.NOT_DEFINABLE, "", "Namentlich herstellergebunden; Nutzungsrechte und Originalregel nicht belegt. Folgeaufgabe: eigene ADX-Ausbruchsregel, als eigene Variante gekennzeichnet."),
                row(18, "RSI", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.RSI, "RSI verlässt die überverkaufte bzw. überkaufte Zone. " + both),
                row(19, "Stochastic Slow", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.STOCHASTIC_SLOW, "%K kreuzt %D in der Extremzone. " + both),
                row(20, "Supertrend", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.SUPERTREND, "Richtungswechsel des Supertrend. " + both),
                row(21, "Technical Ratings", CoverageRow.Status.NOT_DEFINABLE, "", "Herstellereigene Gewichtung vieler Indikatoren; keine öffentlich belegte Regel. Folgeaufgabe: eigene, offengelegte Gewichtung."),
                row(22, "Two Moving Averages Crossover", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.TWO_MA_CROSSOVER, "Schneller kreuzt langsamen Durchschnitt. " + both),
                row(23, "Volatility Expansion-Close", CoverageRow.Status.IMPLEMENTED, CatalogStrategyIds.VOLATILITY_EXPANSION, "Schluss weiter als ein ATR-Vielfaches vom Vorschluss entfernt, statt Stopp-Order innerhalb der Kerze. " + both),
                row(24, "Ereignis-Rebound", CoverageRow.Status.IMPLEMENTED, StrategyIds.S1_EVENT_REBOUND, "Nicht im Ticket; mit dokumentierter These als „Erholung nach einer Nachricht“. Dazu „Rücksetzer im Aufwärtstrend“ und der Vergleich „Sofort kaufen oder warten?“."));
    }

    private static CoverageRow row(int number, String name, CoverageRow.Status status, String id, String note) {
        return new CoverageRow(number, name, status, id, note);
    }
}
