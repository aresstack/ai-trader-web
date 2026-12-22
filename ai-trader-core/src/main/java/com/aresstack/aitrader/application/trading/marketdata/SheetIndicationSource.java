package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The underlying's price as a product's master data page states it. The page is the one the data
 * supply already delivers; nothing else is fetched. The field is found by its label (it contains
 * "Basiswert" and "Kurs"); because no real page has confirmed that label yet, the reading counts
 * as unverified. The page gives no price time of its own, so the time it was collected is used
 * and the value counts as delayed by an unstated amount.
 */
final class SheetIndicationSource implements PriceSource {
    private static final Pattern NUMBER = Pattern.compile("(-?\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?(?!\\d)|-?\\d+,\\d+|-?\\d+\\.\\d+|-?\\d+)");
    private static final Pattern CURRENCY = Pattern.compile("\\b([A-Z]{3})\\b");
    private final TradingData data;
    private final Duration freshFor;
    private final java.time.Clock clock;

    /**
     * @param freshFor how long after collection a page value still counts as delayed rather than stale
     */
    SheetIndicationSource(TradingData data, java.time.Clock clock, Duration freshFor) {
        this.data = data;
        this.clock = clock;
        this.freshFor = freshFor;
    }

    @Override public String id() {
        return "indication";
    }

    @Override public List<PriceCandidate> candidates(UnderlyingRequest request) {
        List<PriceCandidate> result = new ArrayList<>();
        for (InstrumentRef product : request.products()) {
            Optional<ProductSheet> sheet = data.productSheet(product);
            if (sheet.isEmpty()) continue;
            read(sheet.get(), request.currency(), clock.instant(), freshFor).ifPresent(result::add);
        }
        return result;
    }

    /** The indication on a sheet; empty when the sheet has no such field. */
    static Optional<PriceCandidate> read(ProductSheet sheet, String fallbackCurrency, java.time.Instant now, Duration freshFor) {
        for (Map.Entry<String, String> field : sheet.fields().entrySet()) {
            String label = field.getKey().toLowerCase(Locale.ROOT);
            if (!label.contains("basiswert") || !label.contains("kurs")) continue;
            String id = "indication:" + sheet.product().key();
            String source = (issuer(sheet).isEmpty() ? sheet.source() : issuer(sheet)) + " (Indikation zu " + sheet.product().label() + ")";
            Optional<BigDecimal> value = number(field.getValue());
            if (value.isEmpty() || value.get().signum() <= 0) {
                return Optional.of(PriceCandidate.unavailable(id, source, PriceKind.ISSUER_INDICATION, sheet.product(),
                        "Feld „" + field.getKey() + "“ nicht lesbar: " + field.getValue()));
            }
            Matcher currency = CURRENCY.matcher(field.getValue());
            String unit = currency.find() ? currency.group(1) : fallbackCurrency;
            boolean old = Duration.between(sheet.collectedAt(), now).compareTo(freshFor) > 0;
            return Optional.of(new PriceCandidate(id, source, PriceKind.ISSUER_INDICATION, value.get(), null, null, unit,
                    sheet.collectedAt(), old ? DataQuality.STALE : DataQuality.DELAYED, null, false, sheet.product(),
                    "Feld „" + field.getKey() + "“, " + sheet.source(), false,
                    "Unverbindliche Indikation; Zeitpunkt ist der Abruf der Seite, nicht die Kurszeit."));
        }
        return Optional.empty();
    }

    private static String issuer(ProductSheet sheet) {
        for (Map.Entry<String, String> field : sheet.fields().entrySet()) {
            String label = field.getKey().toLowerCase(Locale.ROOT);
            if (label.startsWith("emittent")) return field.getValue().strip();
        }
        return "";
    }

    /** A number in German or plain notation: "1.234,56", "234,5", "234.5". */
    static Optional<BigDecimal> number(String text) {
        if (text == null) return Optional.empty();
        Matcher matcher = NUMBER.matcher(text.replace('\u00a0', ' '));
        if (!matcher.find()) return Optional.empty();
        String raw = matcher.group(1);
        String normal = raw.contains(",") ? raw.replace(".", "").replace(',', '.') : raw.matches("-?\\d{1,3}(\\.\\d{3})+") ? raw.replace(".", "") : raw;
        try {
            return Optional.of(new BigDecimal(normal));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
