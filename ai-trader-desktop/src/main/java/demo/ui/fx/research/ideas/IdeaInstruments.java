package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ideas.SearchedProducts;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.DemoMode;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Leads from the share of an idea, or from the product on it, to the broker's instrument. Blocking; every answer is kept. */
final class IdeaInstruments {
    /** @param listing the venue at home; {@code null} when none is known */
    record Found(Instrument instrument, Listing listing) {
    }

    private final MarketOverview overview;
    private final MarketShares shares;
    private final Map<String, Found> known = new ConcurrentHashMap<>();
    private final Map<String, Instrument> products = new ConcurrentHashMap<>();

    IdeaInstruments(MarketOverview overview, MarketShares shares) {
        this.overview = overview;
        this.shares = shares;
    }

    /** What was found before; asks nobody. */
    Optional<Found> known(IdeaSecurity security) {
        return Optional.ofNullable(known.get(security.key()));
    }

    /** The broker's instrument; when the broker cannot be asked, what the stored prices and the idea say about it. */
    Found find(IdeaSecurity security) {
        Found before = known.get(security.key());
        if (before != null) return before;
        Optional<DailySeries> series = shares.series(security);
        Optional<Instrument> complete = Optional.empty();
        Listing listing = series.map(DailySeries::listing).orElse(null);
        try {
            complete = ask(security, series);
            if (listing == null && complete.isPresent()) {
                var listings = overview.listings(complete.get());
                listing = shares.home(security.market()).choose(listings).orElse(listings.isEmpty() ? null : listings.getFirst());
            }
        } catch (RuntimeException unreachable) {
            // Without a connection the stored venue is enough to open a window on it.
        }
        Found found = new Found(complete.orElseGet(() -> series.map(IdeaInstruments::stored).orElseGet(() -> SearchedProducts.instrument(security))), listing);
        if (complete.isPresent() && listing != null) known.put(security.key(), found);
        return found;
    }

    /** As {@link #find}, but the broker is asked only about a share without stored prices: enough for a menu, which should not wait. */
    Found quick(IdeaSecurity security) {
        return known(security).or(() -> shares.series(security).map(series -> new Found(stored(series), series.listing()))).orElseGet(() -> find(security));
    }

    /** The broker's instrument of a warrant, knock-out or certificate; empty when the broker does not know it. */
    Optional<Instrument> product(InstrumentRef product) {
        Instrument before = products.get(product.key());
        if (before != null) return Optional.of(before);
        Optional<Instrument> found = BrokerInstruments.byIsin(overview, product.isin());
        if (found.isEmpty() && !product.wkn().isEmpty()) {
            List<Instrument> hits = overview.findInstruments(product.wkn()).instruments();
            found = hits.stream().filter(hit -> product.wkn().equalsIgnoreCase(hit.wkn())).findFirst().or(() -> hits.size() == 1 ? Optional.of(hits.getFirst()) : Optional.empty());
        }
        found.ifPresent(instrument -> products.put(product.key(), instrument));
        return found;
    }

    private Optional<Instrument> ask(IdeaSecurity security, Optional<DailySeries> series) {
        if (DemoMode.active()) {
            Optional<Instrument> invented = DemoCompanies.byIsin(security.isin()).map(DemoCompanies.Company::instrument);
            if (invented.isPresent()) return invented;
        }
        if (overview == null) return Optional.empty();
        String id = series.map(DailySeries::instrumentId).orElse(security.instrumentId());
        Optional<Instrument> direct = id.isEmpty() ? Optional.empty() : overview.instrument(id);
        return direct.isPresent() ? direct : BrokerInstruments.byIsin(overview, security.isin());
    }

    private static Instrument stored(DailySeries series) {
        return new Instrument(series.instrumentId(), series.name(), series.listing().venue(), series.listing().currency(), series.isin(), series.wkn(),
                series.listing().priceFactor(), List.of(series.listing().exchangeId()), series.symbol(), "");
    }
}
