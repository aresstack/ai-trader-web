package demo.ui.fx.research.currency;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.CurrencySplit;
import com.aresstack.aitrader.application.currency.DepotCurrency;
import com.aresstack.aitrader.application.currency.ImportedPurchases;
import com.aresstack.aitrader.application.currency.PracticePurchases;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import demo.ui.fx.research.ResearchSetup;

import java.util.List;

/**
 * Offers {@link DepotCurrency}: how much of the result of a depot the exchange rates made. It has no window of its own.
 */
public final class DepotCurrencyFeature {
    private DepotCurrencyFeature() {
    }

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        services.provide(DepotCurrency.class, new DepotCurrency(services.findOr(CurrencyRates.class, CurrencyRates.none()),
                () -> services.findOr(ProductLinks.class, ProductLinks.none()), purchases(setup)));
    }

    /** A practice account knows its purchases; those of the bank's depots are known from the imported trades. */
    private static DepotCurrency.Purchases purchases(ResearchSetup setup) {
        ImportedPurchases imported = new ImportedPurchases(() -> setup.context().trading().history().groups(), setup.environment().worker(), setup.environment().clock());
        // For as long as the program runs, whichever window reads the file.
        setup.context().trading().history().onChange(imported::readAgain);
        DepotCurrency.Purchases practised = setup.context().accountOverview().practice()
                .<DepotCurrency.Purchases>map(PracticePurchases::new).orElse((account, position) -> List.of());
        return new DepotCurrency.Purchases() {
            @Override public List<CurrencySplit.Purchase> of(AccountId account, PositionValuation position) {
                return (PracticeAccounts.isPractice(account) ? practised : imported).of(account, position);
            }

            @Override public Subscription onChange(Runnable listener) {
                return imported.onChange(listener);
            }
        };
    }
}
