package demo.ui.fx;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.trading.derivative.CarrySupply;
import com.aresstack.aitrader.application.trading.derivative.KnownDividends;
import demo.ui.fx.research.events.EventCalendarHome;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.research.sources.RateReaders;
import demo.ui.fx.research.sources.SourceCatalog;
import com.aresstack.aitrader.adapter.comdirect.ComdirectConnection;
import com.aresstack.aitrader.adapter.comdirect.history.ComdirectExports;
import com.aresstack.aitrader.adapter.comdirect.trading.ComdirectTradingData;
import com.aresstack.aitrader.adapter.demo.trading.DemoTradingData;
import com.aresstack.aitrader.adapter.local.cost.CostStorage;
import com.aresstack.aitrader.adapter.local.history.HistoryStorage;
import com.aresstack.aitrader.adapter.local.plan.PlanStorage;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.analysis.evaluation.EvaluationModule;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.strategy.StrategyModule;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.plan.PlanModule;
import com.aresstack.aitrader.application.trading.plan.PositionMonitor;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.trading.TradingMode;

import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Wires the trading system from the entry points of its parts, in dependency order. This is the
 * only place that knows all of them; each part is reached through one factory with a fixed
 * signature, so the parts can change without touching the composition root.
 *
 * <p>{@code -Daitrader.trading=demo} runs the whole desk on the deterministic demo data instead
 * of the broker session. No path from here leads to a binding order function.
 */
final class TradingDeskAssembly {
    private TradingDeskAssembly() {
    }

    static boolean demo() {
        return "demo".equals(System.getProperty("aitrader.trading"));
    }

    /** Mode, clock and worker of the running application's desk. */
    static TradingEnvironment environment(Executor worker) {
        return new TradingEnvironment(demo() ? TradingMode.DEMO : TradingMode.LIVE, Clock.systemUTC(), worker);
    }

    /**
     * The desk for the running application.
     *
     * @param rates the application's exchange rates; they take in the currency pairs of the connection here
     */
    static TradingDesk create(TradingEnvironment environment, Path directory, SharedCurrencyRates rates, ComdirectConnection connection,
                              Supplier<AccountId> selectedAccount, OwnOrderFeed ownOrders, SecurityInfoPort securityInfo,
                              DerivativeFinderPort finders, SecurityInformation companyData) {
        TradingData data = demo() ? quoting(rates, DemoTradingData.create(environment))
                : ComdirectTradingData.create(environment, connection, selectedAccount, ownOrders, securityInfo, finders,
                        pairs -> rates.complete(pairs, connection::isConnected),
                        Watched.requests(MarketIntel.get().sources(), SourceCatalog.INFORMER.id(), Watched.SHEETS));
        // Interest rates from the public reference publications, dividends from the event calendar and the stored company data.
        CarrySupply carry = new CarrySupply().rates(RateReaders.curves(directory, environment));
        if (!demo() && companyData != null) {
            carry.dividends(dividends(companyData, rates));
        }
        return create(environment, directory, data, carry, rates);
    }

    /** Dividends from the event calendar and the stored company data. */
    static KnownDividends dividends(SecurityInformation companyData, CurrencyRates rates) {
        return new KnownDividends(companyData::fundamentalsHistory, EventCalendarHome::get,
                // Calendar sources that know a share by its exchange symbol only are matched through the screener's assignment.
                isin -> demo.ui.fx.research.screener.ScreenerDesk.get().screeners().symbolOf(isin, isin), rates);
    }

    /** Lets the exchange rates know the pairs a data supply quotes that needs no completion, e.g. the demo's. */
    static TradingData quoting(SharedCurrencyRates rates, TradingData data) {
        rates.complete(data::fxRate, () -> true);
        return data;
    }

    /** The desk on a given data supply, e.g. the demo data with a fixed clock in a test. */
    static TradingDesk create(TradingEnvironment environment, Path directory, TradingData data) {
        return create(environment, directory, data, CurrencyRates.none());
    }

    /** The desk on a given data supply that converts between currencies. */
    static TradingDesk create(TradingEnvironment environment, Path directory, TradingData data, CurrencyRates rates) {
        return create(environment, directory, data, new CarrySupply(), rates);
    }

    /** The desk with given sources for interest rates, dividends and exchange rates. */
    static TradingDesk create(TradingEnvironment environment, Path directory, TradingData data, CarrySupply carry, CurrencyRates rates) {
        CostPlanning costs = CostModule.create(environment, CostStorage.tariffs(directory), rates);
        DerivativeAnalysis derivatives = DerivativeModule.create(environment, costs, carry);
        StrategyAnalysis strategies = StrategyModule.create(environment, new Ta4jIndicatorEngine());
        TradePlans plans = PlanModule.plans(environment, PlanStorage.plans(directory), data);
        PositionMonitor monitor = PlanModule.monitor(environment, plans, data, costs, strategies);
        TradeHistory history = EvaluationModule.history(environment, ComdirectExports.readers(), HistoryStorage.trades(directory), rates);
        Evaluation evaluation = EvaluationModule.evaluation(environment, HistoryStorage.runs(directory), data, costs,
                derivatives, strategies, plans, history, rates);
        return new TradingDesk(environment, data, costs, derivatives, strategies, plans, monitor, history, evaluation);
    }
}
