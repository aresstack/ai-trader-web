package com.aresstack.aitrader.domain.finder;

import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Names for products as people say them, e.g. "Call 120 USD bis 18.09.26". The provider's hit lists show a
 * WKN and figures but no name.
 */
public final class ProductNames {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yy");

    private ProductNames() {
    }

    /** What the product is and the figures that tell it from the next one, without its underlying. */
    public static String of(DerivativeTerms terms) {
        CertificateTerms more = terms.certificate();
        String end = end(terms);
        return switch (terms.type()) {
            case CLASSIC_CALL, CLASSIC_PUT -> join(" ", terms.type().label(), level(terms, terms.strike()), end);
            case DISCOUNT_CALL, DISCOUNT_PUT, RANGE_CERTIFICATE -> join(" ", terms.type().label().replace("Bandbreiten-Zertifikat", "Sprint"),
                    terms.cap() == null ? level(terms, terms.strike()) : between(terms.strike(), terms.cap(), terms), end);
            case TURBO_LONG, TURBO_SHORT -> join(", ", terms.type().label(), named("K.-o.", level(terms, terms.barrier() == null ? terms.strike() : terms.barrier())), end);
            case FACTOR_LONG, FACTOR_SHORT -> "Faktor " + (more.factor() == null ? "" : number(more.factor()) + " ") + (terms.type().gainsWhenUnderlyingRises() ? "Long" : "Short");
            case DISCOUNT_CERTIFICATE -> join(", ", "Discount", named("Obergrenze", level(terms, terms.cap())), end);
            case BONUS_CERTIFICATE -> join(", ", join(" ", terms.cap() == null ? "Bonus" : "Capped Bonus", number(more.bonusLevel())), named("Barriere", level(terms, terms.barrier())), end);
            case REVERSE_BONUS_CERTIFICATE -> join(", ", join(" ", "Reverse-Bonus", number(more.bonusLevel())), named("Barriere", level(terms, terms.barrier())), end);
            case EXPRESS_CERTIFICATE -> join(", ", join(" ", "Express", percent(more.coupon())), named("Barriere", level(terms, terms.barrier())), end);
            case REVERSE_CONVERTIBLE -> join(", ", join(" ", "Aktienanleihe", percent(more.coupon())), named("Basispreis", level(terms, terms.strike())), end);
            case OUTPERFORMANCE_CERTIFICATE -> join(", ", join(" ", "Outperformance", percent(more.participation())), named("ab", level(terms, terms.strike())), end);
            case CAPITAL_PROTECTION -> join(", ", join(" ", "Kapitalschutz", percent(more.protection())), end);
            case UNDERLYING -> terms.product().label();
            default -> join(", ", terms.type().label(), end);
        };
    }

    private static String end(DerivativeTerms terms) {
        LocalDate last = terms.valuationDate() == null ? terms.maturity() : terms.valuationDate();
        return last == null ? "endlos" : "bis " + DAY.format(last);
    }

    private static String between(BigDecimal from, BigDecimal to, DerivativeTerms terms) {
        return from == null ? level(terms, to) : number(from) + "–" + level(terms, to);
    }

    private static String level(DerivativeTerms terms, BigDecimal value) {
        return value == null ? "" : join(" ", number(value), terms.underlyingCurrency());
    }

    private static String named(String name, String value) {
        return value.isEmpty() ? "" : name + " " + value;
    }

    private static String percent(BigDecimal fraction) {
        return fraction == null ? "" : number(fraction.movePointRight(2)) + " %";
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
