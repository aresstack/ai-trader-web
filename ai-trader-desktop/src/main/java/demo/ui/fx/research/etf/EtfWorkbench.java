package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.BrokerEtfSource;
import com.aresstack.aitrader.analysis.research.etf.EtfMasterData;
import com.aresstack.aitrader.analysis.research.etf.EtfNames;
import com.aresstack.aitrader.analysis.research.etf.EtfOrderCostPreview;
import com.aresstack.aitrader.analysis.research.etf.EtfScreener;
import com.aresstack.aitrader.analysis.research.etf.EtfTradeCosts;
import com.aresstack.aitrader.analysis.research.etf.EtfVariants;
import com.aresstack.aitrader.analysis.research.etf.SearchedEtfSource;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What the ETF window needs of others: the broker's search and its public pages for funds that are not on the list, the figures
 * the funds state about themselves, and the venues of a fund with everything a purchase costs there. Free of JavaFX; it places
 * no order.
 */
final class EtfWorkbench {
    static final String BROKER_SOURCE = "comdirect";

    private final EtfFiles files;
    private final EtfNames names = new EtfNames();
    private final EtfMasterData master;
    private final EtfScreener quick, thorough;
    private final boolean pages;
    private final EtfVariants variants;
    private final EtfOrderCostPreview preview;
    private final Clock clock;

    /**
     * @param brokerCosts the broker's non-binding cost preview; asked for at every request
     * @param web         readers of the broker's public fund pages: master data by ISIN and the ETF search
     * @param rates       exchange rates for venues and fund volumes in another currency
     */
    EtfWorkbench(EtfFiles files, InstrumentSearchPort search, Function<Instrument, List<Listing>> listings,
                 Function<Listing, MarketDataSnapshot> quotes, OrderCapabilitiesPort capabilities, CostPlanning costs,
                 Clock clock, Supplier<OrderCostPort> brokerCosts, EtfWebSources web, CurrencyRates rates) {
        this.files = files;
        this.clock = clock;
        preview = new EtfOrderCostPreview(brokerCosts, Duration.ofSeconds(8), clock);
        master = new EtfMasterData(web.masterData(), names, clock, Duration.ofDays(7), web.kept(), web::keep);
        BrokerEtfSource broker = new BrokerEtfSource(BROKER_SOURCE, search, names, clock);
        quick = new EtfScreener(List.of(broker), search, clock, master, rates);
        thorough = new EtfScreener(List.of(broker, new SearchedEtfSource(web.search(), names, clock)), search, clock, master, rates);
        pages = web.search().available();
        variants = new EtfVariants(listings, quotes, capabilities, new EtfTradeCosts(costs, files::specials, rates), clock);
    }

    EtfFiles files() {
        return files;
    }

    EtfNames names() {
        return names;
    }

    /** What the funds state about themselves, as far as it was read. */
    EtfMasterData master() {
        return master;
    }

    /** Asks the broker's search alone. */
    EtfScreener quick() {
        return quick;
    }

    /** Asks the broker's search and its public pages; that opens a browser nobody sees and takes some seconds. */
    EtfScreener thorough() {
        return thorough;
    }

    /** Whether the public pages can be asked at all. */
    boolean pages() {
        return pages;
    }

    EtfVariants variants() {
        return variants;
    }

    /** The broker's own cost preview for a planned purchase; it never places an order. */
    EtfOrderCostPreview preview() {
        return preview;
    }

    Clock clock() {
        return clock;
    }

    /** Whether something the user has picked is an ETF. */
    static boolean fund(Instrument instrument) {
        return BrokerEtfSource.etf(instrument);
    }

    void saveSpecial(EtfSpecial special) {
        List<EtfSpecial> all = new ArrayList<>(files.specials());
        all.removeIf(existing -> existing.id().equals(special.id()));
        all.add(special);
        files.saveSpecials(all);
    }

    void removeSpecials(String isin) {
        List<EtfSpecial> all = new ArrayList<>(files.specials());
        all.removeIf(existing -> existing.includes(isin));
        files.saveSpecials(all);
    }

    /** The plan the stored figures describe; figures that are no numbers count as not entered. */
    EtfVariants.Plan plan() {
        EtfFiles.Settings settings = files.settings();
        String currency = settings.currency();
        BigDecimal budget = EtfText.number(settings.budget());
        List<BigDecimal> targets = new ArrayList<>();
        for (String target : settings.targets()) {
            BigDecimal value = EtfText.number(target);
            if (value != null && value.signum() > 0 && !targets.contains(value)) targets.add(value);
        }
        BigDecimal purchase = EtfText.number(settings.manualPurchaseFee());
        BigDecimal sale = EtfText.number(settings.manualSaleFee());
        return new EtfVariants.Plan(new Money(budget == null || budget.signum() <= 0 ? BigDecimal.ZERO : budget, currency), targets,
                settings.broker(), settings.depotModel(), purchase == null || purchase.signum() < 0 ? null : new Money(purchase, currency),
                sale == null || sale.signum() < 0 ? null : new Money(sale, currency));
    }
}
