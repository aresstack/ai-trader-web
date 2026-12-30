package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.StoredCasePrices;
import com.aresstack.aitrader.application.news.reaction.NewsReactions;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.today.cards.MarketEntry;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TradingVenue;
import demo.ui.fx.BrokerInstruments;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Where the prices behind the news are read: those of a share at its home exchange, because there most of it is traded and
 * a report shows first; those of anything else, e.g. a warrant, where the user looks at them too. Every venue of a share
 * costs the broker one question, so only those that may be needed are asked for.
 */
final class ReactionPrices implements NewsReactions.Prices {
    /** German venues that trade from the morning until late in the evening, the busiest first. */
    private static final List<String> LONG_DAYS = List.of("TDG", "LSX", "GTX", "STG", "FRA");
    /** So many of them are asked for; one of them has prices. */
    private static final int ASKED = 3;

    private final MarketOverview overview;
    private final ListingPreference venues;
    private final Companies companies;
    private final Supplier<DailyHistory> history;

    /** @param history what is kept of a share says where it is at home without asking the broker; null while there is none */
    ReactionPrices(MarketOverview overview, ListingPreference venues, Companies companies, Supplier<DailyHistory> history) {
        this.overview = overview;
        this.venues = venues;
        this.companies = companies;
        this.history = history;
    }

    @Override public Optional<Place> home(String security) {
        HomeMarket market = companies.find(security).map(Company::market).map(StoredCasePrices::market).orElse(null);
        return kept(security, market).or(() -> instrument(security).flatMap(found -> home(found, market == null ? market(found) : market)
                .map(listing -> new Place(found, listing))));
    }

    /** The home exchange as the daily prices of the share name it. */
    private Optional<Place> kept(String isin, HomeMarket market) {
        DailyHistory kept = history.get();
        if (market == null || kept == null) return Optional.empty();
        return kept.stored(isin, market, 1).filter(DailySeries::homeListing).filter(series -> best(market, series.listing())).map(series ->
                new Place(new Instrument(series.instrumentId(), series.name(), series.listing().venue(), series.listing().currency(), isin, series.wkn(),
                        BigDecimal.ONE, List.of(series.listing().exchangeId()), series.symbol(), "Aktie"), series.listing()));
    }

    private Optional<Listing> home(Instrument security, HomeMarket market) {
        if (market == null) return venues.choose(security, overview.listings(security));
        List<Listing> listings = overview.listings(at(security, exchange -> market.exchangeIds().stream().anyMatch(home -> TradingVenue.same(home, exchange))));
        return listings.stream().filter(listing -> best(market, listing)).findFirst().or(() -> market.choose(listings)).or(() -> venues.choose(security, listings));
    }

    /** The first of its exchanges: Frankfurt trades German shares as well, but Xetra makes their price. */
    private static boolean best(HomeMarket market, Listing listing) {
        return !market.exchangeIds().equals(HomeMarket.GERMANY.exchangeIds()) || TradingVenue.of(listing.exchangeId()).filter(TradingVenue.XETRA::equals).isPresent();
    }

    /** Where a share is at home that no list of the program names; null for anything that is no share. */
    private static HomeMarket market(Instrument security) {
        if (!security.type().equalsIgnoreCase("Aktie")) return null;
        boolean american = security.isin().startsWith("US") || !security.isin().startsWith("DE") && security.exchangeIds().stream()
                .anyMatch(exchange -> HomeMarket.US.exchangeIds().stream().anyMatch(exchange::equalsIgnoreCase));
        return american ? HomeMarket.US : HomeMarket.GERMANY;
    }

    @Override public Optional<Place> beside(String security, Place home) {
        if (home.instrument().isIndex()) return indication(security);
        if (!home.instrument().type().equalsIgnoreCase("Aktie")) return Optional.empty();
        Instrument share = instrument(security).orElse(null);
        if (share == null) return Optional.empty();
        Predicate<String> other = exchange -> !TradingVenue.same(exchange, home.listing().exchangeId());
        List<String> late = LONG_DAYS.stream().flatMap(venue -> share.exchangeIds().stream().filter(exchange -> TradingVenue.same(venue, exchange)))
                .filter(other).limit(ASKED).toList();
        List<Listing> listings = overview.listings(at(share, late.isEmpty() ? other : late::contains)).stream()
                .filter(listing -> listing.currency().equalsIgnoreCase("EUR") && VenueHours.of(null, listing).known()).toList();
        return venues.choose(share, listings).map(listing -> new Place(share, listing));
    }

    /** The big indexes have a price at a bank from the night on until late in the evening. */
    private Optional<Place> indication(String index) {
        return MarketEntry.all().stream().filter(market -> market.ids().contains(index)).flatMap(market -> market.early().stream()).findFirst()
                .flatMap(this::instrument).flatMap(found -> venues.choose(found, overview.listings(found)))
                // Its hours are those of the bank, not of the exchange behind the index.
                .map(listing -> new Place(null, listing));
    }

    @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) {
        return overview.history(listing, request);
    }

    /** The security only with the exchanges that fit; with all of them where none does. */
    private static Instrument at(Instrument security, Predicate<String> fits) {
        List<String> exchanges = new ArrayList<>(security.exchangeIds());
        exchanges.removeIf(fits.negate());
        if (exchanges.isEmpty()) return security;
        return new Instrument(security.id(), security.name(), security.venue(), security.currency(), security.isin(), security.wkn(), security.priceFactor(),
                exchanges, security.symbol(), security.type(), security.issuer());
    }

    /** @param security an ISIN, or the id at the broker */
    private Optional<Instrument> instrument(String security) {
        Optional<Instrument> invented = StoryValues.invented(security);
        if (invented.isPresent()) return invented;
        try {
            // The broker leaves the ISIN empty where it is the id; its country tells where a security is at home.
            Optional<Instrument> known = overview.instrument(security).map(InstrumentMasterData::withIsinFromId);
            if (known.isPresent()) return known;
        } catch (RuntimeException unknown) {
            // The search knows some securities the direct question does not.
        }
        return BrokerInstruments.byIsin(overview, security);
    }
}
