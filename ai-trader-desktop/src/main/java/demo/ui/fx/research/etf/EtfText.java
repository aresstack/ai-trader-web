package demo.ui.fx.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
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

/** German number and time texts about ETFs; an unknown value reads "–", never zero. */
final class EtfText {
    static final String NONE = "–";
    private static final DecimalFormatSymbols SYMBOLS = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("d.M. HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN);
    private static final BigDecimal BILLION = new BigDecimal("1000000000"), MILLION = new BigDecimal("1000000");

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

    private static String format(String pattern, BigDecimal value) {
        return new DecimalFormat(pattern, SYMBOLS).format(value);
    }

    // ── What a fund is ──────────────────────────────────────────

    /** Ongoing charges, e.g. "0,20 %", with a third decimal where the fund has one. */
    static String charges(BigDecimal percent) {
        return percent == null ? NONE : format("#,##0.00#", percent) + " %";
    }

    /** The size of a fund the way people say it, e.g. "48,2 Mrd. €" or "920 Mio. €". */
    static String size(Money size) {
        if (size == null) return NONE;
        BigDecimal amount = size.amount();
        boolean billions = amount.compareTo(BILLION) >= 0;
        BigDecimal shown = amount.divide(billions ? BILLION : MILLION, 3, RoundingMode.HALF_UP);
        boolean fine = billions ? shown.compareTo(BigDecimal.valueOf(100)) < 0 : shown.compareTo(BigDecimal.TEN) < 0;
        return format(fine ? "#,##0.0" : "#,##0", shown) + (billions ? " Mrd. " : " Mio. ") + sign(size.currency());
    }

    /** Whether it pays out what its shares pay. */
    static String payout(Distribution distribution) {
        return switch (distribution) {
            case DISTRIBUTING -> "ja";
            case ACCUMULATING -> "nein";
            case UNKNOWN -> NONE;
        };
    }

    static String payoutMeaning(Distribution distribution) {
        return switch (distribution) {
            case DISTRIBUTING -> "Ausschüttend: Dividenden landen auf dem Konto.";
            case ACCUMULATING -> "Thesaurierend: Dividenden bleiben im ETF und lassen seinen Kurs steigen.";
            case UNKNOWN -> "Nicht bekannt";
        };
    }

    /** How the fund follows its index, in a word. */
    static String replication(Replication replication) {
        return switch (replication) {
            case PHYSICAL -> "direkt";
            case SAMPLING -> "Auswahl";
            case SYNTHETIC -> "Swap";
            case UNKNOWN -> NONE;
        };
    }

    static String replicationMeaning(Replication replication) {
        return switch (replication) {
            case PHYSICAL -> "Der ETF kauft, was im Index steckt.";
            case SAMPLING -> "Der ETF kauft die wichtigsten Werte des Index, nicht jeden einzelnen (Sampling).";
            case SYNTHETIC -> "Eine Bank sichert dem ETF die Entwicklung des Index durch ein Tauschgeschäft zu (Swap). Die Aktien des Index hält er nicht unbedingt.";
            case UNKNOWN -> "Nicht bekannt";
        };
    }

    /** How much of a fund something is, e.g. "5,1 %". */
    static String share(double percent) {
        return format("#,##0.0", BigDecimal.valueOf(percent)) + " %";
    }

    static String day(LocalDate day) {
        return DAY.format(day);
    }

    // ── What a purchase costs ───────────────────────────────────

    static String sign(String currency) {
        return switch (currency) {
            case "EUR" -> "€";
            case "USD" -> "$";
            case "GBP" -> "£";
            default -> currency;
        };
    }

    /** A price with at least two and at most four decimals. */
    static String price(BigDecimal value) {
        return value == null ? NONE : format("#,##0.00##", value);
    }

    static String price(Optional<BigDecimal> value) {
        return value.map(EtfText::price).orElse(NONE);
    }

    static String amount(BigDecimal value) {
        return format("#,##0.00", value.setScale(2, RoundingMode.HALF_UP));
    }

    static String money(Money money) {
        return amount(money.amount()) + " " + sign(money.currency());
    }

    static String money(Optional<Money> money) {
        return money.map(EtfText::money).orElse(NONE);
    }

    static String quantity(BigDecimal value) {
        return format("#,##0.####", value);
    }

    /** A change with its sign and always as many decimals. */
    static String percent(BigDecimal value, int decimals) {
        String digits = "#,##0" + (decimals > 0 ? "." + "0".repeat(decimals) : "");
        return new DecimalFormat("+" + digits + ";−" + digits, SYMBOLS).format(value) + " %";
    }

    /** Total of a fee, e.g. "12,40 €", or "ab 12,40 €" where the tariff leaves out what the venue takes. */
    static String fee(FeeQuote quote) {
        if (quote.status() == FeeStatus.UNKNOWN || quote.total().isEmpty()) return NONE;
        return (quote.complete() ? "" : "ab ") + money(quote.total().get());
    }

    static String time(Optional<Instant> at, Instant now) {
        if (at.isEmpty()) return NONE;
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = at.get().atZone(zone).toLocalDate();
        return (day.equals(now.atZone(zone).toLocalDate()) ? TIME : DATE_TIME).format(at.get().atZone(zone));
    }
}
