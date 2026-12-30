package com.aresstack.aitrader.application.analysts;

import com.aresstack.aitrader.domain.AnalystRating;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.Locale;
import java.util.function.Function;

/** The columns of a list of ratings. Each can be sorted by; the first click shows what people look for first. */
public enum RatingColumn {
    DATE("Datum", "Wann die Bewertung erschienen ist.", "Neueste zuerst", "Älteste zuerst", true, RatingColumn::published),
    HOUSE("Haus", "Die Bank oder das Analysehaus.", "Von A bis Z", "Von Z bis A", false, row -> row.rating().house().isBlank() ? null : row.rating().house().toLowerCase(Locale.GERMAN)),
    ADVICE("Urteil", "Wozu das Haus rät: kaufen, halten oder verkaufen.", "Kaufen zuerst", "Verkaufen zuerst", true, row -> switch (row.rating().recommendation()) {
        case BUY -> 3;
        case HOLD -> 2;
        case SELL -> 1;
        case OTHER -> null;
    }),
    TARGET("Kursziel", "So viel ist die Aktie nach Meinung des Hauses wert. ▲ heißt angehoben, ▼ gesenkt.", "Höchstes zuerst", "Niedrigstes zuerst", true, RatingRow::target),
    DISTANCE("Abstand", "Wie weit das Kursziel vom Kurs heute entfernt ist.", "Größter Abstand nach oben zuerst", "Größter Abstand nach unten zuerst", true, RatingRow::distance),
    HIT_RATE("Trefferquote", "Wie viele Prognosen des Hauses eingetroffen sind, daneben, wie viele gezählt wurden.", "Beste zuerst", "Schlechteste zuerst", true, row -> row.house().hitRate());

    private final String label;
    private final String meaning;
    private final String first;
    private final String second;
    private final boolean falling;
    private final Comparator<RatingRow> ascending;
    private final Function<RatingRow, ?> value;

    <T extends Comparable<? super T>> RatingColumn(String label, String meaning, String first, String second, boolean falling, Function<RatingRow, T> value) {
        this.label = label;
        this.meaning = meaning;
        this.first = first;
        this.second = second;
        this.falling = falling;
        this.value = value;
        ascending = Comparator.comparing(value);
    }

    public String label() {
        return label;
    }

    /** What stands in the column, in one sentence. */
    public String meaning() {
        return meaning;
    }

    /** The order in words, e.g. "Neueste zuerst". */
    public String order(boolean reversed) {
        return reversed ? second : first;
    }

    /** Whether the first click puts the largest value on top. */
    boolean falling() {
        return falling;
    }

    boolean known(RatingRow row) {
        return value.apply(row) != null;
    }

    /** Smallest value first; only for rows whose value is known. */
    Comparator<RatingRow> ascending() {
        return ascending;
    }

    static LocalDateTime published(RatingRow row) {
        AnalystRating rating = row.rating();
        return rating.date() == null ? null : rating.date().atTime(rating.time() == null ? LocalTime.MIN : rating.time());
    }
}
