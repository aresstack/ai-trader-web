package demo.ui.fx.research.etf;

import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

/** German number and time texts of the ETF screener; an unknown value reads "offen", never zero. */
final class EtfText {
    static final String OPEN = "offen";
    private static final DecimalFormatSymbols SYMBOLS = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm");

    private EtfText() {
    }

    /** A number the user typed, with a decimal comma or point; {@code null} when it is none. */
    static BigDecimal number(String text) {
        if (text == null) return null;
        String cleaned = text.strip().replace("€", "").replace("EUR", "").replace(" ", "").replace("\u00a0", "");
        if (cleaned.isEmpty()) return null;
        // "2.000" is two thousand for a German reader; with a comma the points are thousands separators anyway.
        if (cleaned.contains(",") || cleaned.matches("-?\\d{1,3}(\\.\\d{3})+")) cleaned = cleaned.replace(".", "").replace(',', '.');
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException noNumber) {
            return null;
        }
    }

    /** A price with at least two and at most four decimals. */
    static String price(BigDecimal value) {
        if (value == null) return "–";
        return new DecimalFormat("#,##0.00##", SYMBOLS).format(value);
    }

    static String price(Optional<BigDecimal> value) {
        return value.map(EtfText::price).orElse("–");
    }

    static String amount(BigDecimal value) {
        return new DecimalFormat("#,##0.00", SYMBOLS).format(value.setScale(2, RoundingMode.HALF_UP));
    }

    static String money(Money money) {
        return amount(money.amount()) + " " + money.currency();
    }

    static String money(Optional<Money> money) {
        return money.map(EtfText::money).orElse(OPEN);
    }

    static String quantity(BigDecimal value) {
        return new DecimalFormat("#,##0.####", SYMBOLS).format(value);
    }

    static String percent(BigDecimal value) {
        return new DecimalFormat("+#,##0.00;-#,##0.00", SYMBOLS).format(value) + " %";
    }

    /** Total of a fee with its certainty, e.g. "12,40 EUR (geschätzt)". */
    static String fee(FeeQuote quote) {
        if (quote.status() == FeeStatus.UNKNOWN || quote.total().isEmpty()) return OPEN;
        return money(quote.total().get()) + (quote.complete() ? "" : " + Fremdkosten offen");
    }

    static String time(Optional<Instant> at, Instant now) {
        if (at.isEmpty()) return "–";
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = at.get().atZone(zone).toLocalDate();
        return (day.equals(now.atZone(zone).toLocalDate()) ? TIME : DATE_TIME).format(at.get().atZone(zone));
    }

    static String stamp(Instant at) {
        return at == null ? "–" : DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(at.atZone(ZoneId.systemDefault()));
    }

    /** A large amount in millions or billions, e.g. "4,25 Mrd. USD". */
    static String assets(Money volume) {
        if (volume == null) return OPEN;
        BigDecimal amount = volume.amount();
        if (amount.compareTo(new BigDecimal("1000000000")) >= 0) return amount(amount.movePointLeft(9)) + " Mrd. " + volume.currency();
        if (amount.compareTo(new BigDecimal("1000000")) >= 0) return amount(amount.movePointLeft(6)) + " Mio. " + volume.currency();
        return money(volume);
    }

    /** A fund volume as the filter field shows it: millions and the currency, e.g. "500 USD". */
    static String millions(Money volume) {
        BigDecimal value = volume.amount().movePointLeft(6).stripTrailingZeros();
        return value.toPlainString().replace('.', ',') + " " + volume.currency();
    }

    /**
     * Read "500" or "500 USD" as a fund volume in millions; without currency the given one applies.
     * {@code null} when the text is no positive number.
     */
    static Money millions(String text, String currency) {
        if (text == null) return null;
        String value = text.strip();
        String unit = currency;
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("^(.*?)\\s*([A-Za-z]{3})$").matcher(value);
        if (matcher.matches()) {
            value = matcher.group(1);
            unit = matcher.group(2).toUpperCase(Locale.ROOT);
        }
        BigDecimal number = number(value);
        return number == null || number.signum() <= 0 ? null : new Money(number.movePointRight(6), unit);
    }
}
