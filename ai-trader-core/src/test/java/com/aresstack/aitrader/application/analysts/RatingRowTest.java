package com.aresstack.aitrader.application.analysts;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.list.ListOrder;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a list of ratings says about each of them, and how it can be sorted. All houses and figures are made up. */
class RatingRowTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final Map<String, HouseRecord> HOUSES = Map.of("Demo Bank", house(80, "61.3"), "Musterbank", house(4, "100"), "Beispiel Research", house(240, "48"));
    private static final CurrencyRates RATES = new CurrencyRates() {
        @Override public Optional<ExchangeRate> rate(String from, String to) {
            return from.equals("USD") && to.equals("EUR") ? Optional.of(new ExchangeRate(from, to, new BigDecimal("0.8"), ExchangeRate.Kind.REFERENCE, TODAY,
                    Instant.EPOCH, "Demo", DataQuality.values()[0])) : Optional.empty();
        }

        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
            return Optional.empty();
        }

        @Override public String missing(String from, String to) {
            return "Für " + from + " gibt es noch keinen Kurs.";
        }

        @Override public Subscription onChange(Runnable listener) {
            return () -> { };
        }
    };
    private final RatingWeight weight = new RatingWeight(RatingLimits.USUAL);

    private static HouseRecord house(int forecasts, String rate) {
        return new HouseRecord("", forecasts, new BigDecimal(rate), List.of(), Instant.EPOCH);
    }

    private static AnalystRating rating(String house, String day, Recommendation advice, String target, String currency) {
        return new AnalystRating(house, day == null ? null : LocalDate.parse(day), advice, "", null, target == null ? null : new BigDecimal(target), currency, "");
    }

    private List<RatingRow> rows(Money price, AnalystRating... ratings) {
        return RatingRow.of(List.of(ratings), name -> Optional.ofNullable(HOUSES.get(name)), price, RATES, weight, TODAY);
    }

    private static List<String> sorted(List<RatingRow> rows, ListOrder<RatingRow, RatingColumn> order) {
        List<RatingRow> shuffled = new ArrayList<>(rows);
        Collections.reverse(shuffled);
        return RatingColumn.sorted(shuffled, order).stream().map(row -> row.rating().house()).toList();
    }

    @Test void theDistanceIsMeasuredInTheCurrencyOfTheShare() {
        List<RatingRow> rows = rows(Money.eur("80"), rating("Demo Bank", "2026-02-20", Recommendation.BUY, "100", "EUR"),
                rating("Musterbank", "2026-02-19", Recommendation.HOLD, "90", "USD"), rating("Beispiel Research", "2026-02-18", Recommendation.HOLD, "90", "CHF"),
                rating("Demo Bank", "2026-02-17", Recommendation.HOLD, "90", ""), rating("Demo Bank", "2026-02-16", Recommendation.HOLD, null, "EUR"));
        assertEquals(25, rows.get(0).distance(), 1e-9);
        assertEquals(-10, rows.get(1).distance(), 1e-9, "90 Dollar sind 72 Euro");
        assertEquals(0, new BigDecimal("72").compareTo(rows.get(1).target()));
        assertNull(rows.get(2).distance());
        assertEquals("Für CHF gibt es noch keinen Kurs.", rows.get(2).gap());
        assertNull(rows.get(3).distance());
        assertEquals("Die Quelle nennt keine Währung.", rows.get(3).gap());
        assertEquals("", rows.get(4).gap(), "ohne Kursziel fehlt nichts");
        assertFalse(rows(null, rating("Demo Bank", "2026-02-20", Recommendation.BUY, "100", "EUR")).getFirst().gap().isEmpty());
    }

    @Test void oldRatingsAndHousesWithFewForecastsStepBack() {
        AnalystRating fresh = rating("Demo Bank", "2025-09-02", Recommendation.BUY, null, ""), old = rating("Demo Bank", "2025-09-01", Recommendation.BUY, null, ""),
                few = rating("Musterbank", "2026-03-01", Recommendation.BUY, null, ""), both = rating("Musterbank", "2024-03-01", Recommendation.BUY, null, ""),
                unknown = rating("Unbekannt", "2026-03-01", Recommendation.BUY, null, "");
        List<RatingRow> rows = rows(null, fresh, old, few, both, unknown);
        assertEquals(List.of(false, true, true, true, false), rows.stream().map(RatingRow::pale).toList(), "genau sechs Monate sind noch nicht alt");
        assertEquals("Älter als 6 Monate", rows.get(1).doubt());
        assertEquals("Von diesem Haus sind erst 4 Prognosen gezählt", rows.get(2).doubt());
        assertEquals("Älter als 6 Monate\nVon diesem Haus sind erst 4 Prognosen gezählt", rows.get(3).doubt());

        List<String> told = new ArrayList<>();
        weight.onChange(() -> told.add("geändert"));
        weight.change(new RatingLimits(0, 0));
        weight.change(new RatingLimits(0, 0));
        assertEquals(List.of("geändert"), told);
        assertTrue(rows(null, fresh, old, few, both, unknown).stream().noneMatch(RatingRow::pale), "beide Grenzen sind aus");
        assertEquals(new RatingLimits(0, RatingLimits.MOST_FORECASTS), new RatingLimits(-3, 100_000));
    }

    @Test void everyColumnSortsBothWaysAndMissingValuesStayAtTheEnd() {
        List<RatingRow> rows = rows(Money.eur("80"), rating("Demo Bank", "2026-02-20", Recommendation.HOLD, "100", "EUR"),
                rating("Musterbank", "2026-02-25", Recommendation.BUY, "90", "USD"), rating("Beispiel Research", "2026-02-18", Recommendation.SELL, "70", "EUR"),
                rating("Unbekannt", "2026-02-27", Recommendation.OTHER, null, ""), rating("Zeitlos", null, Recommendation.BUY, null, ""));
        assertEquals(List.of("Unbekannt", "Musterbank", "Demo Bank", "Beispiel Research", "Zeitlos"), sorted(rows, RatingColumn.USUAL));
        assertEquals(List.of("Beispiel Research", "Demo Bank", "Musterbank", "Unbekannt", "Zeitlos"), sorted(rows, new ListOrder<>(RatingColumn.DATE, true)));
        assertEquals(List.of("Beispiel Research", "Demo Bank", "Musterbank", "Unbekannt", "Zeitlos"), sorted(rows, new ListOrder<>(RatingColumn.HOUSE, false)));
        assertEquals(List.of("Musterbank", "Zeitlos", "Demo Bank", "Beispiel Research", "Unbekannt"), sorted(rows, new ListOrder<>(RatingColumn.ADVICE, false)));
        assertEquals(List.of("Demo Bank", "Musterbank", "Beispiel Research", "Unbekannt", "Zeitlos"), sorted(rows, new ListOrder<>(RatingColumn.TARGET, false)),
                "90 Dollar sind 72 Euro, und was kein Ziel hat, steht nach dem Datum am Ende");
        assertEquals(List.of("Beispiel Research", "Musterbank", "Demo Bank", "Unbekannt", "Zeitlos"), sorted(rows, new ListOrder<>(RatingColumn.DISTANCE, true)));
        assertEquals(List.of("Musterbank", "Demo Bank", "Beispiel Research", "Unbekannt", "Zeitlos"), sorted(rows, new ListOrder<>(RatingColumn.HIT_RATE, false)),
                "vier Prognosen genügen für den ersten Platz: Die Grenze färbt nur");
        assertEquals(List.of("Beispiel Research", "Demo Bank", "Musterbank", "Unbekannt", "Zeitlos"), sorted(rows, new ListOrder<>(RatingColumn.HIT_RATE, true)));
    }

    @Test void onTheSameDayTheLaterOneComesFirst() {
        AnalystRating morning = new AnalystRating("Früh", TODAY, Recommendation.BUY, "", null, null, "", "", null, null, null, LocalTime.of(8, 0), "");
        AnalystRating noon = new AnalystRating("Mittag", TODAY, Recommendation.BUY, "", null, null, "", "", null, null, null, LocalTime.NOON, "");
        List<RatingRow> rows = rows(null, morning, noon);
        assertEquals(List.of("Mittag", "Früh"), sorted(rows, RatingColumn.USUAL));
        assertEquals(List.of("Mittag", "Früh"), sorted(rows, new ListOrder<>(RatingColumn.ADVICE, true)));
    }

    @Test void aClickSortsAndASecondOneTurnsItRound() {
        ListOrder<RatingRow, RatingColumn> rate = RatingColumn.USUAL.clicked(RatingColumn.HIT_RATE);
        assertEquals("Trefferquote: Beste zuerst", rate.label());
        assertTrue(rate.falling());
        ListOrder<RatingRow, RatingColumn> worst = rate.clicked(RatingColumn.HIT_RATE);
        assertEquals("Trefferquote: Schlechteste zuerst", worst.label());
        assertFalse(worst.falling());
        assertEquals(rate, worst.clicked(RatingColumn.HIT_RATE));
        assertEquals("Haus: Von A bis Z", worst.clicked(RatingColumn.HOUSE).label());
        assertFalse(worst.clicked(RatingColumn.HOUSE).falling());
        for (RatingColumn column : RatingColumn.values()) {
            for (boolean reversed : new boolean[]{false, true}) {
                ListOrder<RatingRow, RatingColumn> order = new ListOrder<>(column, reversed);
                assertEquals(order, RatingColumn.order(order.key()));
            }
        }
        assertEquals(RatingColumn.USUAL, RatingColumn.order("kaputt"));
        assertEquals(RatingColumn.USUAL, RatingColumn.order(null));
    }
}
