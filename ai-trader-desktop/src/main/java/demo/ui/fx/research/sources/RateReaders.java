package demo.ui.fx.research.sources;

import com.aresstack.aitrader.adapter.local.currency.CurrencyStorage;
import com.aresstack.aitrader.adapter.local.derivative.CarryStorage;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.application.trading.derivative.InterestRateSource;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import demo.ui.fx.research.news.MarketIntel;

import java.nio.file.Path;

/**
 * The readers of exchange rates and interest curves, with the list of data sources told of every request. They ask
 * on their own schedule, and whoever needs a rate only sees that it is missing, not why.
 */
public final class RateReaders {
    private RateReaders() {
    }

    /** @param folder keeps the rates for the next start */
    public static SharedCurrencyRates exchange(Path folder, TradingEnvironment environment) {
        DataSources sources = MarketIntel.get().sources();
        SharedCurrencyRates rates = CurrencyStorage.rates(folder, environment, Watched.requests(sources, SourceCatalog.ECB.id(), Watched.EXCHANGE));
        sources.alsoCheck(SourceCatalog.ECB.id(), rates::readAgain);
        return rates;
    }

    /** @param folder keeps the curves for the next start */
    public static InterestRateSource curves(Path folder, TradingEnvironment environment) {
        DataSources sources = MarketIntel.get().sources();
        InterestRateSource curves = CarryStorage.rates(folder, environment, Watched.requests(sources, SourceCatalog.ECB.id(), Watched.CURVES),
                Watched.requests(sources, SourceCatalog.TREASURY.id(), Watched.CURVES));
        sources.alsoCheck(SourceCatalog.ECB.id(), curves::readAgain);
        sources.alsoCheck(SourceCatalog.TREASURY.id(), curves::readAgain);
        return curves;
    }
}
