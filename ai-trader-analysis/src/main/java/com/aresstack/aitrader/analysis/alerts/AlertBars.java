package com.aresstack.aitrader.analysis.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** The candles an alarm on the chart looks at, in the words of the input strip, the list and the notice. */
public enum AlertBars {
    DAY("day", "Tage", "im Tageschart", AggregationPeriod.ONE_DAY, Integer.MAX_VALUE),
    HOUR("hour", "Stunden", "im Stundenchart", AggregationPeriod.ONE_HOUR, 50),
    QUARTER("15m", "15 Minuten", "im 15-Minuten-Chart", AggregationPeriod.FIFTEEN_MINUTES, 100),
    FIVE("5m", "5 Minuten", "im 5-Minuten-Chart", AggregationPeriod.FIVE_MINUTES, 100);

    /** The name of the setting. */
    static final String NAME = "bars";

    private final String value;
    private final String label;
    private final String chart;
    private final AggregationPeriod period;
    private final int longest;

    /** @param longest so many candles there are on every venue; providers keep those of a day only for some days */
    AlertBars(String value, String label, String chart, AggregationPeriod period, int longest) {
        this.value = value;
        this.label = label;
        this.chart = chart;
        this.period = period;
        this.longest = longest;
    }

    public AggregationPeriod period() {
        return period;
    }

    /** "im Tageschart" */
    String chart() {
        return chart;
    }

    static AlertField field() {
        return AlertField.choice(NAME, "", DAY.value, Arrays.stream(values()).map(bars -> AlertField.option(bars.value, bars.chart)).toArray(AlertField.Choice[]::new));
    }

    /** From a setting, also in the words of an advisor: "1h", "Stunden", "15 min"; days when it says nothing. */
    static AlertBars read(Map<String, String> settings) {
        String text = settings.getOrDefault(NAME, "").strip().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) return DAY;
        for (AlertBars bars : values()) if (text.equals(bars.value) || text.equals(bars.label.toLowerCase(Locale.ROOT)) || text.equals(bars.chart.toLowerCase(Locale.ROOT))) return bars;
        return switch (text.replaceAll("[^a-zäöü0-9]", "")) {
            case "d", "1d", "days", "daily", "tag", "täglich", "tageskerzen" -> DAY;
            case "h", "1h", "60m", "hours", "hourly", "stunde", "1stunde", "stundenkerzen" -> HOUR;
            case "15", "15min", "15minuten", "15minutes" -> QUARTER;
            case "5", "5min", "5minuten", "5minutes" -> FIVE;
            default -> throw new IllegalArgumentException("Diese Kerzen gibt es nicht: " + text);
        };
    }

    void write(Map<String, String> settings) {
        settings.put(NAME, value);
    }

    /** Whether there will ever be so many candles. */
    boolean reach(int count) {
        return count <= longest;
    }

    /** @throws IllegalArgumentException with a message for the user when there will never be so many */
    void need(int count) {
        if (!reach(count)) throw new IllegalArgumentException("Für " + count + " Kerzen reicht der Kursverlauf nur im Tageschart.");
    }

    /** Why a choice that needs so many candles does not go with these ones, seen from the field that is being chosen. */
    Optional<String> impossible(int count, String field, String choice) {
        return reach(count) ? Optional.empty() : Optional.of(field.equals(NAME) ? "zu kurz für " + choice : "nur im Tageschart");
    }

    List<Candle> candles(Situation now) {
        return now.bars(period);
    }

    /** The finished ones. */
    List<Candle> closed(Situation now) {
        List<Candle> candles = now.bars(period);
        return now.running(period) && !candles.isEmpty() ? candles.subList(0, candles.size() - 1) : candles;
    }
}
