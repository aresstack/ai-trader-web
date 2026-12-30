package com.aresstack.aitrader.domain.currency;

import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

/**
 * What one unit of a currency costs in another one, with the day and the source it comes from.
 *
 * @param from    currency or price unit that is converted
 * @param to      currency the result is in
 * @param value   units of {@code to} for one unit of {@code from}
 * @param day     day the rate belongs to; {@code null} between identical currencies
 * @param asOf    moment the rate refers to; {@code null} between identical currencies
 * @param source  short name of the source, e.g. "Referenzkurs der EZB"
 */
public record ExchangeRate(String from, String to, BigDecimal value, Kind kind, LocalDate day, Instant asOf, String source,
                           DataQuality quality) {
    /** Enough digits that an amount converted back and forth stays the same to a fraction of a cent. */
    public static final MathContext PRECISION = new MathContext(16);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm");

    public enum Kind {
        /** Both sides are the same currency. */
        SAME,
        /** A price of the running currency market. */
        QUOTED,
        /** The daily rate of a central bank. */
        REFERENCE
    }

    public ExchangeRate {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(quality, "quality");
        if (value == null || value.signum() <= 0) throw new IllegalArgumentException("An exchange rate is greater than zero.");
        source = source == null ? "" : source;
    }

    /** The amount in {@link #to}, unrounded. */
    public Money convert(Money amount) {
        if (!CurrencyUnit.same(amount.currency(), from)) {
            throw new IllegalArgumentException("The rate converts " + from + ", not " + amount.currency() + ".");
        }
        return new Money(convert(amount.amount()), to);
    }

    /** An amount or a price of {@link #from} in {@link #to}, unrounded. */
    public BigDecimal convert(BigDecimal amount) {
        return kind == Kind.SAME && value.compareTo(BigDecimal.ONE) == 0 ? amount : amount.multiply(value, PRECISION);
    }

    /** The same rate read the other way round. */
    public ExchangeRate inverse() {
        return new ExchangeRate(to, from, BigDecimal.ONE.divide(value, PRECISION), kind, day, asOf, source, quality);
    }

    public boolean same() {
        return kind == Kind.SAME;
    }

    /** The value with its provenance, for calculations that carry it along. */
    public Sourced<BigDecimal> sourced() {
        return new Sourced<>(value, asOf, source, quality, null, same() ? "" : origin());
    }

    /** Where the rate comes from, e.g. "Referenzkurs der EZB vom 29.12.2026"; empty between identical currencies. */
    public String origin() {
        if (same()) return "";
        if (kind == Kind.QUOTED && asOf != null) return source + ", " + TIME.format(asOf.atZone(ZoneId.systemDefault())) + " Uhr";
        return day == null ? source : source + " vom " + DAY.format(day);
    }

    /** The rate as people quote it, with the euro in front when it is one of the two: "1 EUR = 1,0662 USD". */
    public String text() {
        if (to.equals("EUR") && !from.equals("EUR")) return inverse().text();
        // Five meaningful digits, as the rates are published; at least the cents.
        int decimals = Math.max(2, 5 - (value.precision() - value.scale()));
        return "1 " + from + " = " + String.format(Locale.GERMANY, "%,." + decimals + "f", value) + " " + to;
    }

    /** Rate and origin in one line, for a tooltip; empty between identical currencies. */
    public String describe() {
        return same() ? "" : text() + ", " + origin();
    }
}
