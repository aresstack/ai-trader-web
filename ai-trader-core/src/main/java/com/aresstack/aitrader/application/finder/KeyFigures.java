package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductPurchase;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The technical figures of a product for one who knows them or wants to learn them: only those that mean something for
 * its kind, under the names the glossary explains. Worked out from terms and quote, so they are there whether the
 * provider lists them or not.
 */
public final class KeyFigures {
    /** @param name as the glossary knows it, e.g. "Bezugsverhältnis" */
    public record Figure(String name, String text) {
    }

    private static final double UNCAPPED = 1e-6;

    private final List<Figure> figures = new ArrayList<>();
    private final ProductAnswer answer;
    private final DerivativeTerms terms;
    private final ProductCurve curve;
    private final String unit;
    private final LocalDate today;
    private final double now, ask, middle;
    /** Units of the underlying's currency for one of the product's; not a number while it is needed but unknown. */
    private final double rate;

    private KeyFigures(ProductPurchase purchase, String unit, BigDecimal perEuro, LocalDate today) {
        this.answer = purchase.answer();
        this.terms = answer.terms();
        this.curve = purchase.curve();
        this.unit = unit;
        this.today = today;
        now = curve.start();
        ask = answer.ask().doubleValue();
        middle = curve.price();
        rate = !terms.needsFx() || ProductPricing.inSettlementCurrency(terms.type()) ? 1 : perEuro == null ? Double.NaN : perEuro.doubleValue();
    }

    /**
     * @param unit    what levels of the underlying are written in, see {@link FittingProducts.Result#unit()}
     * @param perEuro units of the underlying's currency for one of the currency the product trades in; null when not needed or unknown
     */
    public static List<Figure> of(ProductPurchase purchase, String unit, BigDecimal perEuro, LocalDate today) {
        KeyFigures figures = new KeyFigures(purchase, unit, perEuro, today);
        figures.collect();
        return List.copyOf(figures.figures);
    }

    private void collect() {
        CertificateTerms more = terms.certificate();
        switch (terms.type()) {
            case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT -> {
                level("Basispreis", terms.strike());
                level("Cap", terms.cap());
                term();
                ratio();
                inner().ifPresent(inner -> {
                    price("Innerer Wert", inner);
                    price("Zeitwert", Math.max(0, middle - inner));
                });
                premium();
                gearing();
                sensitivities();
            }
            case TURBO_LONG, TURBO_SHORT -> {
                barrier("Knock-out-Schwelle", "Abstand zum Knock-out");
                level("Basispreis", terms.strike());
                term();
                ratio();
                gearing();
                inner().ifPresent(inner -> price("Innerer Wert", inner));
                premium();
            }
            case FACTOR_LONG, FACTOR_SHORT -> {
                if (more.factor() != null) add("Hebel", AlertText.number(more.factor()) + ", jeden Tag neu");
                term();
            }
            case DISCOUNT_CERTIFICATE -> {
                level("Cap", terms.cap());
                share().ifPresent(share -> percent("Discount", 1 - share / now));
                highest();
                quiet();
                term();
                ratio();
            }
            case BONUS_CERTIFICATE, REVERSE_BONUS_CERTIFICATE -> {
                level("Bonusbetrag", more.bonusLevel());
                barrier("Barriere", "Abstand zur Barriere");
                level("Cap", terms.cap());
                if (more.bonusLevel() != null) gain("Bonusrendite", atEnd(more.bonusLevel().doubleValue()));
                highest();
                if (terms.type().gainsWhenUnderlyingRises()) share().ifPresent(share -> percent("Aufgeld", share / now - 1));
                term();
                ratio();
            }
            case EXPRESS_CERTIFICATE -> {
                if (more.coupon() != null) percent("Kupon", more.coupon().doubleValue());
                level("Auszahlungslevel", more.redemptionLevel() == null ? terms.strike() : more.redemptionLevel());
                more.observationDays().stream().filter(day -> day.isAfter(today)).findFirst().or(() -> Optional.ofNullable(terms.valuationDate()))
                        .ifPresent(day -> add("Nächster Bewertungstermin", OpinionText.shortDay(day)));
                barrier("Barriere", "Abstand zur Barriere");
                nominal();
                term();
            }
            case REVERSE_CONVERTIBLE -> {
                if (more.coupon() != null) percent("Kupon", more.coupon().doubleValue());
                level("Basispreis", terms.strike());
                barrier("Barriere", "Abstand zur Barriere");
                highest();
                quiet();
                nominal();
                term();
            }
            case RANGE_CERTIFICATE -> {
                level("Basispreis", terms.strike());
                level("Cap", terms.cap());
                highest();
                quiet();
                term();
                ratio();
            }
            case OUTPERFORMANCE_CERTIFICATE -> {
                level("Basispreis", terms.strike());
                if (more.participation() != null) percent("Partizipationsrate", more.participation().doubleValue());
                level("Cap", terms.cap());
                share().ifPresent(share -> percent("Aufgeld", share / now - 1));
                term();
                ratio();
            }
            case CAPITAL_PROTECTION -> {
                if (more.protection() != null) percent("Kapitalschutz", more.protection().doubleValue());
                if (more.participation() != null) percent("Partizipationsrate", more.participation().doubleValue());
                level("Basispreis", terms.strike());
                level("Cap", terms.cap());
                if (terms.cap() != null) highest();
                nominal();
                term();
            }
            case INDEX_CERTIFICATE, BASKET_CERTIFICATE -> {
                ratio();
                share().ifPresent(share -> percent("Aufgeld", share / now - 1));
                term();
            }
            case UNDERLYING, OTHER_CERTIFICATE, UNKNOWN -> {
                return;
            }
        }
        if (answer.bid() != null && ask > 0) percent("Spanne", (ask - answer.bid().doubleValue()) / ask);
        if (terms.quanto() || !terms.underlyingCurrency().isEmpty() && !terms.settlementCurrency().isEmpty() && !terms.underlyingCurrency().equalsIgnoreCase(terms.settlementCurrency())) {
            add("Währungsgesichert", terms.quanto() ? "ja" : "nein");
        }
    }

    // ── What has to be worked out ───────────────────────────────

    /** What the price of the product comes to for one whole underlying, in the currency of the underlying. */
    private Optional<Double> share() {
        if (terms.ratio() == null || terms.ratio().signum() <= 0 || Double.isNaN(rate)) return Optional.empty();
        return Optional.of(middle * rate / terms.ratio().doubleValue());
    }

    /** What the product would pay if it ended now. */
    private Optional<Double> inner() {
        if (terms.strike() == null || terms.ratio() == null || Double.isNaN(rate)) return Optional.empty();
        double strike = terms.strike().doubleValue(), reached = terms.cap() == null ? now : terms.type().gainsWhenUnderlyingRises() ? Math.min(now, terms.cap().doubleValue()) : Math.max(now, terms.cap().doubleValue());
        return Optional.of(Math.max(0, terms.type().gainsWhenUnderlyingRises() ? reached - strike : strike - reached) * terms.ratio().doubleValue() / rate);
    }

    /** How much further away the share comes by way of the product than by buying it. */
    private void premium() {
        if (terms.strike() == null) return;
        double strike = terms.strike().doubleValue();
        share().ifPresent(share -> percent("Aufgeld", terms.type().gainsWhenUnderlyingRises() ? (strike + share) / now - 1 : 1 - (strike - share) / now));
    }

    private void gearing() {
        share().ifPresent(share -> add("Hebel", one(now / share)));
    }

    private void sensitivities() {
        add("Omega", one(Math.abs(answer.leverage().doubleValue())));
        answer.delta().ifPresent(delta -> add("Delta", String.format(java.util.Locale.GERMANY, "%.2f", delta).replace('-', '−')));
        Valuation.Greeks greeks = answer.greeks().orElse(null);
        if (greeks != null && terms.ratio() != null && terms.ratio().signum() > 0 && !Double.isNaN(rate)) {
            add("Gamma", significant(greeks.gamma().doubleValue() * rate / terms.ratio().doubleValue()));
            add("Theta", significant(greeks.theta().doubleValue()) + " " + AlertText.unit(terms.settlementCurrency()) + " am Tag");
            add("Vega", significant(greeks.vega().doubleValue()) + " " + AlertText.unit(terms.settlementCurrency()));
        }
        answer.impliedVolatility().ifPresent(volatility -> percent("Implizite Volatilität", volatility.doubleValue()));
    }

    /** What a piece pays on its last day at a price of the underlying, the barrier untouched on the way; empty for an endless product. */
    private Optional<Double> atEnd(double underlying) {
        if (curve.days().isEmpty()) return Optional.empty();
        double paid = curve.worth(underlying, curve.days().getAsInt(), 0, false);
        return Double.isNaN(paid) ? Optional.empty() : Optional.of(paid);
    }

    /** The most it can bring until its last day; nothing for a product without an upper limit. */
    private void highest() {
        boolean rises = terms.type().gainsWhenUnderlyingRises();
        Optional<Double> far = atEnd(rises ? now * 5 : now * 0.2), farther = atEnd(rises ? now * 6 : now * 0.1);
        if (far.isEmpty() || farther.isEmpty() || Math.abs(far.get() - farther.get()) > UNCAPPED * middle) return;
        gain("Maximalrendite", far);
    }

    private void quiet() {
        gain("Seitwärtsrendite", atEnd(now));
    }

    // ── Writing them down ───────────────────────────────────────

    private void add(String name, String text) {
        figures.add(new Figure(name, text));
    }

    private void level(String name, BigDecimal level) {
        if (level != null) add(name, OpinionText.price(level, unit));
    }

    /** A price of one piece. */
    private void price(String name, double value) {
        add(name, AlertText.price(BigDecimal.valueOf(value).setScale(value < 1 ? 3 : 2, RoundingMode.HALF_UP), terms.settlementCurrency()));
    }

    private void percent(String name, double fraction) {
        add(name, (fraction < -0.0005 ? "−" : "") + AlertText.percent(fraction * 100));
    }

    /** "4,1 % (9,8 % im Jahr)". */
    private void gain(String name, Optional<Double> paid) {
        if (paid.isEmpty() || ask <= 0) return;
        double whole = paid.get() / ask - 1;
        int days = Math.max(1, curve.days().orElse(365));
        String text = (whole < -0.0005 ? "−" : "") + AlertText.percent(whole * 100);
        add(name, days < 30 ? text : text + " (" + (whole < -0.0005 ? "−" : "") + AlertText.percent(whole * 36500 / days) + " im Jahr)");
    }

    private void barrier(String name, String distance) {
        if (terms.barrier() == null) return;
        level(name, terms.barrier());
        answer.barrierDistance().ifPresent(far -> percent(distance, far.doubleValue()));
    }

    private void term() {
        LocalDate end = terms.valuationDate() == null ? terms.maturity() : terms.valuationDate();
        add("Restlaufzeit", end == null ? "endlos" : OpinionText.about((int) Math.max(1, java.time.temporal.ChronoUnit.DAYS.between(today, end))) + ", bis " + OpinionText.shortDay(end));
    }

    private void ratio() {
        if (terms.ratio() != null) add("Bezugsverhältnis", AlertText.number(terms.ratio()));
    }

    private void nominal() {
        if (terms.certificate().nominal() != null) add("Nennwert", AlertText.number(terms.certificate().nominal()) + " " + AlertText.unit(terms.settlementCurrency()));
    }

    private static String one(double value) {
        return String.format(java.util.Locale.GERMANY, "%.1f", value);
    }

    /** A small figure with two digits that say something: "0,0042", "−0,012". */
    private static String significant(double value) {
        if (value == 0 || Double.isNaN(value)) return "0";
        BigDecimal round = BigDecimal.valueOf(value).round(new MathContext(2, RoundingMode.HALF_UP));
        return String.format(java.util.Locale.GERMANY, "%." + Math.min(6, Math.max(2, round.scale())) + "f", round).replace('-', '−');
    }
}
