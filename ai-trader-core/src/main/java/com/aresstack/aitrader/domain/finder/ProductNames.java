package com.aresstack.aitrader.domain.finder;

import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Names for products as people say them, e.g. "Call 120 USD bis 18.09.26". The provider's hit lists show a
 * WKN and figures but no name.
 */
public final class ProductNames {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yy");
    private static final String ENDLESS = "endlos";
    private static final Pattern LAST_DAY = Pattern.compile(" bis \\d\\d\\.(\\d\\d)\\.(\\d\\d)$");

    private ProductNames() {
    }

    /** What the product is and the figures that tell it from the next one, without its underlying. */
    public static String of(DerivativeTerms terms) {
        return of(terms, terms.underlyingCurrency());
    }

    /** @param unit what stands behind a level of the underlying; empty for an index, whose levels are points */
    public static String of(DerivativeTerms terms, String unit) {
        CertificateTerms more = terms.certificate();
        String end = end(terms);
        return switch (terms.type()) {
            case CLASSIC_CALL, CLASSIC_PUT -> join(" ", terms.type().label(), level(unit, terms.strike()), end);
            case DISCOUNT_CALL, DISCOUNT_PUT, RANGE_CERTIFICATE -> join(" ", terms.type().label().replace("Bandbreiten-Zertifikat", "Sprint"),
                    terms.cap() == null ? level(unit, terms.strike()) : between(terms.strike(), terms.cap(), unit), end);
            case TURBO_LONG, TURBO_SHORT -> join(", ", terms.type().label(), named("K.-o.", level(unit, terms.barrier() == null ? terms.strike() : terms.barrier())), end);
            case FACTOR_LONG, FACTOR_SHORT -> "Faktor " + (more.factor() == null ? "" : number(more.factor()) + " ") + (terms.type().gainsWhenUnderlyingRises() ? "Long" : "Short");
            case DISCOUNT_CERTIFICATE -> join(", ", "Discount", named("Obergrenze", level(unit, terms.cap())), end);
            case BONUS_CERTIFICATE -> join(", ", join(" ", terms.cap() == null ? "Bonus" : "Capped Bonus", number(more.bonusLevel())), named("Barriere", level(unit, terms.barrier())), end);
            case REVERSE_BONUS_CERTIFICATE -> join(", ", join(" ", "Reverse-Bonus", number(more.bonusLevel())), named("Barriere", level(unit, terms.barrier())), end);
            case EXPRESS_CERTIFICATE -> join(", ", join(" ", "Express", percent(more.coupon())), named("Barriere", level(unit, terms.barrier())), end);
            case REVERSE_CONVERTIBLE -> join(", ", join(" ", "Aktienanleihe", percent(more.coupon())), named("Basispreis", level(unit, terms.strike())), end);
            case OUTPERFORMANCE_CERTIFICATE -> join(", ", join(" ", "Outperformance", percent(more.participation())), named("ab", level(unit, terms.strike())), end);
            case CAPITAL_PROTECTION -> join(", ", join(" ", "Kapitalschutz", percent(more.protection())), end);
            case UNDERLYING -> terms.product().label();
            default -> join(", ", terms.type().label(), end);
        };
    }

    /**
     * The name in a list of products on one underlying, where its currency need not be said again and again.
     *
     * @param kind    what all products of a kind have in common, e.g. "Discount-Call"; empty when it cannot be told apart
     * @param figures what tells this one from the next, e.g. "120–140 bis 18.09.26"
     */
    public record Brief(String kind, String figures) {
        /** "Discount-Call 120–140 bis 18.09.26". */
        public String whole() {
            return join(" ", kind, figures);
        }
    }

    public static Brief brief(DerivativeTerms terms) {
        CertificateTerms more = terms.certificate();
        String end = end(terms), until = end.equals(ENDLESS) ? "" : end;
        return switch (terms.type()) {
            case CLASSIC_CALL, CLASSIC_PUT -> new Brief(terms.type().label(), join(" ", number(terms.strike()), end));
            case DISCOUNT_CALL, DISCOUNT_PUT -> new Brief(terms.type().label(), join(" ", range(terms), end));
            case RANGE_CERTIFICATE -> new Brief("Sprint", join(" ", range(terms), end));
            case TURBO_LONG, TURBO_SHORT -> new Brief(terms.type().label(), join(", ", named("K.-o.", number(terms.barrier() == null ? terms.strike() : terms.barrier())), until));
            case FACTOR_LONG, FACTOR_SHORT -> new Brief("", of(terms));
            case DISCOUNT_CERTIFICATE -> new Brief("Discount", join(" ", number(terms.cap()), end));
            case BONUS_CERTIFICATE -> new Brief(terms.cap() == null ? "Bonus" : "Capped Bonus", join(", ", number(more.bonusLevel()), named("Barriere", number(terms.barrier())), end));
            case REVERSE_BONUS_CERTIFICATE -> new Brief("Reverse-Bonus", join(", ", number(more.bonusLevel()), named("Barriere", number(terms.barrier())), end));
            case EXPRESS_CERTIFICATE -> new Brief("Express", join(", ", percent(more.coupon()), named("Barriere", number(terms.barrier())), end));
            case REVERSE_CONVERTIBLE -> new Brief("Aktienanleihe", join(", ", percent(more.coupon()), named("Basis", number(terms.strike())), end));
            case OUTPERFORMANCE_CERTIFICATE -> new Brief("Outperformance", join(", ", percent(more.participation()), named("ab", number(terms.strike())), end));
            case CAPITAL_PROTECTION -> new Brief("Kapitalschutz", join(", ", percent(more.protection()), end));
            default -> new Brief("", of(terms));
        };
    }

    /** The same name where there is little room: "Discount-Call 120–140 09/26". */
    public static String shorter(String name) {
        return LAST_DAY.matcher(name).replaceFirst(" $1/$2");
    }

    private static String range(DerivativeTerms terms) {
        return terms.cap() == null ? number(terms.strike()) : terms.strike() == null ? number(terms.cap()) : number(terms.strike()) + "–" + number(terms.cap());
    }

    private static String end(DerivativeTerms terms) {
        LocalDate last = terms.valuationDate() == null ? terms.maturity() : terms.valuationDate();
        return last == null ? ENDLESS : "bis " + DAY.format(last);
    }

    private static String between(BigDecimal from, BigDecimal to, String unit) {
        return from == null ? level(unit, to) : number(from) + "–" + level(unit, to);
    }

    private static String level(String unit, BigDecimal value) {
        return value == null ? "" : join(" ", number(value), unit);
    }

    private static String named(String name, String value) {
        return value.isEmpty() ? "" : name + " " + value;
    }

    private static String percent(BigDecimal fraction) {
        return fraction == null ? "" : new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(fraction.movePointRight(2)) + " %";
    }

    /** Whole numbers without decimals, everything else with at least two. */
    private static String number(BigDecimal value) {
        if (value == null) return "";
        BigDecimal plain = value.setScale(Math.min(4, Math.max(0, value.stripTrailingZeros().scale())), RoundingMode.HALF_UP).stripTrailingZeros();
        int digits = plain.scale() <= 0 ? 0 : Math.max(2, plain.scale());
        return String.format(Locale.GERMANY, "%,." + digits + "f", plain);
    }

    private static String join(String between, String... parts) {
        List<String> said = new ArrayList<>();
        for (String part : parts) if (part != null && !part.isBlank()) said.add(part);
        return String.join(between, said);
    }
}
