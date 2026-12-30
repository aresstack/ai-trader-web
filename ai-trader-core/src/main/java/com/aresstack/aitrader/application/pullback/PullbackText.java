package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import com.aresstack.aitrader.domain.pullback.SimilarCases;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Figures, days and times of the pullback radar in German, the same in the window and in the answers of the advisors. */
public final class PullbackText {
    private static final Locale GERMAN = Locale.GERMANY;
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EE dd.MM.", GERMAN);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy", GERMAN);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM., HH:mm", GERMAN).withZone(BERLIN);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", GERMAN).withZone(BERLIN);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy", GERMAN);

    private PullbackText() {
    }

    /** "−8,4 %", "+1,2 %", "0,0 %". */
    public static String percent(double value) {
        return points(value) + " %";
    }

    /** "−8,4" for percentage points. */
    public static String points(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        if (rounded == 0) return "0,0";
        return (rounded < 0 ? "−" : "+") + format("#,##0.0", Math.abs(rounded));
    }

    /** "62 %" of a share between 0 and 1. */
    public static String share(double share) {
        return Math.round(share * 100) + " %";
    }

    public static String price(double value) {
        double size = Math.abs(value);
        return format(size >= 1 || size == 0 ? "#,##0.00" : "0.0000", value).replace("-", "−");
    }

    public static String price(double value, String currency) {
        return price(value) + (currency == null || currency.isBlank() ? "" : " " + ("EUR".equalsIgnoreCase(currency) ? "€" : "USD".equalsIgnoreCase(currency) ? "$" : currency));
    }

    /** "1,2 Mio. $", "340 Tsd. €". */
    public static String amount(double value, String currency) {
        double size = Math.abs(value);
        String unit = currency == null || currency.isBlank() ? "" : " " + ("EUR".equalsIgnoreCase(currency) ? "€" : "USD".equalsIgnoreCase(currency) ? "$" : currency);
        if (size >= 1e9) return format("#,##0.0", value / 1e9) + " Mrd." + unit;
        if (size >= 1e6) return format("#,##0.0", value / 1e6) + " Mio." + unit;
        if (size >= 1e4) return format("#,##0", value / 1e3) + " Tsd." + unit;
        return format("#,##0", value) + unit;
    }

    /** "Di 29.12." */
    public static String day(LocalDate day) {
        // "Di. 29.12." reads like two sentences.
        return day == null ? "" : DAY.format(day).replaceFirst("\\.", "");
    }

    /** "29.12.2026" */
    public static String date(LocalDate day) {
        return day == null ? "" : DATE.format(day);
    }

    public static String month(LocalDate day) {
        return day == null ? "" : MONTH.format(day);
    }

    /** "29.12., 22:10 Uhr", in German time. */
    public static String time(Instant at) {
        return at == null ? "" : TIME.format(at) + " Uhr";
    }

    public static String clock(Instant at) {
        return at == null ? "" : CLOCK.format(at) + " Uhr";
    }

    /** When it was reported, as exactly as the source says. */
    public static String time(CauseReport report) {
        if (report.at() != null) return time(report.at());
        return day(report.day()) + (report.phase().known() ? ", " + report.phase().label() : "");
    }

    /** "−1,1 vom Markt (S&P 500), −2,0 von der Branche (Halbleiter), −5,3 von der Firma". */
    public static String parts(PullbackParts parts) {
        StringBuilder text = new StringBuilder(points(parts.market())).append(" vom Markt (").append(parts.marketName()).append("), ");
        if (parts.sector() != null) {
            text.append(points(parts.sector())).append(" von der Branche").append(parts.sectorName().isEmpty() ? "" : " (" + parts.sectorName() + ")").append(", ");
        }
        return text.append(points(parts.company())).append(" von der Firma").toString();
    }

    /** "Dividendenabschlag von 0,9 Punkten am 14.12.2026 (0,48 USD je Aktie), kein echter Verlust". */
    public static String adjustment(PriceAdjustment adjustment) {
        String detail = adjustment.detail().isEmpty() ? "" : " (" + adjustment.detail() + ")";
        String text = adjustment.kind() == PriceAdjustment.Kind.SPLIT ? "Aktiensplit " + adjustment.detail()
                : adjustment.kind().label() + detail;
        return text + " am " + date(adjustment.day()) + ": " + points(adjustment.percent()) + " Punkte, kein echter Verlust"
                + (adjustment.certain() ? "" : " (aus den Kursen erkannt)");
    }

    /**
     * The reason in half a sentence, as the list shows it. A price that moved no more than usual needs none, as
     * long as nobody reported one.
     */
    public static String reason(Pullback row) {
        if (row.noLoss() && row.finding().causes().isEmpty()) return row.adjustment().kind().label() + (row.adjustment().detail().isEmpty() ? "" : " " + row.adjustment().detail());
        if (row.slight() && row.finding().leading().filter(cause -> !cause.reports().isEmpty()).isEmpty()) return "übliche Schwankung";
        return row.finding().brief();
    }

    /** "von 92,00 $ auf 84,27 $". */
    public static String way(PullbackDrop drop, String currency) {
        return "von " + price(drop.before(), currency) + " auf " + price(drop.price(), currency);
    }

    /** "in 62 % höher (sonst 55 %), im Mittel +2,1 % (sonst +0,9 %)". */
    public static String outcome(SimilarCases.Outcome outcome) {
        return "in " + share(outcome.higher()) + " höher (sonst " + share(outcome.usualHigher()) + "), im Mittel " + percent(outcome.mean())
                + " (sonst " + percent(outcome.usualMean()) + ")";
    }

    /**
     * "Die Hälfte dieser Fälle hatte den Rückgang nach 34 Handelstagen aufgeholt. Ein Schein sollte deshalb noch
     * mindestens 5 Monate laufen." Empty with too few cases.
     *
     * @param product what the user trades, as the subject of a sentence, e.g. "Ein Optionsschein"; empty for shares
     */
    public static String recovery(SimilarCases cases, String product) {
        if (cases == null || cases.recovery() == null || !cases.recovery().enough()) return "";
        SimilarCases.Recovery recovery = cases.recovery();
        if (recovery.sessions() <= 0) {
            return "Nur " + share(recovery.share()) + " dieser Fälle hatten den Rückgang binnen eines Jahres aufgeholt.";
        }
        String text = "Die Hälfte dieser Fälle hatte den Rückgang nach " + recovery.sessions() + (recovery.sessions() == 1 ? " Handelstag" : " Handelstagen") + " aufgeholt.";
        if (product == null || product.isBlank()) return text;
        return text + " " + product + " sollte deshalb noch mindestens " + recovery.months().orElse(2) + " Monate laufen.";
    }

    /** One line for the list: "62 % höher nach 20 Tagen", or that there are too few cases. */
    public static String brief(SimilarCases cases) {
        if (cases == null) return "";
        if (!cases.enough()) return "zu wenige Fälle";
        return cases.after(20).filter(outcome -> outcome.count() >= SimilarCases.ENOUGH)
                .map(outcome -> share(outcome.higher()) + " höher, im Mittel " + percent(outcome.mean())).orElse("zu wenige Fälle");
    }

    private static String format(String pattern, double value) {
        return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(GERMAN)).format(value);
    }
}
