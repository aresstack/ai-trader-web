package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.BrokerEtfSource;
import com.aresstack.aitrader.analysis.research.etf.EtfNames;
import com.aresstack.aitrader.analysis.research.etf.EtfScreener;
import com.aresstack.aitrader.analysis.research.etf.EtfTradeCosts;
import com.aresstack.aitrader.analysis.research.etf.EtfVariants;
import com.aresstack.aitrader.analysis.research.etf.ImportedEtfSource;
import com.aresstack.aitrader.analysis.research.etf.EtfMasterData;
import com.aresstack.aitrader.analysis.research.etf.EtfOrderCostPreview;
import com.aresstack.aitrader.analysis.research.etf.SearchedEtfSource;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.application.research.etf.EtfTableReader;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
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
 * The ETF screener without its window: sources, screener, variants and what is stored. The
 * broker's universe is always a source; an imported table joins it once the user pasted one.
 * Free of JavaFX, so tests and a later assistant can use it as it is.
 */
final class EtfWorkbench {
    static final String BROKER_SOURCE = "comdirect";

    private final EtfFiles files;
    private final EtfNames names = new EtfNames();
    private final EtfTableReader reader;
    private final ImportedEtfSource imported;
    private final EtfScreener screener;
    private final EtfVariants variants;
    private final CostPlanning costs;
    private final Clock clock;
    private final EtfOrderCostPreview preview;
    private final EtfProfileShelf shelf;
    private final EtfMasterData master;

    /** Without a broker cost preview, e.g. in tests. */
    EtfWorkbench(EtfFiles files, InstrumentSearchPort search, Function<Instrument, List<Listing>> listings,
                 Function<Listing, MarketDataSnapshot> quotes, OrderCapabilitiesPort capabilities, CostPlanning costs,
                 EtfTableReader reader, Clock clock) {
        this(files, search, listings, quotes, capabilities, costs, reader, clock,
                () -> OrderCostPort.unavailable("Keine Quelle für die Orderkostenvorschau angebunden."));
    }

    /** Without readers of the broker's public fund pages, e.g. in tests. */
    EtfWorkbench(EtfFiles files, InstrumentSearchPort search, Function<Instrument, List<Listing>> listings,
                 Function<Listing, MarketDataSnapshot> quotes, OrderCapabilitiesPort capabilities, CostPlanning costs,
                 EtfTableReader reader, Clock clock, Supplier<OrderCostPort> brokerCosts) {
        this(files, search, listings, quotes, capabilities, costs, reader, clock, brokerCosts,
                EtfWebSources.offline(files.folder(), "Öffentliche comdirect-Seiten sind hier nicht angebunden."), CurrencyRates.none());
    }

    /**
     * @param brokerCosts the broker's non-binding cost preview; asked for at every request
     * @param web         readers of the broker's public fund pages: master data by ISIN and the ETF search
     * @param rates       exchange rates for venues and fund volumes in another currency
     */
    EtfWorkbench(EtfFiles files, InstrumentSearchPort search, Function<Instrument, List<Listing>> listings,
                 Function<Listing, MarketDataSnapshot> quotes, OrderCapabilitiesPort capabilities, CostPlanning costs,
                 EtfTableReader reader, Clock clock, Supplier<OrderCostPort> brokerCosts, EtfWebSources web, CurrencyRates rates) {
        preview = new EtfOrderCostPreview(brokerCosts, Duration.ofSeconds(8), clock);
        // Profiles live in the stock screener's profile management, in a file of their own next to the screener's data.
        shelf = new EtfProfileShelf(new demo.ui.fx.research.screener.JsonScreenerStore(files.folder()), files::load, reader.link(), clock);
        this.files = files;
        this.reader = reader;
        this.costs = costs;
        this.clock = clock;
        imported = new ImportedEtfSource(reader.provider(), names);
        EtfFiles.Imported stored = files.imported();
        if (stored != null && stored.at() != null) imported.replace(stored.rows(), stored.at());
        master = new EtfMasterData(web.masterData(), names, clock, Duration.ofDays(7), web.kept(), web::keep);
        screener = new EtfScreener(List.of(new BrokerEtfSource(BROKER_SOURCE, search, names, clock),
                new SearchedEtfSource(web.search(), names, clock), imported), search, clock, master, rates);
        variants = new EtfVariants(listings, quotes, capabilities, new EtfTradeCosts(costs, files::specials, rates), clock);
    }

    EtfFiles files() {
        return files;
    }

    EtfNames names() {
        return names;
    }

    /** The stated master data read so far. */
    EtfMasterData master() {
        return master;
    }

    EtfScreener screener() {
        return screener;
    }

    EtfVariants variants() {
        return variants;
    }

    /** The broker's own cost preview for a planned purchase; it never places an order. */
    EtfOrderCostPreview preview() {
        return preview;
    }

    EtfTableReader reader() {
        return reader;
    }

    Clock clock() {
        return clock;
    }

    /** Whether the tariff of the cost planning is confirmed; without it every regular fee is open. */
    boolean tariffVerified() {
        return costs.tariff().verified() && !costs.tariff().isEmpty();
    }

    /** The profiles of the shared profile management; the first profile alone when none is stored. */
    List<EtfProfile> profiles() {
        return shelf.profiles();
    }

    EtfProfileShelf shelf() {
        return shelf;
    }

    void saveProfile(EtfProfile profile) {
        shelf.save(profile);
    }

    void deleteProfile(String id) {
        shelf.delete(id);
    }

    /** Read a pasted table and make it the imported source; returns the number of rows. */
    int importTable(String text) {
        List<EtfRawRow> rows = reader.read(text);
        if (rows.isEmpty()) throw new IllegalArgumentException("Die Tabelle enthält keine Zeilen; der bisherige Stand bleibt stehen.");
        imported.replace(rows, clock.instant());
        files.saveImported(new EtfFiles.Imported(reader.provider(), imported.importedAt(), rows));
        return rows.size();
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
