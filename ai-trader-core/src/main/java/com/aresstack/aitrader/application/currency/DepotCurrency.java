package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.currency.CurrencyEffect;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.HomeCurrency;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * How much of the running result of a depot the prices made and how much the exchange rates. A share of a US company
 * moves with the dollar also when it was bought in euros in Frankfurt, a warrant with the currency of what is behind it.
 *
 * <p>No call waits, so a table may ask for every row it paints. What was missing may be there after {@link #onChange}.
 * Take the service from {@code ResearchServices}.
 */
public final class DepotCurrency {
    /** Knows when the pieces of a depot were bought. */
    public interface Purchases {
        /** Every purchase the pieces of a position came with; empty when they are not all known. Never waits. */
        List<CurrencySplit.Purchase> of(AccountId account, PositionValuation position);

        /** Told when more may be known than before, on any thread, until closed. */
        default Subscription onChange(Runnable listener) {
            return () -> { };
        }
    }

    /**
     * The result of one position.
     *
     * @param foreign the other currency it depends on; empty when there is none, as far as is known
     * @param effect  its two parts; empty without another currency and when something is missing
     * @param missing why it cannot be divided, as a sentence for the user; empty otherwise
     */
    public record Share(String foreign, Optional<CurrencyEffect> effect, String missing) {
        private static final Share NONE = new Share("", Optional.empty(), "");

        private static Share open(String foreign, String missing) {
            return new Share(foreign, Optional.empty(), missing);
        }

        /** Whether the position depends on another currency, so that a user may ask what that did. */
        public boolean concerned() {
            return !foreign.isEmpty();
        }
    }

    /**
     * What the exchange rates did to several positions together.
     *
     * @param exchange the sum of the parts that are known
     * @param open     positions in another currency whose part is not known and not in the sum
     */
    public record Sum(Money exchange, int open) {
    }

    private static final String UNKNOWN_DAY = "Der Kauftag ist nicht bekannt. Er kommt aus den Umsätzen, die du im Fenster „Handelstagebuch“ einliest; sie müssen jedes Stück in diesem Depot erklären.";
    private static final String UNKNOWN_TERMS = "Zu diesem Produkt ist noch nicht bekannt, an welcher Währung es hängt und ob es dagegen abgesichert ist.";

    private final CurrencyRates rates;
    private final Supplier<ProductLinks> products;
    private final Purchases purchases;

    /** @param products knows what a warrant or knock-out hangs on; asked anew each time */
    public DepotCurrency(CurrencyRates rates, Supplier<ProductLinks> products, Purchases purchases) {
        this.rates = Objects.requireNonNull(rates, "rates");
        this.products = Objects.requireNonNull(products, "products");
        this.purchases = Objects.requireNonNull(purchases, "purchases");
    }

    public Share of(AccountId account, PositionValuation position) {
        String own = position.currency();
        if (own == null || position.position().quantity() == null || position.position().quantity().signum() <= 0) return Share.NONE;
        ProductLink link = products.get().find(instrument(position));
        String foreign;
        if (link.product()) {
            DerivativeTerms terms = link.terms().orElse(null);
            // A hedged product pays as if the rate stood still; without its terms nobody knows whether it is one.
            if (terms == null) return Share.open("", UNKNOWN_TERMS);
            if (terms.quanto()) return Share.NONE;
            Optional<String> behind = CurrencyUnit.of(terms.underlyingCurrency()).map(CurrencyUnit::currency)
                    .or(() -> link.underlying().flatMap(underlying -> HomeCurrency.of(underlying.isin())));
            if (behind.isEmpty()) return Share.open("", UNKNOWN_TERMS);
            foreign = behind.get();
        } else {
            foreign = HomeCurrency.foreign(link.instrument().isin(), position.priceCurrency(), own).orElse(own);
        }
        if (foreign.equals(own)) return Share.NONE;
        if (position.costBasis() == null || position.marketValue() == null) return Share.open(foreign, "Einstand oder Wert der Position ist nicht bekannt.");
        List<CurrencySplit.Purchase> bought = purchases.of(account, position);
        if (bought.isEmpty()) return Share.open(foreign, UNKNOWN_DAY);
        Optional<CurrencyEffect> effect = new CurrencySplit(rates, own).held(foreign, bought, new Money(position.costBasis(), own), new Money(position.marketValue(), own));
        return effect.isPresent() ? new Share(foreign, effect, "") : Share.open(foreign, rates.missing(foreign, own));
    }

    /** What the exchange rates did to these positions of one depot together; empty while no part is known. */
    public Optional<Sum> sum(AccountId account, List<PositionValuation> positions) {
        Money exchange = null;
        int open = 0;
        for (PositionValuation position : positions) {
            Share share = of(account, position);
            if (share.effect().isPresent()) exchange = exchange == null ? share.effect().get().exchange() : exchange.plus(share.effect().get().exchange());
            else if (share.concerned()) open++;
        }
        return exchange == null ? Optional.empty() : Optional.of(new Sum(exchange, open));
    }

    /** Told when an answer may be another one than before, on any thread, until closed. */
    public Subscription onChange(Runnable listener) {
        List<Subscription> all = List.of(rates.onChange(listener), products.get().onChange(link -> listener.run()), purchases.onChange(listener));
        return () -> all.forEach(Subscription::close);
    }

    private static Instrument instrument(PositionValuation position) {
        return position.instrumentIfKnown().orElseGet(() -> ProductLinks.instrument(reference(position)));
    }

    /** What identifies the security of a position: its master data, else the identifier the bank gives it. */
    static InstrumentRef reference(PositionValuation position) {
        String id = position.position().instrumentId() == null ? "" : position.position().instrumentId();
        return position.instrumentIfKnown().map(InstrumentRef::of).orElseGet(() -> new InstrumentRef(id, "", Isin.valid(id) ? id : "", ""));
    }
}
