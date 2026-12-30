package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.Holdings;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Wording and number formats of the trading panels. Unknown is written as unknown: a missing fee
 * is never "0,00", a missing position never "0".
 */
public final class TradingText {
    public static final String MISSING = "–";
    public static final String UNKNOWN = "unbekannt";
    private static final DecimalFormatSymbols SYMBOLS = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final Pattern GROUPED = Pattern.compile("[+-]?[1-9]\\d{0,2}(\\.\\d{3})+(,\\d*)?");
    private static final Pattern PLAIN = Pattern.compile("[+-]?(\\d{1,15}([.,]\\d*)?|[.,]\\d+)");

    private TradingText() {
    }

    /** Amount with two decimals and its currency, e.g. "1.060,00 EUR". */
    public static String money(Money money) {
        return money == null ? MISSING : format("#,##0.00", money.amount()) + " " + currency(money.currency());
    }

    public static String money(Optional<Money> money) {
        return money == null || money.isEmpty() ? UNKNOWN : money(money.get());
    }

    /** Amount with an explicit sign, for results. */
    public static String signed(Money money) {
        if (money == null) return MISSING;
        String text = format("#,##0.00", money.amount().abs()) + " " + currency(money.currency());
        return money.amount().setScale(2, RoundingMode.HALF_UP).signum() < 0 ? "−" + text : "+" + text;
    }

    public static String signed(Optional<Money> money) {
        return money == null || money.isEmpty() ? UNKNOWN : signed(money.get());
    }

    private static String currency(String code) {
        return "EUR".equals(code) ? "€" : code;
    }

    /** An amount in euro for running text, without decimals where it has none: "2.000 €", "12,50 €". */
    static String wholeEuro(Money money) {
        BigDecimal value = money.amount();
        return format(value.stripTrailingZeros().scale() <= 0 ? "#,##0" : "#,##0.00", value) + " €";
    }

    /** A result in whole euros with its sign, below ten euros with cents: "+240 €", "−4,20 €". */
    static String roundEuro(BigDecimal value) {
        return value.signum() == 0 ? "0 €" : (value.signum() < 0 ? "−" : "+") + aboutEuro(value);
    }

    /** The same without a sign, for an estimated sum in running text: "233 €", "4,20 €". */
    static String aboutEuro(BigDecimal value) {
        boolean small = value.abs().compareTo(BigDecimal.TEN) < 0 && value.stripTrailingZeros().scale() > 0;
        return format(small ? "#,##0.00" : "#,##0", value.abs()) + " €";
    }

    /** What stands behind a price: "€", "$", else the code; empty for the points of an index. */
    static String symbol(String code) {
        return code == null ? "" : switch (code) {
            case "EUR" -> "€";
            case "USD" -> "$";
            default -> code;
        };
    }

    /** Price per piece: at least two, at most four decimals. */
    public static String price(BigDecimal value) {
        return value == null ? MISSING : format("#,##0.00##", value);
    }

    /** Pieces without needless decimals. */
    public static String quantity(BigDecimal value) {
        return value == null ? MISSING : format("#,##0.####", value);
    }

    public static String number(BigDecimal value, int decimals) {
        if (value == null) return MISSING;
        return format(decimals <= 0 ? "#,##0" : "#,##0." + "0".repeat(decimals), value);
    }

    public static String percent(BigDecimal value) {
        return value == null ? MISSING : format("#,##0.0#", value) + " %";
    }

    /** A result in percent with its sign; decimals only where they still say something: "+4,3 %", "−28 %". */
    public static String signedPercent(double value) {
        double shown = Math.abs(value) < 9.95 ? Math.round(value * 10) / 10.0 : Math.round(value);
        String text = format(Math.abs(shown) < 10 ? "#,##0.0" : "#,##0", BigDecimal.valueOf(Math.abs(shown))) + " %";
        return shown == 0 ? "0,0 %" : (shown < 0 ? "−" : "+") + text;
    }

    /** A share or a size without its sign and without decimals: "43 %". */
    public static String wholePercent(double value) {
        return format("#,##0", BigDecimal.valueOf(Math.abs(value))) + " %";
    }

    private static String format(String pattern, BigDecimal value) {
        DecimalFormat format = new DecimalFormat(pattern, SYMBOLS);
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(value);
    }

    /**
     * A number as the user typed it: "1.234,56", "1234,56" or plain "1234.56"; empty when blank or
     * unreadable. A dot before exactly three digits separates thousands, as it does everywhere this
     * application writes numbers: "5.000" is five thousand. Only after a leading zero it is a decimal
     * point, as in "0.125".
     */
    public static Optional<BigDecimal> parse(String text) {
        if (text == null) return Optional.empty();
        String cleaned = text.replaceAll("[€%\\s\\u00a0\\u202f]", "").replace('−', '-');
        if (GROUPED.matcher(cleaned).matches()) cleaned = cleaned.replace(".", "");
        else if (!PLAIN.matcher(cleaned).matches()) return Optional.empty();
        return Optional.of(new BigDecimal(cleaned.replace(',', '.')));
    }

    /** A number for an input field: German decimal comma, no grouping, no trailing zeros beyond two decimals. */
    public static String input(BigDecimal value) {
        if (value == null) return "";
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) stripped = stripped.setScale(0);
        return stripped.toPlainString().replace('.', ',');
    }

    /** A price for an input field, written as everywhere else: "109,70", "10.349,10". */
    static String inputPrice(BigDecimal value) {
        return value == null ? "" : price(value);
    }

    public static String date(LocalDate date) {
        return date == null ? MISSING : DATE.format(date);
    }

    public static Optional<LocalDate> parseDate(String text) {
        if (text == null || text.isBlank()) return Optional.empty();
        try {
            return Optional.of(LocalDate.parse(text.strip(), DATE));
        } catch (DateTimeParseException german) {
            try {
                return Optional.of(LocalDate.parse(text.strip()));
            } catch (DateTimeParseException unreadable) {
                return Optional.empty();
            }
        }
    }

    public static String stamp(Instant at) {
        return at == null ? MISSING : STAMP.format(at.atZone(ZoneId.systemDefault()));
    }

    /** Fee with its certainty, e.g. "3,90 € (geschätzt)"; an unknown fee reads "unbekannt". */
    public static String fee(FeeQuote fee) {
        if (fee == null || fee.status() == FeeStatus.UNKNOWN) return UNKNOWN;
        String amount = fee.total().map(TradingText::money).orElse(UNKNOWN);
        String rest = fee.complete() ? "" : ", Fremdkosten nicht genannt";
        return amount + " (" + fee.status().label() + rest + ")";
    }

    /** A sourced value with where it came from, e.g. "2,12 · Demo-Daten · Demo · 02.03.2026 10:30". */
    public static String sourced(Sourced<BigDecimal> value) {
        if (value == null || !value.available()) {
            return "nicht verfügbar" + (value == null || value.note().isEmpty() ? "" : " (" + value.note() + ")");
        }
        return price(value.value()) + " · " + provenance(value);
    }

    public static String provenance(Sourced<?> value) {
        if (value == null) return DataQuality.UNAVAILABLE.label();
        StringBuilder text = new StringBuilder(value.quality().label());
        if (!value.source().isEmpty()) text.append(" · ").append(value.source());
        if (value.asOf() != null) text.append(" · ").append(stamp(value.asOf()));
        return text.toString();
    }

    /** Holdings in words; an unknown position is never written as zero. */
    public static String holdings(Holdings holdings) {
        if (holdings == null) return "Bestand unbekannt";
        return switch (holdings.status()) {
            case RECONCILED -> holdings.confirmedFlat() ? "kein Bestand (bestätigt)"
                    : quantity(holdings.total()) + " Stück, " + quantity(holdings.reserved()) + " reserviert, "
                    + quantity(holdings.free().orElse(BigDecimal.ZERO)) + " frei";
            case STALE -> (holdings.total() == null ? "Bestand" : quantity(holdings.total()) + " Stück")
                    + " (veraltet, freie Stücke unbekannt)";
            case UNAVAILABLE -> "Bestand nicht verfügbar" + (holdings.note().isEmpty() ? "" : ": " + holdings.note());
            case CONFLICT -> "Bestand widersprüchlich" + (holdings.note().isEmpty() ? "" : ": " + holdings.note())
                    + " Bitte direkt beim Broker prüfen.";
        };
    }

    public static String findings(List<Finding> findings) {
        return findings == null ? "" : findings.stream().map(Finding::message).filter(message -> !message.isBlank())
                .distinct().collect(Collectors.joining("\n"));
    }

    public static String yesNo(Optional<Boolean> value) {
        return value == null || value.isEmpty() ? MISSING : value.get() ? "ja" : "nein";
    }
}
