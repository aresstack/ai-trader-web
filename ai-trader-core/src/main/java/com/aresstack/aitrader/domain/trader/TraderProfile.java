package com.aresstack.aitrader.domain.trader;

import com.aresstack.aitrader.domain.trading.Money;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * What the user trades and how much one trade may cost at worst. Everything that suggests, sizes or
 * explains a trade reads the same profile, so the user says it once.
 *
 * @param markets       where the user looks for trades; never empty
 * @param horizon       how long a position is usually held
 * @param lossPerTrade  what one trade may lose down to its stop, fees included, in euro
 * @param stakePerTrade the most one trade may tie up, in euro
 * @param products      what the user buys; never empty
 * @param preferred     what the user buys most of the time, always one of the products: it is suggested first
 * @param risingOnly    only trades that gain when the price rises
 * @param experience    how much an explanation may take for granted
 */
public record TraderProfile(Set<Market> markets, Horizon horizon, Money lossPerTrade, Money stakePerTrade,
                            Set<Product> products, Product preferred, boolean risingOnly, Experience experience) {
    /** The currency of the two amounts; prices in another currency are converted before they are compared. */
    public static final String CURRENCY = "EUR";

    public enum Market {
        USA("USA"), GERMANY("Deutschland"), EUROPE("Übriges Europa");

        private final String label;

        Market(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Horizon {
        DAY("Am selben Tag", 1), DAYS("Einige Tage", 5), WEEKS("Einige Wochen", 20), MONTHS("Mehrere Monate", 90);

        private final String label;
        private final int tradingDays;

        Horizon(String label, int tradingDays) {
            this.label = label;
            this.tradingDays = tradingDays;
        }

        public String label() {
            return label;
        }

        /** A typical holding time, for whoever has to calculate with one number. */
        public int tradingDays() {
            return tradingDays;
        }
    }

    public enum Product {
        SHARE("Aktien"), WARRANT("Optionsscheine"), KNOCK_OUT("Knock-outs"), CERTIFICATE("Zertifikate"), ETF("ETFs");

        private final String label;

        Product(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public boolean derivative() {
            return this == WARRANT || this == KNOCK_OUT || this == CERTIFICATE;
        }
    }

    public enum Experience {
        BEGINNER("Einsteiger"), SOME("Etwas Erfahrung"), EXPERT("Erfahren");

        private final String label;

        Experience(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public TraderProfile {
        markets = copy(markets, Market.class);
        products = copy(products, Product.class);
        // Whoever no longer buys what they preferred has to prefer something else.
        if (!products.contains(Objects.requireNonNull(preferred, "preferred"))) preferred = products.iterator().next();
        Objects.requireNonNull(horizon, "horizon");
        Objects.requireNonNull(experience, "experience");
        lossPerTrade = euro(lossPerTrade, "lossPerTrade");
        stakePerTrade = euro(stakePerTrade, "stakePerTrade");
    }

    /** What applies until the user says otherwise: everything on offer, warrants first, a few weeks, small amounts. */
    public static TraderProfile standard() {
        return new TraderProfile(EnumSet.allOf(Market.class), Horizon.WEEKS, Money.eur("100"), Money.eur("2000"),
                EnumSet.allOf(Product.class), Product.WARRANT, true, Experience.SOME);
    }

    public TraderProfile withMarkets(Collection<Market> chosen) {
        return new TraderProfile(Set.copyOf(chosen), horizon, lossPerTrade, stakePerTrade, products, preferred, risingOnly, experience);
    }

    public TraderProfile withHorizon(Horizon chosen) {
        return new TraderProfile(markets, chosen, lossPerTrade, stakePerTrade, products, preferred, risingOnly, experience);
    }

    public TraderProfile withLossPerTrade(Money chosen) {
        return new TraderProfile(markets, horizon, chosen, stakePerTrade, products, preferred, risingOnly, experience);
    }

    public TraderProfile withStakePerTrade(Money chosen) {
        return new TraderProfile(markets, horizon, lossPerTrade, chosen, products, preferred, risingOnly, experience);
    }

    public TraderProfile withProducts(Collection<Product> chosen) {
        return new TraderProfile(markets, horizon, lossPerTrade, stakePerTrade, Set.copyOf(chosen), preferred, risingOnly, experience);
    }

    /** Prefers a product; one the user has not bought so far is added to what they buy. */
    public TraderProfile withPreferred(Product chosen) {
        Set<Product> bought = EnumSet.copyOf(products);
        bought.add(chosen);
        return new TraderProfile(markets, horizon, lossPerTrade, stakePerTrade, bought, chosen, risingOnly, experience);
    }

    public TraderProfile withRisingOnly(boolean chosen) {
        return new TraderProfile(markets, horizon, lossPerTrade, stakePerTrade, products, preferred, chosen, experience);
    }

    public TraderProfile withExperience(Experience chosen) {
        return new TraderProfile(markets, horizon, lossPerTrade, stakePerTrade, products, preferred, risingOnly, chosen);
    }

    /** Whether the user buys warrants, knock-outs or certificates at all. */
    public boolean derivatives() {
        return products.stream().anyMatch(Product::derivative);
    }

    private static <E extends Enum<E>> Set<E> copy(Set<E> chosen, Class<E> type) {
        if (chosen == null || chosen.isEmpty()) throw new IllegalArgumentException("Choose at least one " + type.getSimpleName() + ".");
        // In the order of the enum, so lists and texts read the same everywhere.
        return Collections.unmodifiableSet(EnumSet.copyOf(chosen));
    }

    private static Money euro(Money amount, String name) {
        Objects.requireNonNull(amount, name);
        if (!CURRENCY.equals(amount.currency())) throw new IllegalArgumentException(name + " is an amount in " + CURRENCY + ".");
        if (amount.signum() <= 0) throw new IllegalArgumentException(name + " must be positive.");
        return amount;
    }
}
