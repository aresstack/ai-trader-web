package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.ProductSituation.Level;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * What the figures of a company make of a product on its share: what it brings once the share has jumped as far as it
 * usually does, up or down, and when it has not moved.
 *
 * <p>Everybody reckons with a jump on that day, so beforehand the price of a warrant contains it as fluctuation. The next
 * morning that part is gone, whatever the company said. That is why a call can fall although the share has risen, and why
 * who buys on the evening before needs more than the right direction. A model value like everything in
 * {@link ProductSituation}; nobody knows beforehand how far the fluctuation really falls.
 *
 * @param held          whether the amounts are those of a holding; otherwise of one piece bought now
 * @param day           the first day on which the price has answered
 * @param usualMove     how far the share usually jumps then, in percent, whichever way: half of all jumps are larger
 * @param now           what the holding, or one piece, brings now
 * @param needed        how far the share has to move for the holding to bring as much as now, or for the purchase to bring
 *                      what it cost, as a fraction; empty when no move does that, or every one
 * @param knockOut      how far the share is from the price that ends the product, as a fraction; empty without one
 * @param premium       the part of the value now that vanishes with the figures; negative for a product that gains when the
 *                      excitement is over
 * @param expected      the yearly fluctuation the price contains now, as a fraction; empty for a product that contains none
 * @param expectedAfter the same after the figures
 */
public record ReportOutcome(ProductLink link, boolean held, LocalDate day, double usualMove, Money now, Case down, Case still, Case up,
                            Optional<BigDecimal> needed, OptionalDouble knockOut, double premium, OptionalDouble expected, OptionalDouble expectedAfter) {
    /**
     * @param value  what the holding, or one piece, brings then
     * @param change the same against now, as a fraction
     * @param ended  the share has reached the price that ends the product on the way
     */
    public record Case(Money value, double change, boolean ended) {
    }

    /**
     * One line of a small table.
     *
     * @param move   what the share does: "+6 %", "ohne Bewegung", "−6 %"
     * @param value  what the holding, or one piece, brings then: "512 €", or "Knock-out"
     * @param change the same against now: "+167 €"
     * @param gain   its sign
     */
    public record Row(String move, String value, String change, int gain) {
    }

    /** Half of all jumps are smaller than the usual one; jumps spread like that weigh so much more in a fluctuation. */
    private static final double SPREAD = 1.4826;
    /** What is left of the fluctuation at least: no share comes to rest after its figures. */
    private static final double CALMEST = 0.5;
    /** A smaller part of the value is not worth a word. */
    private static final double SMALL = 0.02;
    /** A price that ends the product is near when the share gets there with so many usual jumps. */
    private static final double NEAR = 2;
    private static final double YEAR = 365;

    public ReportOutcome {
        Objects.requireNonNull(link, "link");
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(now, "now");
    }

    /**
     * @param day       the first day on which the price can have answered
     * @param usualMove in percent, whichever way
     * @return empty when the product cannot be valued, ends before that day or nobody knows how far the share usually jumps
     */
    public static Optional<ReportOutcome> of(ProductSituation situation, LocalDate day, double usualMove) {
        BigDecimal share = situation.underlying().orElse(null);
        Money now = situation.value().orElse(null);
        if (share == null || now == null || now.signum() <= 0 || !(usualMove > 0) || !situation.gap().isEmpty() || situation.knockedOut()
                || situation.lastDay().filter(day::isAfter).isPresent()) return Optional.empty();
        OptionalDouble expected = situation.expectedVolatility();
        OptionalDouble after = expected.isEmpty() ? expected : OptionalDouble.of(calmed(situation, expected.getAsDouble(), usualMove));
        double shift = expected.isEmpty() ? 0 : after.getAsDouble() - expected.getAsDouble();
        Case down = outcome(situation, share, now, day, -usualMove, shift), still = outcome(situation, share, now, day, 0, shift),
                up = outcome(situation, share, now, day, usualMove, shift), tense = outcome(situation, share, now, day, 0, 0);
        if (down == null || still == null || up == null || tense == null) return Optional.empty();
        boolean held = situation.holding().isPresent();
        // Who holds it compares with a sale before the figures, who buys it with what it costs.
        Optional<BigDecimal> price = held ? situation.price() : Optional.ofNullable(situation.prices().ask()).or(situation::price);
        Optional<BigDecimal> needed = price.flatMap(piece -> situation.underlyingAt(piece, day, shift))
                .map(level -> level.divide(share, 6, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).setScale(4, RoundingMode.HALF_UP));
        return Optional.of(new ReportOutcome(situation.link(), held, day, usualMove, now, down, still, up, needed, knockOut(situation),
                tense.change() - still.change(), expected, after));
    }

    /**
     * The fluctuation left once the jump is over. Until the last day the squares of all fluctuation add up, that of the
     * figures among them; so the jump weighs the more the sooner the product ends.
     */
    private static double calmed(ProductSituation situation, double expected, double usualMove) {
        OptionalLong days = situation.daysLeft();
        if (days.isEmpty() || days.getAsLong() < 1 || !situation.volatilityFromPrice()) return expected;
        double jump = usualMove / 100 * SPREAD;
        return Math.max(expected * CALMEST, Math.sqrt(Math.max(0, expected * expected - jump * jump * YEAR / days.getAsLong())));
    }

    private static OptionalDouble knockOut(ProductSituation situation) {
        if (!situation.link().type().hasBarrier()) return OptionalDouble.empty();
        return situation.barrier().map(Level::move).filter(Objects::nonNull).map(way -> OptionalDouble.of(Math.abs(way.doubleValue()))).orElse(OptionalDouble.empty());
    }

    private static Case outcome(ProductSituation situation, BigDecimal share, Money now, LocalDate day, double move, double shift) {
        BigDecimal then = share.multiply(BigDecimal.valueOf(1 + move / 100));
        // It ends the product on the way, whatever the price is afterwards.
        boolean losing = situation.link().type().gainsWhenUnderlyingRises() ? move < 0 : move > 0;
        boolean ended = losing && knockOut(situation).orElse(Double.MAX_VALUE) <= Math.abs(move) / 100;
        return situation.valueAt(then, day, shift).map(value -> new Case(value, value.amount().doubleValue() / now.amount().doubleValue() - 1, ended)).orElse(null);
    }

    // ── Words ───────────────────────────────────────────────────

    /** What decides whether to wait for the figures, or to buy before them, in one to three short sentences; empty when there is nothing to say. */
    public String sentence() {
        List<String> sentences = new ArrayList<>();
        ending().ifPresent(sentences::add);
        movement().ifPresent(sentences::add);
        return String.join(" ", sentences);
    }

    private Optional<String> ending() {
        double way = knockOut.orElse(Double.MAX_VALUE);
        String share = ProductText.underlying(link.subject());
        if ((rising() ? down : up).ended()) {
            return Optional.of((rising() ? "Fällt " : "Steigt ") + share + " danach um die üblichen " + size() + ", ist der Knock-out erreicht und " + ProductText.product(link) + " verfallen.");
        }
        return way > usualMove / 100 * NEAR ? Optional.empty()
                : Optional.of("Bis zum Knock-out sind es nur " + ProductText.percent(way) + ", und jeder zweite Sprung ist größer als die üblichen " + size() + ".");
    }

    private Optional<String> movement() {
        double way = needed.map(BigDecimal::doubleValue).map(move -> rising() ? move : -move).orElse(0.0);
        String size = roughly(way), share = ProductText.underlying(link.subject()), product = ProductText.product(link);
        if (size.isEmpty()) return Optional.empty();
        String wins = rising() ? "steig" : "fall", loses = rising() ? "fällt" : "steigt";
        if (way < 0) {
            return Optional.of((held ? capital(product) + " ist danach mehr wert als jetzt" : "Kaufst du vorher, bist du danach im Plus")
                    + ", solange " + share + " nicht mehr als etwa " + size + " " + loses + ".");
        }
        String text = held ? "Erst wenn " + share + " danach um etwa " + size + " " + (rising() ? "steigt" : "fällt") + ", ist " + product + " mehr wert als jetzt."
                : "Kaufst du vorher, muss " + share + " danach um etwa " + size + " " + wins + "en, damit du im Plus bist.";
        return Optional.of(way * 100 > usualMove ? text + " Das ist mehr als üblich." : text);
    }

    private boolean rising() {
        return link.type().gainsWhenUnderlyingRises();
    }

    /** Why a product loses with the figures even when nothing happens; empty for one that does not. */
    public String reason() {
        if (premium < SMALL || expected.isEmpty()) return "";
        return "Vor den Zahlen rechnen alle mit einem Sprung, und das macht " + ProductText.productAsObject(link) + " teurer. Danach fällt dieser Aufschlag weg, etwa "
                + roughly(premium) + " vom Wert: Die erwartete Schwankung sinkt von etwa " + Math.round(expected.getAsDouble() * 100) + " % auf etwa "
                + Math.round(expectedAfter.getAsDouble() * 100) + " %.";
    }

    /** "jetzt 345 €, danach bei +6 % etwa 512 €, ohne Bewegung etwa 310 €, bei −6 % etwa 160 €". */
    public String amounts() {
        return "jetzt " + ProductText.about(now) + ", danach bei +" + size() + " " + about(up) + ", ohne Bewegung " + about(still) + ", bei −" + size() + " " + about(down);
    }

    /** The same as a table: the share up, where it is, and down. */
    public List<Row> rows() {
        return List.of(row("+" + size(), up), row("ohne Bewegung", still), row("−" + size(), down));
    }

    private Row row(String move, Case one) {
        BigDecimal change = rounded(one.value().amount().subtract(now.amount()));
        return new Row(move, one.ended() ? "Knock-out" : amount(one.value().amount()), (change.signum() > 0 ? "+" : change.signum() < 0 ? "−" : "") + amount(change), change.signum());
    }

    /** Cents only where the whole holding is worth less than a hundred. */
    private BigDecimal rounded(BigDecimal amount) {
        return amount.setScale(now.amount().compareTo(BigDecimal.valueOf(100)) < 0 ? 2 : 0, RoundingMode.HALF_UP);
    }

    private String amount(BigDecimal amount) {
        BigDecimal size = rounded(amount.abs());
        return String.format(Locale.GERMANY, size.scale() > 0 ? "%,.2f" : "%,.0f", size) + " " + AlertText.unit(now.currency());
    }

    private static String about(Case one) {
        return one.ended() ? "Knock-out" : "etwa " + ProductText.about(one.value());
    }

    /** The usual jump without a sign, e.g. "6 %". */
    public String size() {
        return ProductText.percent(usualMove / 100);
    }

    /** An estimate in steps of half a percent, so that it neither pretends to be exact nor changes with every price; empty for next to nothing. */
    private static String roughly(double fraction) {
        double percent = Math.abs(fraction) * 100, rounded = percent < 10 ? Math.round(percent * 2) / 2.0 : Math.round(percent);
        return rounded == 0 ? "" : ProductText.percent(rounded / 100);
    }

    private static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
