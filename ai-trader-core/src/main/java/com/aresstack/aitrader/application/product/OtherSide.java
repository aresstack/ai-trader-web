package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Says what a price of one security means for the other one behind it: the price of a product for its underlying, and
 * the price of an underlying for the products the user holds on it. For windows with a price that is not there yet,
 * such as that of an alarm.
 *
 * <pre>{@code
 * OtherSide other = OtherSide.of(services, () -> Platform.runLater(this::refresh));
 * other.show(instrument);                      // whenever the window turns to another security
 * other.words(new BigDecimal("1.20"), "EUR");  // "Aktie dann bei etwa 97,60 €"; empty while it cannot be told
 * other.close();                               // with the window
 * }</pre>
 */
public final class OtherSide implements AutoCloseable {
    /** More products than these make no short sentence. */
    private static final int TOLD = 2;
    /** Nobody holds more on one share; each of them is followed. */
    private static final int FOLLOWED = 6;

    private static final Holdings NOTHING_HELD = new Holdings() {
        @Override public List<Held> all() {
            return List.of();
        }

        @Override public Optional<String> account() {
            return Optional.empty();
        }

        @Override public Subscription onChange(Runnable listener) {
            return () -> { };
        }
    };

    /** One security and what is known of the products behind it. */
    private static final class Shown {
        /** Whether the security itself is the product. */
        private final boolean product;
        private final Map<String, ProductSituation> situations = new ConcurrentHashMap<>();
        private final List<Subscription> following = new ArrayList<>();

        Shown(boolean product) {
            this.product = product;
        }
    }

    private final ProductLinks links;
    private final ProductSituations situations;
    private final Holdings holdings;
    private final CurrencyRates rates;
    private final Runnable changed;
    private volatile Shown shown = new Shown(false);

    /**
     * With the services of the running program; without them it has nothing to say.
     *
     * @param changed called on a background thread when the words may have become others
     */
    public static OtherSide of(ResearchServices services, Runnable changed) {
        return services.find(ProductSituations.class).map(situations -> new OtherSide(services.findOr(ProductLinks.class, ProductLinks.none()), situations,
                services.findOr(Holdings.class, NOTHING_HELD), services.findOr(CurrencyRates.class, CurrencyRates.none()), changed)).orElseGet(OtherSide::new);
    }

    /** Says nothing. */
    private OtherSide() {
        links = ProductLinks.none();
        situations = null;
        holdings = NOTHING_HELD;
        rates = CurrencyRates.none();
        changed = () -> { };
    }

    OtherSide(ProductLinks links, ProductSituations situations, Holdings holdings, CurrencyRates rates, Runnable changed) {
        this.links = Objects.requireNonNull(links, "links");
        this.situations = Objects.requireNonNull(situations, "situations");
        this.holdings = Objects.requireNonNull(holdings, "holdings");
        this.rates = Objects.requireNonNull(rates, "rates");
        this.changed = Objects.requireNonNull(changed, "changed");
    }

    /** Turns to another security; null for none. Never waits. */
    public void show(Instrument instrument) {
        close();
        if (instrument == null || situations == null) return;
        boolean product = links.find(instrument).product();
        Shown next = new Shown(product);
        shown = next;
        List<Instrument> products = product ? List.of(instrument)
                : links.on(instrument).stream().map(ProductLink::instrument).filter(one -> holdings.of(one).isPresent()).limit(FOLLOWED).toList();
        for (Instrument one : products) {
            next.following.add(situations.follow(one, situation -> {
                next.situations.put(one.id(), situation);
                if (shown == next) changed.run();
            }));
        }
    }

    /**
     * "Aktie dann bei etwa 97,60 €" for the price of a product, "Discount-Call dann etwa 2,10 €" for the price of a
     * share; empty when there is no other side or nothing can be told about it.
     *
     * @param currency in which the price is stated
     */
    public String words(BigDecimal price, String currency) {
        Shown now = shown;
        if (price == null) return "";
        if (now.product) return now.situations.values().stream().findFirst().flatMap(situation -> underlying(situation, price, currency)).orElse("");
        List<ProductSituation> own = now.situations.values().stream().filter(situation -> situation.link().known() && situation.gap().isEmpty())
                .sorted(Comparator.comparing((ProductSituation situation) -> situation.value().map(Money::amount).orElse(BigDecimal.ZERO)).reversed()
                        .thenComparing(situation -> situation.link().instrument().id())).limit(TOLD).toList();
        Map<ProductType, Long> alike = own.stream().collect(Collectors.groupingBy(situation -> situation.link().type(), Collectors.counting()));
        List<String> parts = new ArrayList<>();
        for (ProductSituation situation : own) {
            product(situation, price, currency).ifPresent(worth -> parts.add((alike.get(situation.link().type()) > 1 ? ProductText.kind(situation.link()) : name(situation.link()))
                    + (parts.isEmpty() ? " dann " : " ") + worth));
        }
        return String.join(", ", parts);
    }

    private Optional<String> underlying(ProductSituation situation, BigDecimal price, String currency) {
        return in(price, currency, situation.currency()).flatMap(own -> situation.underlyingAt(own, situation.today()))
                .map(level -> ProductText.underlying(situation.link().subject()).substring(4) + " dann bei etwa " + AlertText.price(level, situation.underlyingCurrency()));
    }

    private Optional<String> product(ProductSituation situation, BigDecimal price, String currency) {
        return in(price, currency, situation.underlyingCurrency()).flatMap(level -> situation.priceAt(level, situation.today()))
                .map(worth -> worth.signum() == 0 ? "wertlos" : "etwa " + ProductText.piece(worth, situation));
    }

    private static String name(ProductLink link) {
        return link.type() == ProductType.UNKNOWN ? ProductText.product(link).substring(4) : link.type().label();
    }

    /** Points need no rate, and neither does a price of which nobody names the currency. */
    private Optional<BigDecimal> in(BigDecimal price, String from, String to) {
        Function<String, Optional<String>> code = name -> CurrencyUnit.of(name).map(CurrencyUnit::code);
        Optional<String> stated = code.apply(from);
        Optional<String> wanted = code.apply(to);
        return stated.isEmpty() || wanted.isEmpty() ? Optional.of(price) : rates.rate(stated.get(), wanted.get()).map(rate -> rate.convert(price));
    }

    @Override public void close() {
        Shown before = shown;
        shown = new Shown(false);
        before.following.forEach(Subscription::close);
    }
}
