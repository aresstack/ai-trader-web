package com.aresstack.aitrader.application.analysts;

import com.aresstack.aitrader.application.list.ListColumn;
import com.aresstack.aitrader.application.list.ListOrder;
import com.aresstack.aitrader.domain.AnalystRating;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** The columns of a list of ratings. Neither the age of a rating nor the number of forecasts shifts anything in their order. */
public enum RatingColumn implements ListColumn<RatingRow> {
    DATE("Datum", "Wann die Bewertung erschienen ist.", By.value("Neueste zuerst", "Älteste zuerst", true, RatingColumn::published)),
    HOUSE("Haus", "Die Bank oder das Analysehaus.",
            By.value("Von A bis Z", "Von Z bis A", false, row -> row.rating().house().isBlank() ? null : row.rating().house().toLowerCase(Locale.GERMAN))),
    ADVICE("Urteil", "Wozu das Haus rät: kaufen, halten oder verkaufen.", By.value("Kaufen zuerst", "Verkaufen zuerst", true, row -> switch (row.rating().recommendation()) {
        case BUY -> 3;
        case HOLD -> 2;
        case SELL -> 1;
        case OTHER -> null;
    })),
    TARGET("Kursziel", "So viel ist die Aktie nach Meinung des Hauses wert. ▲ heißt angehoben, ▼ gesenkt.",
            By.value("Höchstes zuerst", "Niedrigstes zuerst", true, RatingRow::target)),
    DISTANCE("Abstand", "Wie weit das Kursziel vom Kurs heute entfernt ist.",
            By.value("Größter Abstand nach oben zuerst", "Größter Abstand nach unten zuerst", true, RatingRow::distance)),
    HIT_RATE("Trefferquote", "Wie viele Prognosen des Hauses eingetroffen sind, daneben, wie viele gezählt wurden.",
            By.value("Beste zuerst", "Schlechteste zuerst", true, row -> row.house().hitRate()));

    /** As the source lists them: the newest first. */
    public static final ListOrder<RatingRow, RatingColumn> USUAL = new ListOrder<>(DATE, false);
    /** Among equals the newest comes first. */
    private static final Comparator<RatingRow> NEWEST = Comparator.comparing(RatingColumn::published, Comparator.nullsLast(Comparator.reverseOrder()));

    private final String label;
    private final String meaning;
    private final By<RatingRow> by;

    RatingColumn(String label, String meaning, By<RatingRow> by) {
        this.label = label;
        this.meaning = meaning;
        this.by = by;
    }

    /** The kept order; the usual one for anything unreadable. */
    public static ListOrder<RatingRow, RatingColumn> order(String key) {
        return ListOrder.of(key, List.of(values()), USUAL);
    }

    public static List<RatingRow> sorted(List<RatingRow> rows, ListOrder<RatingRow, RatingColumn> order) {
        return rows.stream().sorted(order.comparator(NEWEST)).toList();
    }

    @Override public String label() {
        return label;
    }

    @Override public String meaning() {
        return meaning;
    }

    @Override public By<RatingRow> by() {
        return by;
    }

    private static LocalDateTime published(RatingRow row) {
        AnalystRating rating = row.rating();
        return rating.date() == null ? null : rating.date().atTime(rating.time() == null ? LocalTime.MIN : rating.time());
    }
}
