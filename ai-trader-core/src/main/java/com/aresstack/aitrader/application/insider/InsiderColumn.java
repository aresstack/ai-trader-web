package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.application.list.ListColumn;
import com.aresstack.aitrader.application.list.ListOrder;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** The columns of a list of insiders' deals. */
public enum InsiderColumn implements ListColumn<InsiderRow> {
    DATE("Datum", "Der Tag des Geschäfts. Gemeldet wird es meist zwei Tage später.", By.value("Neueste zuerst", "Älteste zuerst", true, (InsiderRow row) -> row.deal().day())),
    PERSON("Person", "Wer gehandelt hat, so wie der Name in der Meldung steht.",
            By.value("Von A bis Z", "Von Z bis A", false, (InsiderRow row) -> row.deal().line().person().toLowerCase(Locale.GERMAN))),
    FUNCTION("Funktion", "Was die Person mit der Firma zu tun hat.", By.value("Von A bis Z", "Von Z bis A", false, (InsiderRow row) -> {
        String function = InsiderWords.function(row.deal().line().role());
        return function.isEmpty() ? null : function.toLowerCase(Locale.GERMAN);
    })),
    KIND("Art", "Was für ein Geschäft es war. Am meisten sagt ein Kauf mit eigenem Geld.", By.value("Käufe zuerst", "Käufe zuletzt", true, InsiderColumn::weight)),
    SHARES("Stück", "Um wie viele Aktien es ging.", By.value("Meiste zuerst", "Wenigste zuerst", true, (InsiderRow row) -> row.deal().shares())),
    PRICE("Kurs", "Was eine Aktie dabei gekostet hat, bei mehreren Teilen im Schnitt.", By.value("Höchster zuerst", "Niedrigster zuerst", true, (InsiderRow row) -> row.deal().price())),
    VALUE("Wert", "Was alle Aktien zusammen gekostet haben.", By.value("Größter zuerst", "Kleinster zuerst", true, (InsiderRow row) -> row.deal().value())),
    SINCE("Seitdem", "Wie sich der Kurs seit dem Tag des Geschäfts bewegt hat.", By.value("Stärkster Anstieg zuerst", "Stärkster Rückgang zuerst", true, InsiderRow::since));

    /** The newest first. */
    public static final ListOrder<InsiderRow, InsiderColumn> USUAL = new ListOrder<>(DATE, false);
    private static final Comparator<InsiderRow> NEWEST = Comparator.comparing((InsiderRow row) -> row.deal().day(), Comparator.<LocalDate>reverseOrder())
            .thenComparing((InsiderRow row) -> row.deal().line().publishedAt(), Comparator.reverseOrder());

    private final String label;
    private final String meaning;
    private final By<InsiderRow> by;

    InsiderColumn(String label, String meaning, By<InsiderRow> by) {
        this.label = label;
        this.meaning = meaning;
        this.by = by;
    }

    /** The kept order; the usual one for anything unreadable. */
    public static ListOrder<InsiderRow, InsiderColumn> order(String key) {
        return ListOrder.of(key, List.of(values()), USUAL);
    }

    public static List<InsiderRow> sorted(List<InsiderRow> rows, ListOrder<InsiderRow, InsiderColumn> order) {
        return rows.stream().sorted(order.comparator(NEWEST)).toList();
    }

    @Override public String label() {
        return label;
    }

    @Override public String meaning() {
        return meaning;
    }

    @Override public By<InsiderRow> by() {
        return by;
    }

    /** What a deal says about what the person thinks of the share, the most telling highest. */
    private static Integer weight(InsiderRow row) {
        return switch (row.deal().type()) {
            case PURCHASE -> row.deal().purchase() ? 7 : 6;
            case SALE -> row.deal().sale() ? 5 : 4;
            case PLANNED_SALE -> 3;
            case OPTION_EXERCISE -> 2;
            case GRANT -> 1;
            case OTHER -> 0;
            case UNKNOWN -> null;
        };
    }
}
