package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.ProductSituation.Level;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Puts what is known about a product into plain German. Every window and every advisor uses the same words. */
public final class ProductText {
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter DAY_AND_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);
    /** Moves smaller than this are none. */
    private static final double NOTHING = 0.0005;
    /** Less than this a day is not worth a sentence. */
    private static final BigDecimal SMALL_CHANGE = new BigDecimal("0.10");

    private ProductText() {
    }

    /** What the product is in a few words, e.g. "Discount-Call auf Demo Industrie AG"; the name of a security that is no product. */
    public static String title(ProductLink link) {
        if (!link.product()) return link.instrument().name();
        String kind = link.type() == ProductType.UNKNOWN ? product(link).substring(4) : link.type().label();
        return link.known() ? kind + " auf " + link.subject().name() : kind;
    }

    /**
     * What the product is with its terms, e.g. "Discount-Call auf Demo Industrie AG, Basispreis 78,00 €, läuft bis
     * 19.06.2026"; for tooltips of titles and rows. The name of a security that is no product.
     */
    public static String describe(ProductLink link) {
        if (!link.product()) return link.instrument().name();
        List<String> parts = new ArrayList<>(List.of(title(link)));
        link.terms().ifPresent(terms -> {
            String currency = link.subject().isIndex() ? "PKT" : terms.underlyingCurrency();
            if (link.type().hasBarrier()) level(parts, "Knock-out bei ", terms.barrier(), currency);
            else level(parts, "Basispreis ", terms.strike(), currency);
            level(parts, "Höchstbetrag ab ", terms.cap(), currency);
            if (!link.type().hasBarrier()) level(parts, "Barriere ", terms.barrier(), currency);
            if (terms.certificate().factor() != null) parts.add("Faktor " + AlertText.number(terms.certificate().factor()));
        });
        link.lastDay().ifPresent(day -> parts.add("läuft bis " + SHORT_DAY.format(day)));
        if (link.endless()) parts.add("läuft ohne Ende");
        return String.join(", ", parts);
    }

    /**
     * The product by itself in a list, e.g. "Discount-Call auf Demo Industrie 78,00 €, bis 19.06.2026".
     *
     * @param share how the list calls the underlying, usually in short
     */
    public static String name(ProductLink link, String share) {
        if (!link.known()) return link.product() ? kind(link) : link.instrument().name();
        String kind = link.type() == ProductType.UNKNOWN ? product(link).substring(4) : link.type().label();
        String price = kind(link).substring(kind.length());
        return kind + " auf " + share + price + link.lastDay().map(day -> ", bis " + SHORT_DAY.format(day)).orElse("");
    }

    /** Its kind and the price that tells it from others of this kind, e.g. "Discount-Call 78,00 €"; of a knock-out the barrier. */
    public static String kind(ProductLink link) {
        String kind = link.type() == ProductType.UNKNOWN ? product(link).substring(4) : link.type().label();
        return kind + link.terms().map(terms -> link.type().hasBarrier() || terms.strike() == null ? terms.barrier() : terms.strike())
                .filter(price -> price.signum() > 0).map(price -> " " + AlertText.price(price, link.subject().isIndex() ? "PKT" : link.terms().get().underlyingCurrency())).orElse("");
    }

    /** The product among others on the same underlying, e.g. "Discount-Call 78,00 €, bis 19.06.2026 (DEMO01)". */
    public static String brief(ProductLink link) {
        Instrument instrument = link.instrument();
        List<String> parts = new ArrayList<>(List.of(kind(link)));
        link.lastDay().ifPresent(day -> parts.add("bis " + SHORT_DAY.format(day)));
        String number = instrument.wkn().isBlank() ? instrument.isin() : instrument.wkn();
        return String.join(", ", parts) + (number.isBlank() ? "" : " (" + number + ")");
    }

    private static void level(List<String> parts, String name, BigDecimal price, String currency) {
        if (price != null && price.signum() > 0) parts.add(name + AlertText.price(price, currency));
    }

    /** How much time and movement the product still needs, in one to three short sentences; empty when nothing is known. */
    public static String sentence(ProductSituation situation) {
        return String.join(" ", sentences(situation));
    }

    /** The same one by one, the most important first, for a place that has no room for all of them. */
    public static List<String> sentences(ProductSituation situation) {
        ProductLink link = situation.link();
        String share = underlying(link.subject());
        String product = product(link);
        LocalDate today = situation.today();
        if (link.ended(today)) return List.of(capital(product) + " ist am " + day(link.lastDay().orElseThrow(), today) + " ausgelaufen.");
        if (situation.knockedOut()) {
            return List.of(capital(share) + " hat die Barriere bei " + price(situation.barrier().orElseThrow(), situation) + " erreicht, " + product + " ist verfallen.");
        }
        List<String> sentences = new ArrayList<>();
        if (situation.gap().isEmpty()) {
            if (link.type() == ProductType.FACTOR_LONG || link.type() == ProductType.FACTOR_SHORT) return factor(link, share, product).stream().toList();
            if (link.endless()) {
                if (situation.holding().isPresent()) movement(situation, share, product).ifPresent(sentences::add);
                else leverage(situation, share, product).ifPresent(sentences::add);
                barrier(situation, "").ifPresent(sentences::add);
            } else {
                movement(situation, share, product).ifPresent(sentences::add);
                passingDay(situation).ifPresent(sentences::add);
                barrier(situation, " vorher").ifPresent(sentences::add);
            }
        }
        return List.copyOf(sentences.isEmpty() ? remaining(situation, share, product) : sentences);
    }

    /** "Aktie bei 150,00 $ am 20. März: Der Schein ist dann etwa 1,85 € wert."; empty when it cannot be told. */
    public static Optional<String> whatIf(ProductSituation situation, BigDecimal underlying, LocalDate day) {
        return situation.priceAt(underlying, day).map(price -> capital(underlying(situation.link().subject())).substring(4) + " bei "
                + AlertText.price(underlying, situation.underlyingCurrency()) + (day.isAfter(situation.today()) ? " am " + day(day, situation.today()) : " heute")
                + ": " + capital(product(situation.link())) + " ist dann etwa " + piece(price, situation) + " wert.");
    }

    /**
     * What the price in an order for the product means for its underlying, e.g. "Der Schein kostet etwa 1,20 €, wenn die
     * Aktie heute bei 97,60 € steht. Am 20. März müsste sie dafür bei 99,10 € stehen."
     *
     * @param purchase whether the product is bought for this price; otherwise it is sold for it
     * @param until    last day of the order; null when it counts today only
     */
    public static String order(ProductSituation situation, boolean purchase, BigDecimal price, LocalDate until) {
        String share = underlying(situation.link().subject());
        String product = capital(product(situation.link())) + (purchase ? " kostet" : " bringt");
        LocalDate today = situation.today();
        Optional<BigDecimal> level = level(situation, purchase, price, today);
        if (level.isEmpty()) {
            boolean always = situation.underlying().flatMap(now -> purchase ? situation.costAt(now, today) : situation.priceAt(now, today))
                    .filter(now -> now.compareTo(price) >= 0).isPresent();
            return product + " heute bei " + (always ? "jedem Kurs " + possessive(share) + " mehr." : "keinem Kurs " + possessive(share) + " so viel.");
        }
        String text = product + " etwa " + piece(price, situation) + ", wenn " + share + " heute bei " + AlertText.price(level.get(), situation.underlyingCurrency()) + " steht.";
        // On its last day a product is paid out and no longer for sale.
        LocalDate later = until == null ? today : situation.lastDay().map(last -> purchase ? last.minusDays(1) : last).filter(until::isAfter).orElse(until);
        if (!later.isAfter(today)) return text;
        return text + level(situation, purchase, price, later).filter(then -> Math.abs(then.doubleValue() / level.get().doubleValue() - 1) >= NOTHING)
                .map(then -> " Am " + day(later, today) + " müsste " + (share.startsWith("die ") ? "sie" : "er") + " dafür bei "
                        + AlertText.price(then, situation.underlyingCurrency()) + " stehen.").orElse("");
    }

    private static Optional<BigDecimal> level(ProductSituation situation, boolean purchase, BigDecimal price, LocalDate day) {
        return purchase ? situation.underlyingForCost(price, day) : situation.underlyingAt(price, day);
    }

    /** What the underlying has to do until the last day, or now for a product without end. */
    private static Optional<String> movement(ProductSituation situation, String share, String product) {
        boolean rising = situation.link().type().gainsWhenUnderlyingRises();
        String until = situation.lastDay().map(day -> " bis " + day(day, situation.today())).orElse("");
        boolean held = situation.holding().flatMap(Holding::cost).isPresent();
        Optional<Level> breakEven = situation.breakEven();
        if (breakEven.isEmpty()) return hopeless(situation, product);
        if (breakEven.get().move() == null) return Optional.empty();
        double move = breakEven.get().move().doubleValue();
        boolean reached = rising ? move <= NOTHING : move >= -NOTHING;
        String verb = move > 0 ? "steigen" : "fallen";
        String size = percent(move);
        String text;
        if (!reached) {
            text = held ? capital(share) + " muss" + until + " noch " + size + " " + verb + ", damit du im Plus bist."
                    : "Kaufst du jetzt, muss " + share + until + " " + size + " " + verb + ", damit du im Plus bist.";
        } else if (Math.abs(move) < NOTHING) {
            text = capital(share) + " darf" + until + " nicht " + (rising ? "fallen" : "steigen") + ", sonst machst du Verlust.";
        } else {
            text = (held ? capital(share) + " darf" : "Kaufst du jetzt, darf " + share) + until + (held ? " noch " : " ") + size + " " + verb
                    + ", ohne dass du Verlust machst.";
        }
        return Optional.of(text);
    }

    /** The product pays less at best than it cost. */
    private static Optional<String> hopeless(ProductSituation situation, String product) {
        Optional<BigDecimal> paid = situation.holding().flatMap(Holding::cost);
        if (paid.isEmpty() || situation.lastDay().isEmpty()) return Optional.empty();
        return situation.most().filter(most -> most.compareTo(paid.get()) < 0).map(most -> capital(product) + " zahlt am " + day(situation.lastDay().get(), situation.today())
                + " höchstens " + piece(most, situation) + ", du hast " + piece(paid.get(), situation) + " bezahlt.");
    }

    private static Optional<String> leverage(ProductSituation situation, String share, String product) {
        return situation.leverage().filter(times -> times.abs().compareTo(BigDecimal.ONE) >= 0).map(times -> "Steigt " + share + " um 1 %, "
                + (times.signum() > 0 ? "steigt " : "fällt ") + product + " um etwa " + percent(times.doubleValue() / 100) + ".");
    }

    private static Optional<String> passingDay(ProductSituation situation) {
        String quiet = "Jeder Tag ohne Bewegung ";
        if (situation.holding().isEmpty()) {
            return situation.lossPerDayShare().map(BigDecimal::doubleValue).filter(share -> Math.abs(share) >= NOTHING)
                    .map(share -> quiet + (share > 0 ? "kostet" : "bringt") + " etwa " + percent(share) + " vom Wert.");
        }
        return situation.lossPerDay().filter(loss -> loss.amount().abs().compareTo(SMALL_CHANGE) >= 0)
                .map(loss -> quiet + (loss.signum() > 0 ? "kostet dich" : "bringt dir") + " etwa " + about(loss) + ".");
    }

    /** How far away the barrier is and what happens there; empty for a product without one. */
    public static Optional<String> barrier(ProductSituation situation) {
        return barrier(situation, "");
    }

    private static Optional<String> barrier(ProductSituation situation, String before) {
        String share = underlying(situation.link().subject()), product = product(situation.link());
        ProductType type = situation.link().type();
        boolean bonus = type == ProductType.BONUS_CERTIFICATE || type == ProductType.REVERSE_BONUS_CERTIFICATE;
        if (!type.hasBarrier() && !bonus) return Optional.empty();
        // Ended before the strike is reached, a product still pays the difference.
        boolean rest = situation.strike().map(Level::price).filter(strike -> situation.barrier().filter(barrier -> barrier.price().compareTo(strike) != 0).isPresent()).isPresent();
        String end = bonus ? "entfällt der Bonus." : rest ? "endet " + product + " und zahlt nur noch einen Rest." : "ist " + product + " wertlos.";
        return situation.barrier().filter(level -> level.move() != null && level.move().signum() != 0).map(level ->
                (level.move().signum() < 0 ? "Fällt " : "Steigt ") + share + before + " um " + percent(level.move().doubleValue())
                        + " auf " + price(level, situation) + ", " + end);
    }

    private static Optional<String> factor(ProductLink link, String share, String product) {
        return link.terms().map(DerivativeTerms::certificate).map(terms -> terms.factor()).map(factor -> "Bewegt sich " + share + " an einem Tag um 1 %, bewegt sich "
                + product + " um etwa " + percent(factor.doubleValue() / 100) + " in " + (link.type() == ProductType.FACTOR_LONG ? "dieselbe" : "die andere") + " Richtung.");
    }

    /** Without a valuation: the days left and where the underlying stands. */
    private static List<String> remaining(ProductSituation situation, String share, String product) {
        List<String> sentences = new ArrayList<>();
        situation.daysLeft().ifPresent(days -> sentences.add(capital(product)
                + (days == 0 ? " läuft heute aus." : days == 1 ? " läuft noch einen Tag." : " läuft noch " + days + " Tage.")));
        situation.strike().map(Level::move).filter(move -> move != null && Math.abs(move.doubleValue()) >= NOTHING).ifPresent(move ->
                sentences.add(capital(share) + " steht " + percent(1 / (1 + move.doubleValue()) - 1) + (move.signum() > 0 ? " unter" : " über") + " dem Basispreis."));
        return sentences;
    }

    // ── Words and numbers ───────────────────────────────────────

    /** What moves a product, with its article: "die Aktie", "der Index", "der Fonds" or "der Basiswert". */
    public static String underlying(Instrument underlying) {
        if (underlying.isIndex()) return "der Index";
        String type = underlying.type().strip().toLowerCase(Locale.ROOT);
        return type.isEmpty() || type.equals("aktie") ? "die Aktie" : type.equals("fonds") || type.equals("etf") ? "der Fonds" : "der Basiswert";
    }

    /** What the user calls the product, with its article: "der Schein" or "das Zertifikat". */
    public static String product(ProductLink link) {
        String type = link.instrument().type().toLowerCase(Locale.ROOT);
        boolean certificate = switch (link.type()) {
            case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT, TURBO_LONG, TURBO_SHORT -> false;
            case UNKNOWN -> type.contains("zertifikat") || type.contains("strukturiert") || type.contains("certificate");
            default -> true;
        };
        return certificate ? "das Zertifikat" : "der Schein";
    }

    /** Whose it is: "des Scheins", "der Aktie", "des Index". */
    public static String possessive(String named) {
        String name = named.substring(4);
        return named.startsWith("die ") ? "der " + name : "des " + name + (name.endsWith("s") || name.endsWith("x") ? "" : "s");
    }

    /** The same as the object of a sentence: "den Schein" or "das Zertifikat". */
    public static String productAsObject(ProductLink link) {
        return product(link).replaceFirst("^der ", "den ");
    }

    private static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /** "20. März"; with the year when it is another one. */
    static String day(LocalDate day, LocalDate today) {
        return (day.getYear() == today.getYear() ? DAY : DAY_AND_YEAR).format(day);
    }

    private static String price(Level level, ProductSituation situation) {
        return AlertText.price(level.price(), situation.underlyingCurrency());
    }

    /** What one piece costs or brings: cents, and three digits for a product that costs less than a euro. */
    public static String piece(BigDecimal price, ProductSituation situation) {
        return AlertText.price(price.setScale(price.compareTo(BigDecimal.ONE) < 0 ? 3 : 2, RoundingMode.HALF_UP), situation.currency());
    }

    /** "4 %", "3,6 %", "0,4 %", "12 %"; without a sign. */
    public static String percent(double fraction) {
        double size = Math.abs(fraction) * 100;
        return new DecimalFormat(size < 9.95 ? "0.#" : "0", GERMAN).format(size) + " %";
    }

    /** "1,10 €" and, where cents say nothing, "135 €". */
    public static String about(Money amount) {
        BigDecimal size = amount.amount().abs();
        return new DecimalFormat(size.compareTo(BigDecimal.valueOf(100)) < 0 ? "0.00" : "#,##0", GERMAN).format(size) + " " + AlertText.unit(amount.currency());
    }
}
