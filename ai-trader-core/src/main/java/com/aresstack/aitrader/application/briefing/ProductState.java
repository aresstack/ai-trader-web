package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

/**
 * How a warrant, a knock-out product or a certificate stands: what it bets on, how far the levels that
 * matter are away, and how long it still runs.
 *
 * @param terms           the contract terms as far as they are known
 * @param underlying      the security the product follows; null when unknown
 * @param underlyingPrice its price in the currency the levels are quoted in; null when unknown
 * @param price           the product's own price; null when unknown
 */
public record ProductState(DerivativeTerms terms, Instrument underlying, BigDecimal underlyingPrice, BigDecimal price) {
    /** A distance that can be lost within days. */
    private static final double CLOSE = 5;
    private static final long SOON_DAYS = 30;

    /** One fact about the product with its explanation for someone who never bought one. */
    public record Line(String label, String value, String explanation) {
    }

    /** What the product does, e.g. "Knock-out-Schein auf Demo US Corp, gewinnt bei steigendem Kurs". */
    public String summary() {
        ProductType type = terms.type();
        String on = underlying == null ? "" : " auf " + underlying.name();
        String kind = type == ProductType.UNKNOWN ? "Derivat" : type.label();
        if (!type.leveraged()) return kind + on;
        return kind + on + (type.gainsWhenUnderlyingRises() ? ", gewinnt, wenn der Kurs steigt" : ", gewinnt, wenn der Kurs fällt");
    }

    /**
     * Distance from the underlying's price to a level, in percent of the price, positive as long as the
     * product stands on the good side of it.
     */
    private OptionalDouble distance(BigDecimal level) {
        if (level == null || underlyingPrice == null || underlyingPrice.signum() <= 0) return OptionalDouble.empty();
        double distance = underlyingPrice.subtract(level).doubleValue() / underlyingPrice.doubleValue() * 100;
        return OptionalDouble.of(terms.type().gainsWhenUnderlyingRises() ? distance : -distance);
    }

    /** How far the price may move against the product before it ends worthless; empty for products without a barrier. */
    public OptionalDouble toKnockOut() {
        return terms.type().hasBarrier() ? distance(terms.barrier()) : OptionalDouble.empty();
    }

    /** How far the underlying stands on the profitable side of the strike; negative while it is out of the money. */
    public OptionalDouble inTheMoney() {
        return distance(terms.strike());
    }

    /** How many times the underlying's move the product makes without counting its time value; empty when it cannot be computed. */
    public OptionalDouble leverage() {
        if (price == null || price.signum() <= 0 || underlyingPrice == null || terms.ratio() == null || terms.ratio().signum() <= 0) return OptionalDouble.empty();
        if (terms.needsFx()) return OptionalDouble.empty();
        return OptionalDouble.of(underlyingPrice.multiply(terms.ratio()).divide(price, MathContext.DECIMAL32).doubleValue());
    }

    public LocalDate end() {
        return terms.valuationDate() != null ? terms.valuationDate() : terms.maturity();
    }

    /** The one thing to know today: gone, close to the barrier, running out, or in good order. */
    public String text(LocalDate today) {
        OptionalDouble barrier = toKnockOut();
        if (barrier.isPresent() && barrier.getAsDouble() <= 0) return "Die Knock-out-Schwelle ist erreicht, der Schein ist verfallen";
        if (end() != null && end().isBefore(today)) return "Abgelaufen am " + BriefingText.day(end(), today);
        if (barrier.isPresent() && barrier.getAsDouble() < CLOSE) return "Vorsicht: Nur noch " + BriefingText.percent(barrier.getAsDouble()) + " bis zum Knock-out";
        long days = end() == null ? Long.MAX_VALUE : ChronoUnit.DAYS.between(today, end());
        if (days <= SOON_DAYS) return days == 0 ? "Läuft heute ab" : days == 1 ? "Läuft morgen ab" : "Läuft in " + days + " Tagen ab";
        if (barrier.isPresent()) return BriefingText.percent(barrier.getAsDouble()) + " bis zum Knock-out";
        OptionalDouble money = inTheMoney();
        if (money.isPresent() && terms.type().leveraged()) {
            return money.getAsDouble() >= 0 ? "Im Geld: Der Kurs steht " + BriefingText.percent(money.getAsDouble()) + " auf der richtigen Seite"
                    : "Aus dem Geld: Der Kurs muss noch " + BriefingText.percent(-money.getAsDouble()) + " laufen";
        }
        return end() == null ? "Ohne festes Ende" : "Läuft noch bis " + BriefingText.day(end(), today);
    }

    /** The numbers behind it, the most important first. */
    public List<Line> lines(LocalDate today) {
        List<Line> lines = new ArrayList<>();
        String currency = terms.underlyingCurrency();
        if (underlying != null && underlyingPrice != null) {
            lines.add(new Line("Basiswert", underlying.name() + " " + BriefingText.price(underlyingPrice, currency), "Das Wertpapier, dessen Kurs das Produkt folgt."));
        } else if (underlying != null) {
            lines.add(new Line("Basiswert", underlying.name(), "Das Wertpapier, dessen Kurs das Produkt folgt."));
        }
        if (terms.barrier() != null) {
            lines.add(new Line(terms.type().hasBarrier() ? "Knock-out" : "Barriere", BriefingText.price(terms.barrier(), currency) + away(toKnockOut()),
                    terms.type().hasBarrier() ? "Berührt der Basiswert diese Marke, ist der Schein sofort wertlos oder fast wertlos."
                            : "Berührt der Basiswert diese Marke, geht der Schutz oder der Bonus verloren."));
        }
        if (terms.strike() != null && (terms.barrier() == null || terms.strike().compareTo(terms.barrier()) != 0)) {
            lines.add(new Line("Basispreis", BriefingText.price(terms.strike(), currency),
                    "Ab diesem Kurs des Basiswerts ist der Schein am Ende etwas wert."));
        }
        if (terms.cap() != null) lines.add(new Line("Obergrenze", BriefingText.price(terms.cap(), currency), "Über dieser Marke gewinnt das Produkt nichts mehr dazu."));
        leverage().ifPresent(value -> lines.add(new Line("Hebel", BriefingText.number(value, value < 10 ? 1 : 0),
                "Bewegt sich der Basiswert um 1 %, bewegt sich der Schein ungefähr um so viele Prozent, nach oben wie nach unten.")));
        if (end() != null) {
            lines.add(new Line("Laufzeit", BriefingText.shortDay(end()) + " (" + BriefingText.until(end(), today) + ")",
                    "An diesem Tag wird abgerechnet. Ein Schein verliert bis dahin jeden Tag etwas an Wert."));
        }
        if (terms.ratio() != null) {
            lines.add(new Line("Bezugsverhältnis", BriefingText.number(terms.ratio(), 4), "Auf wie viele Stück des Basiswerts sich ein Schein bezieht. 0,1 heißt: Zehn Scheine stehen für eine Aktie."));
        }
        if (!terms.issuer().isBlank()) lines.add(new Line("Herausgeber", terms.issuer(), "Geht diese Bank pleite, ist auch das Produkt wertlos."));
        return lines;
    }

    private static String away(OptionalDouble distance) {
        return distance.isEmpty() ? "" : distance.getAsDouble() <= 0 ? " (erreicht)" : " (" + BriefingText.percent(distance.getAsDouble()) + " entfernt)";
    }
}
