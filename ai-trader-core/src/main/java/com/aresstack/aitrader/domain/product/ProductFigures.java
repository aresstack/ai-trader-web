package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.ProductSituation.Level;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The figures behind the sentence about a product, each with its name and what it means. A window shows them, an advisor reads the same ones. */
public final class ProductFigures {
    /**
     * One figure with its name.
     *
     * @param text        "–" when it is missing
     * @param explanation what it means, or why it is missing
     * @param tone        1 for a gain, -1 for a loss, 0 for neither
     */
    public record Figure(String name, String text, String explanation, int tone, boolean missing) {
        public static Figure of(String name, String text, String explanation) {
            return new Figure(name, text, explanation, 0, false);
        }
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("d. MMM", Locale.GERMANY);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    private static final String NO_BUYER = "Gerade gibt es keinen Geldkurs, also keinen Käufer.";

    private ProductFigures() {
    }

    /** All figures of a product whose underlying is known, the most important first; empty otherwise. */
    public static List<Figure> of(ProductSituation situation) {
        ProductLink link = situation.link();
        List<Figure> figures = new ArrayList<>();
        if (!link.known()) return figures;
        String share = ProductText.underlying(link.subject());
        String product = ProductText.product(link);
        if (situation.holding().isPresent()) held(situation, situation.holding().get(), figures);
        else {
            BigDecimal ask = situation.prices().ask();
            figures.add(ask == null ? missing("Preis", situation) : Figure.of("Preis", quoted(ask, situation),
                    "So viel kostet ein Stück jetzt." + (situation.prices().bid() == null ? "" : " Ein Verkauf bringt " + quoted(situation.prices().bid(), situation) + ".")));
        }
        figures.add(situation.underlying().map(price -> Figure.of(noun(share), underlying(price, situation),
                link.subject().name() + age(situation).map(age -> ", " + age).orElse(""))).orElseGet(() -> missing(noun(share), situation)));
        if (!situation.knockedOut()) perDay(situation, share, product).ifPresent(figures::add);
        link.lastDay().ifPresent(day -> figures.add(Figure.of("Läuft bis", DAY.format(day), left(situation))));
        if (link.endless()) figures.add(Figure.of("Laufzeit", "ohne Ende", capital(product) + " hat keinen letzten Tag."));
        boolean knockOut = link.type().hasBarrier();
        situation.barrier().ifPresent(level -> figures.add(level(knockOut ? "Knock-out" : "Barriere", level, situation,
                knockOut ? "Erreicht " + share + " diesen Kurs, endet " + product + " sofort."
                        : "Erreicht " + share + " diesen Kurs, gilt der Schutz oder der Bonus nicht mehr.")));
        // Of a knock-out product without a rest the strike says nothing the barrier does not say.
        situation.strike().filter(level -> !knockOut || situation.barrier().map(Level::price).filter(price -> price.compareTo(level.price()) == 0).isEmpty())
                .ifPresent(level -> figures.add(level("Basispreis", level, situation, "Von diesem Kurs an rechnet " + product + " mit.")));
        situation.cap().ifPresent(level -> figures.add(level("Höchstbetrag ab", level, situation,
                "Jenseits dieses Kurses gewinnt " + product + " am letzten Tag nichts mehr dazu.")));
        figures.add(situation.breakEven().map(level -> level("Gewinnschwelle", level, situation, breakEven(situation, share)))
                .orElseGet(() -> missing("Gewinnschwelle", situation, "Kein Kurs, bei dem du genau auf deinen Kaufpreis kommst.")));
        factor(link).map(factor -> Figure.of("Faktor", AlertText.number(factor), "So viel stärker als " + share + " bewegt sich " + product + " an einem Tag."))
                .or(() -> situation.leverage().map(times -> Figure.of("Hebel", AlertText.number(times.abs()),
                        "Bewegt sich " + share + " um 1 %, bewegt sich " + product + " um etwa " + AlertText.number(times.abs()) + " %.")))
                .ifPresent(figures::add);
        return List.copyOf(figures);
    }

    /** What a sale brings: a gain against the money put in, or a loss. */
    public static Figure outcome(Money value, ProductSituation situation) {
        String text = situation.holding().isPresent() ? money(value) : quoted(value.amount(), situation);
        Optional<Money> paid = paid(situation);
        if (paid.isEmpty()) return Figure.of("", text, "");
        Money gain = value.minus(paid.get());
        BigDecimal share = gain.amount().multiply(BigDecimal.valueOf(100)).divide(paid.get().amount(), 1, RoundingMode.HALF_UP);
        String against = situation.holding().flatMap(Holding::cost).isPresent() ? "gegenüber deinem Kauf" : "gegenüber einem Kauf jetzt";
        return new Figure("", text, (situation.holding().isPresent() ? signed(gain) + " (" + AlertText.signedPercent(share.doubleValue()) + ") " : AlertText.signedPercent(share.doubleValue()) + " ") + against,
                share.signum(), false);
    }

    /** "Kurse von 11:30 Uhr", with the day when it is another one; empty while nobody made a price. */
    public static Optional<String> age(ProductSituation situation) {
        if (situation.prices().at() == null) return Optional.empty();
        var at = situation.prices().at().atZone(ZONE);
        return Optional.of("Kurse von " + (at.toLocalDate().equals(situation.today()) ? "" : SHORT_DAY.format(at) + ", ") + TIME.format(at) + " Uhr");
    }

    private static void held(ProductSituation situation, Holding holding, List<Figure> figures) {
        String pieces = AlertText.number(holding.quantity()) + " Stück";
        figures.add(situation.value().map(value -> Figure.of("Wert", money(value), "So viel bringt ein Verkauf jetzt: " + pieces + " zu "
                + quoted(situation.price().orElseThrow(), situation) + ".")).orElseGet(() -> missing("Wert", situation, NO_BUYER)));
        Optional<Figure> profit = situation.profit().map(gain -> new Figure(gain.signum() < 0 ? "Verlust" : "Gewinn",
                signed(gain) + situation.profitShare().map(share -> " (" + AlertText.signedPercent(share.doubleValue() * 100) + ")").orElse(""),
                "Gegenüber deinem Einstand von " + quoted(holding.cost().orElseThrow(), situation) + " je Stück, vor der Gebühr für den Verkauf.", gain.signum(), false));
        figures.add(profit.orElseGet(() -> missing("Gewinn", situation, situation.price().isEmpty() ? NO_BUYER : "Dein Kaufkurs ist nicht bekannt.")));
    }

    private static Optional<Figure> perDay(ProductSituation situation, String share, String product) {
        ProductType type = situation.link().type();
        if (type == ProductType.FACTOR_LONG || type == ProductType.FACTOR_SHORT) return Optional.empty();
        String name = "Zeitwert je Tag";
        if (situation.lossPerDay().isEmpty()) return Optional.of(missing(name, situation, capital(product) + " hat keinen Tag mehr vor sich."));
        Money change = situation.lossPerDay().get().negate();
        boolean gains = change.signum() > 0;
        String text = situation.holding().isPresent() ? signed(change)
                : situation.lossPerDayShare().map(loss -> AlertText.signedPercent(-loss.doubleValue() * 100)).orElse("–");
        String part = situation.holding().isEmpty() ? "" : situation.lossPerDayShare().map(loss -> " Das sind " + ProductText.percent(loss.doubleValue()) + " vom Wert.").orElse("");
        return Optional.of(Figure.of(name, text, "So viel " + (gains ? "gewinnt " : "verliert ") + product + " an jedem Tag, an dem sich " + share + " nicht bewegt." + part));
    }

    private static Figure level(String name, Level level, ProductSituation situation, String explanation) {
        String price = AlertText.price(level.price(), situation.underlyingCurrency());
        return Figure.of(name, level.move() == null ? price : price + " (" + AlertText.signedPercent(level.move().doubleValue() * 100) + ")", explanation);
    }

    private static String breakEven(ProductSituation situation, String share) {
        return "Steht " + share + situation.lastDay().map(day -> " am " + DAY.format(day)).orElse("") + " dort, bringt der Verkauf genau, was "
                + (situation.holding().isPresent() ? "du bezahlt hast" : "ein Kauf jetzt kostet") + ".";
    }

    private static Optional<BigDecimal> factor(ProductLink link) {
        return link.terms().map(DerivativeTerms::certificate).map(terms -> terms.factor());
    }

    private static String left(ProductSituation situation) {
        long days = situation.daysLeft().orElse(0);
        return days < 0 ? "Ausgelaufen." : days == 0 ? "Heute ist der letzte Tag." : days == 1 ? "Noch ein Tag." : "Noch " + days + " Tage.";
    }

    private static Figure missing(String name, ProductSituation situation) {
        return missing(name, situation, "Das ist gerade nicht bekannt.");
    }

    private static Figure missing(String name, ProductSituation situation, String otherwise) {
        return new Figure(name, "–", situation.gap().isEmpty() ? otherwise : situation.gap(), 0, true);
    }

    private static Optional<Money> paid(ProductSituation situation) {
        Optional<BigDecimal> cost = situation.holding().flatMap(Holding::cost).or(() -> Optional.ofNullable(situation.prices().ask()));
        return cost.map(price -> new Money(price.multiply(situation.holding().map(Holding::quantity).orElse(BigDecimal.ONE)), situation.currency()));
    }

    // ── Numbers ─────────────────────────────────────────────────

    /** The price of one piece, with as many digits as the product is quoted with now, so that columns line up. */
    public static String quoted(BigDecimal price, ProductSituation situation) {
        return number(price, digits(situation)) + " " + AlertText.unit(situation.currency());
    }

    /** A product that costs less than a euro is quoted in tenths of a cent. */
    public static int digits(ProductSituation situation) {
        return situation.price().or(() -> Optional.ofNullable(situation.prices().ask())).filter(now -> now.compareTo(BigDecimal.ONE) < 0).isPresent() ? 3 : 2;
    }

    /** A price of what is behind the product, in cents; that of a currency or a penny share with up to four digits. */
    public static String underlying(BigDecimal price, ProductSituation situation) {
        return AlertText.price(told(price), situation.underlyingCurrency());
    }

    /** The same without its currency, for a field somebody types in. */
    public static String underlying(BigDecimal price) {
        return AlertText.price(told(price));
    }

    private static BigDecimal told(BigDecimal price) {
        return price.compareTo(BigDecimal.TWO) < 0 ? price : cents(price);
    }

    public static String number(BigDecimal value, int digits) {
        return new DecimalFormat("#,##0." + "0".repeat(digits), GERMAN).format(value.setScale(digits, RoundingMode.HALF_UP));
    }

    /** "1.234,50 €". */
    public static String money(Money amount) {
        return AlertText.price(cents(amount.amount()), amount.currency());
    }

    /** The same as a gain or a loss: "+12,40 €", "−12,40 €". */
    public static String signed(Money amount) {
        BigDecimal cents = cents(amount.amount());
        return (cents.signum() < 0 ? "−" : cents.signum() > 0 ? "+" : "") + AlertText.price(cents.abs(), amount.currency());
    }

    private static BigDecimal cents(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String noun(String withArticle) {
        return withArticle.substring(4);
    }

    private static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
