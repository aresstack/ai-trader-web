package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What a product means for an expectation, in sentences somebody understands who has never bought one. The search
 * window, the suggestions and the advisors say it with the same words. Every sentence is a condition, none a promise.
 */
public final class AnswerText {
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    /** From this loss on it is said that everything is gone. */
    private static final BigDecimal ALL = new BigDecimal("-0.985");

    private final Expectation expectation;
    private final String currency;
    private final LocalDate today;
    /** "die Aktie", "der Index". */
    private final String share;
    private final String pronoun;

    /** @param currency currency of target, stop and all other levels of the underlying; those of an index are said in points */
    public AnswerText(Instrument underlying, Expectation expectation, String currency, LocalDate today) {
        this.expectation = expectation;
        this.currency = FittingProducts.unit(underlying, currency);
        this.today = today;
        share = ProductText.underlying(underlying);
        pronoun = share.startsWith("die ") ? "sie" : "er";
    }

    /** Empty while the search does not know yet what it calculates with. */
    public static Optional<AnswerText> of(FittingProducts.Result result, LocalDate today) {
        return result.expectation() == null ? Optional.empty()
                : Optional.of(new AnswerText(result.request().underlying(), result.expectation(), result.currency(), today));
    }

    // ── Sentences ───────────────────────────────────────────────

    /** The whole story in a few short sentences: the purchase, the target, the bad case, and what else decides about it. */
    public String story(FittingProduct product) {
        List<String> sentences = new ArrayList<>(List.of(purchase(product.answer()), target(product.answer()), bad(product.answer())));
        barrier(product.answer()).ifPresent(sentences::add);
        if (expectation.view() != View.SIDEWAYS && product.family() != ProductFamily.SHARE) sentences.add(quiet(product.answer()));
        breakEven(product.answer()).ifPresent(sentences::add);
        return String.join(" ", sentences);
    }

    /** "120 Stück kosten 984 €." */
    public String purchase(ProductAnswer answer) {
        boolean one = answer.quantity().compareTo(BigDecimal.ONE) == 0;
        return pieces(answer) + (one ? " kostet " : " kosten ") + amount(answer.invested()) + ".";
    }

    /** "120 Stück für 984 €", where there is room for a few words only. */
    public static String bought(ProductAnswer answer) {
        return pieces(answer) + " für " + amount(answer.invested());
    }

    /** "Steigt die Aktie bis zum 30. März auf 212 $, gewinnst du etwa 640 €." */
    public String target(ProductAnswer answer) {
        String level = OpinionText.price(expectation.target(), currency);
        String day = day();
        String condition = switch (expectation.view()) {
            case RISES -> "Steigt " + share + " bis zum " + day + " auf " + level;
            case FALLS -> "Fällt " + share + " bis zum " + day + " auf " + level;
            case SIDEWAYS -> "Steht " + share + " am " + day + " noch bei " + level;
        };
        return condition + ", " + result(answer.atTarget(), answer) + ".";
    }

    /** "Fällt sie stattdessen auf 180 $, verlierst du etwa 98 €." */
    public String bad(ProductAnswer answer) {
        Outcome bad = answer.badCase();
        String away = expectation.view() == View.FALLS ? "Steigt " : "Fällt ";
        String where = expectation.stop() == null ? " stattdessen um " + Expectation.BAD_CASE_PERCENT + " %" : " stattdessen auf " + OpinionText.price(expectation.stop(), currency);
        return away + pronoun + where + (expectation.stop() == null ? "" : " und du verkaufst") + ", " + result(bad, answer) + ".";
    }

    /** "Passiert nichts, verlierst du bis dahin etwa 85 €." */
    public String quiet(ProductAnswer answer) {
        return "Passiert nichts, " + result(answer.unchanged(), answer).replaceFirst("du ", "du bis dahin ") + ".";
    }

    /** What touching the barrier does; empty for a product without one. */
    public Optional<String> barrier(ProductAnswer answer) {
        BigDecimal barrier = answer.terms().barrier();
        if (barrier == null || answer.barrierDistance().isEmpty()) return Optional.empty();
        ProductType type = answer.terms().type();
        boolean above = type == ProductType.TURBO_SHORT || type == ProductType.REVERSE_BONUS_CERTIFICATE;
        String touch = "Berührt " + pronoun + " " + OpinionText.price(barrier, currency) + " (" + AlertText.percent(answer.barrierDistance().get().doubleValue() * 100)
                + (above ? " höher" : " tiefer") + "), ";
        if (type.hasBarrier()) return Optional.of(touch + "ist der Schein sofort wertlos.");
        return switch (type) {
            case BONUS_CERTIFICATE, REVERSE_BONUS_CERTIFICATE -> Optional.of(touch + "ist der Bonus weg.");
            default -> Optional.empty();
        };
    }

    /** "Im Plus bist du dann ab 195,40 $."; empty when there is no such price. */
    public Optional<String> breakEven(ProductAnswer answer) {
        boolean falling = !answer.terms().type().gainsWhenUnderlyingRises();
        return answer.breakEven().map(price -> "Im Plus bist du an diesem Tag " + (falling ? "unter " : "ab ") + ended(OpinionText.price(price, currency)));
    }

    /** "Jeder Tag ohne Bewegung kostet etwa 3,10 €."; empty when a day costs nothing worth mentioning. */
    public Optional<String> perDay(ProductAnswer answer) {
        BigDecimal loss = answer.lossPerDay().amount();
        if (loss.abs().compareTo(new BigDecimal("0.05")) < 0) return Optional.empty();
        return Optional.of("Jeder Tag ohne Bewegung " + (loss.signum() > 0 ? "kostet" : "bringt") + " etwa " + amount(answer.lossPerDay()) + ".");
    }

    /** "Kaufen und wieder verkaufen kostet 28 €: 18 € Spanne und 10 € Gebühren." */
    public String costs(ProductAnswer answer) {
        String spread = amount(answer.spreadCost()) + " Spanne";
        return "Kaufen und wieder verkaufen kostet " + amount(cost(answer)) + ": " + spread
                + answer.fees().map(fees -> " und " + amount(fees) + " Gebühren.").orElse(". Die Gebühren sind nicht bekannt.");
    }

    /** What stands against it: the rules of thumb it does not keep, or that it does not fit at all. */
    public List<String> doubts(FittingProduct product) {
        List<String> doubts = new ArrayList<>();
        if (!product.answer().suitable()) doubts.add(capital(product.answer().fit().label()));
        product.broken().forEach(check -> doubts.add(check.rule().label() + ": " + check.text()));
        return doubts;
    }

    private String result(Outcome outcome, ProductAnswer answer) {
        if (outcome.percent().compareTo(ALL) <= 0) return "ist der ganze Einsatz von " + amount(answer.invested()) + " weg";
        if (outcome.result().amount().abs().compareTo(new BigDecimal("0.5")) < 0) return "kommst du ohne Gewinn und Verlust heraus";
        return (outcome.gain() ? "gewinnst" : "verlierst") + " du etwa " + amount(outcome.result());
    }

    /** The day of the expectation: "30. März". */
    public String day() {
        return OpinionText.day(today.plusDays(expectation.days()), today);
    }

    // ── Figures ─────────────────────────────────────────────────

    /** What buying and selling at once costs, spread and fees together. */
    public static Money cost(ProductAnswer answer) {
        return answer.fees().filter(fees -> fees.currency().equals(answer.spreadCost().currency())).map(fees -> fees.plus(answer.spreadCost())).orElse(answer.spreadCost());
    }

    /** "120 Stück". */
    public static String pieces(ProductAnswer answer) {
        return AlertText.number(answer.quantity()) + " Stück";
    }

    /** "640 €", "3,10 €": cents only where they matter; without a sign. */
    public static String amount(Money money) {
        BigDecimal size = money.amount().abs();
        String number = new DecimalFormat(size.compareTo(new BigDecimal("9.995")) < 0 ? "0.00" : "#,##0", GERMAN).format(size.setScale(4, RoundingMode.HALF_UP));
        return number + " " + AlertText.unit(money.currency());
    }

    /** "+640 €", "−85 €". */
    public static String signed(Money money) {
        String amount = amount(money);
        return amount.startsWith("0,00") ? amount : (money.signum() < 0 ? "−" : "+") + amount;
    }

    /** With a full stop, unless a unit such as "Pkt." has brought one. */
    private static String ended(String text) {
        return text.endsWith(".") ? text : text + ".";
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
