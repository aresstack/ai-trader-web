package com.aresstack.aitrader.domain.finder;

import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The kinds of products somebody can choose from, in the words of the provider's two finders, each with
 * one sentence on what it is good for and one on what to watch out for. A family covers both directions:
 * a warrant is a call for rising and a put for falling prices.
 */
public enum ProductFamily {
    WARRANT("Optionsschein", "Optionsscheine", Product.WARRANT, FinderKind.WARRANTS, "", List.of(), ProductType.CLASSIC_CALL, ProductType.CLASSIC_PUT, null,
            "Für eine deutliche Bewegung bis zu einem bestimmten Tag: Trifft sie ein, gewinnt er ein Vielfaches der Aktie.",
            "Bleibt die Bewegung aus, verliert er jeden Tag etwas Zeitwert, am Ende bis auf null."),
    DISCOUNT_WARRANT("Discount-Optionsschein", "Discount-Optionsscheine", Product.WARRANT, FinderKind.WARRANTS, "", List.of(),
            ProductType.DISCOUNT_CALL, ProductType.DISCOUNT_PUT, ProductType.DISCOUNT_CALL,
            "Für eine Bewegung bis zu einer bekannten Obergrenze: billiger als ein normaler Optionsschein, und er verliert weniger Zeitwert.",
            "Über der Obergrenze kommt nichts mehr dazu. Steht der Kurs am Ende unter dem Basispreis, ist der Einsatz weg."),
    KNOCK_OUT("Knock-out", "Knock-outs", Product.KNOCK_OUT, FinderKind.CERTIFICATES, "HEBEL", List.of("hebel", "knock"),
            ProductType.TURBO_LONG, ProductType.TURBO_SHORT, null,
            "Folgt dem Kurs fast eins zu eins und braucht dafür wenig Geld. Zeitwert und Schwankung spielen kaum eine Rolle.",
            "Berührt der Kurs die Knock-out-Schwelle auch nur einmal, ist der Einsatz weg."),
    FACTOR("Faktor-Zertifikat", "Faktor-Zertifikate", Product.CERTIFICATE, FinderKind.CERTIFICATES, "HEBEL", List.of("hebel", "knock"),
            ProductType.FACTOR_LONG, ProductType.FACTOR_SHORT, null,
            "Vervielfacht die Bewegung jedes einzelnen Tages: für wenige Tage mit klarer Richtung.",
            "Schwankt der Kurs hin und her, verliert es auch dann, wenn die Aktie am Ende wieder gleich steht."),
    DISCOUNT("Discount-Zertifikat", "Discount-Zertifikate", Product.CERTIFICATE, FinderKind.CERTIFICATES, "DISCOUNT", List.of("discount"),
            ProductType.DISCOUNT_CERTIFICATE, null, ProductType.DISCOUNT_CERTIFICATE,
            "Die Aktie mit Preisnachlass: verdient auch, wenn der Kurs auf der Stelle tritt oder leicht fällt.",
            "Der Gewinn endet an der Obergrenze. Fällt der Kurs stark, verliert es fast wie die Aktie."),
    BONUS("Bonus-Zertifikat", "Bonus-Zertifikate", Product.CERTIFICATE, FinderKind.CERTIFICATES, "BONUS", List.of("bonus"),
            ProductType.BONUS_CERTIFICATE, ProductType.REVERSE_BONUS_CERTIFICATE, ProductType.BONUS_CERTIFICATE,
            "Für ruhige Kurse: zahlt am Ende einen festen Bonus, solange der Kurs die Barriere nie berührt.",
            "Berührt der Kurs die Barriere, ist der Bonus weg, und es folgt nur noch der Aktie."),
    EXPRESS("Express-Zertifikat", "Express-Zertifikate", Product.CERTIFICATE, FinderKind.CERTIFICATES, "EXPRESS", List.of("express"),
            ProductType.EXPRESS_CERTIFICATE, null, ProductType.EXPRESS_CERTIFICATE,
            "Für ruhige Kurse über längere Zeit: zahlt mit Kupon zurück, sobald der Kurs an einem Stichtag mindestens am Startwert steht.",
            "Läuft oft mehrere Jahre. Steht der Kurs am Ende unter der Barriere, verliert es so viel wie die Aktie."),
    REVERSE_CONVERTIBLE("Aktienanleihe", "Aktienanleihen", Product.CERTIFICATE, FinderKind.CERTIFICATES, "AKTIENANLEIHEN", List.of("anleihe"),
            ProductType.REVERSE_CONVERTIBLE, null, ProductType.REVERSE_CONVERTIBLE,
            "Für ruhige Kurse: zahlt einen festen Zins, egal was die Aktie macht.",
            "Steht die Aktie am Ende unter dem Basispreis, gibt es Aktien statt Geld zurück."),
    RANGE("Sprint-Zertifikat", "Sprint-Zertifikate", Product.CERTIFICATE, FinderKind.CERTIFICATES, "BANDBREITE", List.of("bandbreite", "sprint"),
            ProductType.RANGE_CERTIFICATE, null, null,
            "Für einen mäßigen Anstieg: Zwischen Basispreis und Obergrenze gewinnt es doppelt so viel wie die Aktie.",
            "Über der Obergrenze kommt nichts mehr dazu, nach unten verliert es wie die Aktie."),
    OUTPERFORMANCE("Outperformance-Zertifikat", "Outperformance-Zertifikate", Product.CERTIFICATE, FinderKind.CERTIFICATES, "OUTPERFORMANCE",
            List.of("outperformance"), ProductType.OUTPERFORMANCE_CERTIFICATE, null, null,
            "Für kräftig steigende Kurse: Über dem Basispreis steigt es schneller als die Aktie, ohne Obergrenze.",
            "Nach unten verliert es wie die Aktie, und Dividenden gibt es nicht."),
    CAPITAL_PROTECTION("Kapitalschutz-Zertifikat", "Kapitalschutz-Zertifikate", Product.CERTIFICATE, FinderKind.CERTIFICATES, "KAPITALSCHUTZ",
            List.of("kapitalschutz", "garantie"), ProductType.CAPITAL_PROTECTION, null, null,
            "Für Vorsichtige mit viel Zeit: Am Ende kommt mindestens der geschützte Betrag zurück, vom Anstieg ein Teil dazu.",
            "Der Schutz gilt erst am letzten Tag, und nur, solange der Herausgeber zahlen kann."),
    INDEX("Index-Zertifikat", "Index-Zertifikate", Product.CERTIFICATE, FinderKind.CERTIFICATES, "INDEX", List.of("index"),
            ProductType.INDEX_CERTIFICATE, null, null,
            "Bildet einen ganzen Index eins zu eins ab, ohne Laufzeitende.",
            "Fällt der Index, fällt es genauso. Geht der Herausgeber pleite, ist das Geld weg."),
    BASKET("Basket-Zertifikat", "Basket-Zertifikate", Product.CERTIFICATE, FinderKind.CERTIFICATES, "BASKET", List.of("basket", "korb"),
            ProductType.BASKET_CERTIFICATE, null, null,
            "Mehrere Aktien eines Themas in einem Papier.",
            "Welche Aktien darin sind, bestimmt der Herausgeber, oft gegen eine jährliche Gebühr."),
    /** The share itself, always there for comparison; no finder lists it. */
    SHARE("Aktie", "Aktien", Product.SHARE, null, "", List.of(), ProductType.UNDERLYING, null, null,
            "Die Aktie selbst zum Vergleich: kein Laufzeitende, kein Hebel, keine Schwelle.",
            "Verdient nur, wenn der Kurs steigt, und bindet am meisten Geld.");

    private final String label;
    private final String plural;
    private final Product product;
    private final FinderKind finder;
    private final String providerType;
    private final List<String> providerWords;
    private final ProductType rising;
    private final ProductType falling;
    private final ProductType sideways;
    private final String purpose;
    private final String risk;

    ProductFamily(String label, String plural, Product product, FinderKind finder, String providerType, List<String> providerWords,
                  ProductType rising, ProductType falling, ProductType sideways, String purpose, String risk) {
        this.label = label;
        this.plural = plural;
        this.product = product;
        this.finder = finder;
        this.providerType = providerType;
        this.providerWords = providerWords;
        this.rising = rising;
        this.falling = falling;
        this.sideways = sideways;
        this.purpose = purpose;
        this.risk = risk;
    }

    public String label() {
        return label;
    }

    /** The name for several of them, e.g. as the heading of a list. */
    public String plural() {
        return plural;
    }

    /** What the user calls it in "Mein Handel". */
    public Product product() {
        return product;
    }

    /** The finder that lists it; empty for the share itself. */
    public Optional<FinderKind> finder() {
        return Optional.ofNullable(finder);
    }

    /** What it is good for, one sentence. */
    public String purpose() {
        return purpose;
    }

    /** What to watch out for, one or two sentences. */
    public String risk() {
        return risk;
    }

    /** Both sentences, for a tooltip or an advisor. */
    public String explanation() {
        return purpose + " " + risk;
    }

    /** The kind that gains when an expectation comes true; empty when the family has none for it. */
    public Optional<ProductType> type(View view) {
        return Optional.ofNullable(switch (view) {
            case RISES -> rising;
            case FALLS -> falling;
            case SIDEWAYS -> sideways;
        });
    }

    /** Why it cannot be looked for with this expectation, a sentence for the user; empty when it can. */
    public Optional<String> refusal(View view, boolean index) {
        if (this == BASKET) return Optional.of("Ein Basket enthält mehrere Aktien und lässt sich nicht nach einer einzelnen suchen.");
        if (this == INDEX && !index) return Optional.of("Index-Zertifikate gibt es nur auf ganze Indizes.");
        if (type(view).isPresent()) return Optional.empty();
        return Optional.of(plural + " verdienen nicht an " + (view == View.FALLS ? "fallenden" : "ruhigen") + " Kursen.");
    }

    /**
     * The provider's option for this family among the types its certificate finder offers. Most option
     * values are not documented, so the value counts first and the label second.
     */
    public Optional<FinderOption> providerType(List<FinderOption> offered) {
        if (finder != FinderKind.CERTIFICATES) return Optional.empty();
        Optional<FinderOption> known = offered.stream().filter(option -> option.value().equalsIgnoreCase(providerType)).findFirst();
        if (known.isPresent()) return known;
        return offered.stream().filter(option -> {
            String text = option.label().toLowerCase(Locale.ROOT);
            return !option.value().isBlank() && providerWords.stream().anyMatch(text::contains);
        }).findFirst();
    }

    /** The family of a product kind; empty for kinds nobody can choose. */
    public static Optional<ProductFamily> of(ProductType type) {
        return Arrays.stream(values()).filter(family -> type != null && (type == family.rising || type == family.falling)).findFirst();
    }

    /** All families that gain when an expectation comes true, without the share. */
    public static List<ProductFamily> suitedTo(View view) {
        return Arrays.stream(values()).filter(family -> family != SHARE && family.type(view).isPresent()).toList();
    }
}
