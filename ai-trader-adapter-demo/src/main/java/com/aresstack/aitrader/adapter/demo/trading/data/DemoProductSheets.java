package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Synthetic master data pages of the demo products, with the labels a provider page would show.
 * The numbers match the product terms of the shared fixtures: the discount call (strike 90, cap
 * 110), the USD discount call (strike 140, cap 165) and the turbo long (strike and barrier 90),
 * each with ratio 0.1. The dated ones always have at least three months left: at the clock of the
 * fixtures they end in June 2026, in the running demo later.
 */
public final class DemoProductSheets {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    static final String SOURCE = "Demo-Produktblatt";

    private DemoProductSheets() {
    }

    /** The last valuation day of the dated demo products: the first third Friday of a quarter's end at least ninety days ahead. */
    public static LocalDate valuationDay(Clock clock) {
        LocalDate earliest = clock.instant().atZone(TradingFixtures.ZONE).toLocalDate().plusDays(90);
        LocalDate month = earliest.withDayOfMonth(1);
        while (true) {
            LocalDate friday = month.with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.FRIDAY));
            if (month.getMonthValue() % 3 == 0 && !friday.isBefore(earliest)) return friday;
            month = month.plusMonths(1);
        }
    }

    static Optional<ProductSheet> read(InstrumentRef product, Clock clock, String underlyingPrice, String usUnderlyingPrice) {
        Map<String, String> fields = new LinkedHashMap<>();
        LocalDate last = valuationDay(clock);
        String id = product.instrumentId().isEmpty() ? byWkn(product.wkn()) : product.instrumentId();
        switch (id) {
            // Strike and cap fit the demo quote of about 2.10 with the underlying at 100: the product can
            // then be valued (implied volatility near 25 %), so scenarios and the stress loss show real amounts.
            case "DEMO-DC1" -> discount(fields, "DEMO01", "Demo Discount-Call 1", "Demo Industrie AG", "DEMOA1", underlyingPrice,
                    "78,00 EUR", "110,00 EUR", "EUR", last);
            case "DEMO-DC2" -> discount(fields, "DEMO02", "Demo Discount-Call 2", "Demo Industrie AG", "DEMOA1", underlyingPrice,
                    "95,00 EUR", "110,00 EUR", "EUR", last);
            case "DEMO-DCUSD" -> discount(fields, "DEMO03", "Demo Discount-Call USD", "Demo US Corp", "DEMOU1", usUnderlyingPrice,
                    "140,00 USD", "165,00 USD", "USD", last);
            case "DEMO-DC5" -> discount(fields, "DEMO05", "Demo Discount-Call Zwilling", "Demo Zwilling AG", "", "",
                    "35,00 EUR", "45,00 EUR", "EUR", last);
            case "DEMO-TL1" -> {
                fields.put("WKN", "DEMO04");
                fields.put("Name", "Demo Turbo Long");
                fields.put("Typ", "Turbo Long");
                fields.put("Emittent", TradingFixtures.ISSUER);
                fields.put("Basiswert", "Demo Industrie AG");
                fields.put("WKN Basiswert", "DEMOA1");
                fields.put("Basiswertkurs", underlyingPrice);
                fields.put("Basispreis", "90,00 EUR");
                fields.put("Knock-out-Schwelle", "90,00 EUR");
                fields.put("Bezugsverhältnis", "0,1");
                fields.put("Laufzeit", "endlos");
                fields.put("Währung", "EUR");
            }
            default -> {
                return Optional.empty();
            }
        }
        return Optional.of(new ProductSheet(product, fields, SOURCE, "demo://produkt/" + id, clock.instant()));
    }

    private static void discount(Map<String, String> fields, String wkn, String name, String underlying, String underlyingWkn,
                                 String underlyingPrice, String strike, String cap, String underlyingCurrency, LocalDate last) {
        fields.put("WKN", wkn);
        fields.put("Name", name);
        fields.put("Typ", "Discount-Call");
        fields.put("Emittent", TradingFixtures.ISSUER);
        fields.put("Basiswert", underlying);
        if (!underlyingWkn.isEmpty()) fields.put("WKN Basiswert", underlyingWkn);
        if (!underlyingPrice.isEmpty()) fields.put("Basiswertkurs", underlyingPrice);
        fields.put("Basispreis", strike);
        fields.put("Cap", cap);
        fields.put("Bezugsverhältnis", "0,1");
        fields.put("Bewertungstag", DAY.format(last));
        fields.put("Fälligkeit", DAY.format(last.plusDays(7)));
        fields.put("Mindestbetrag", "0,001 EUR");
        fields.put("Währung Basiswert", underlyingCurrency);
        fields.put("Währung", "EUR");
    }

    private static String byWkn(String wkn) {
        return switch (wkn) {
            case "DEMO01" -> "DEMO-DC1";
            case "DEMO02" -> "DEMO-DC2";
            case "DEMO03" -> "DEMO-DCUSD";
            case "DEMO04" -> "DEMO-TL1";
            case "DEMO05" -> "DEMO-DC5";
            default -> "";
        };
    }
}
