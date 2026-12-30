package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.InstrumentLinks;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.events.ProductEnd;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The securities the user holds or watches, as the calendar looks for their dates: the depot first, then the
 * underlyings of the products in it, then the watchlists. A list that mirrors an index is no choice of the user
 * and does not count. A product also has a date of its own, the day it ends.
 */
final class OwnValues {
    /**
     * @param values whose dates count
     * @param ends   the last day of every product among them, as far as its terms are known
     * @param pieces how many of each security are in the depot, by its identifier
     */
    record Own(List<OwnValue> values, List<CalendarItem> ends, Map<String, BigDecimal> pieces) {
        static final Own NOTHING = new Own(List.of(), List.of(), Map.of());
    }

    /**
     * Something of the user that the figures of a company move.
     *
     * @param link    the share itself or a product on it
     * @param holding the pieces in the depot; null for a product that is only on a watchlist
     * @param value   what the broker says the shares are worth, null when it does not; a product is valued by its own prices
     */
    record Stake(Instrument instrument, ProductLink link, Holding holding, Money value) {
    }

    private final DesktopContext context;
    private final DateLinks links;
    /** Names of positions, which the account knows by their identifier only. */
    private final Map<String, Optional<Instrument>> instruments = new ConcurrentHashMap<>();
    private final Set<String> asked = ConcurrentHashMap.newKeySet();
    private final Runnable changed;

    /** @param changed called on a worker once the name of a position is known */
    OwnValues(DesktopContext context, DateLinks links, Runnable changed) {
        this.context = context;
        this.links = links;
        this.changed = changed;
    }

    /** Never blocks: what is known now, each security once with its strongest relation. */
    Own all() {
        Map<String, OwnValue> values = new LinkedHashMap<>();
        Map<String, CalendarItem> ends = new LinkedHashMap<>();
        Map<String, BigDecimal> pieces = new LinkedHashMap<>();
        for (AccountPosition position : positions()) {
            String id = position.instrumentId();
            if (id == null || id.isBlank()) continue;
            Holding.of(position).ifPresent(holding -> pieces.put(id, holding.quantity().stripTrailingZeros()));
            ProductLink link = links.product(new InstrumentRef(id, "", "", ""));
            Instrument instrument = instrument(id);
            // The account names a position by its identifier; the broker is asked for the name.
            String own = instrument != null ? instrument.name() : link.instrument().name().equals(id) ? "" : link.instrument().name();
            OwnValue.Relation relation = link.known() ? OwnValue.Relation.UNDERLYING : OwnValue.Relation.HELD;
            values.put("position|" + id, new OwnValue(link.known() ? link.subject().name() : own, links.of(link).keys(), relation, link.known() ? own : "", instrument));
            end(ends, link, own, id, OwnValue.Relation.HELD, "", instrument);
        }
        for (Watchlist list : watchlists()) {
            if (list.index().isPresent()) continue;
            for (WatchlistEntry entry : list.entries()) {
                Instrument instrument = instrument(entry);
                InstrumentLinks.Link link = links.of(instrument);
                if (link.keys().isEmpty()) continue;
                values.putIfAbsent("watched|" + link.keys(), new OwnValue(entry.instrumentName(), link.keys(), OwnValue.Relation.WATCHED, list.name(), instrument));
                if (link.expiry() != null) {
                    end(ends, links.product(InstrumentRef.of(instrument)), entry.instrumentName(), instrument.id(), OwnValue.Relation.WATCHED, list.name(), instrument);
                }
            }
        }
        return new Own(List.copyOf(values.values()), List.copyOf(ends.values()), Map.copyOf(pieces));
    }

    /** A product counts once, as part of the depot rather than of a watchlist. */
    private static void end(Map<String, CalendarItem> ends, ProductLink link, String name, String id, OwnValue.Relation relation, String via, Instrument instrument) {
        LocalDate day = link.lastDay().orElse(null);
        if (day == null) return;
        String key = link.instrument().isin().isBlank() ? id : link.instrument().isin();
        String title = name.isBlank() ? ProductText.title(link) : name;
        // The broker's identifier often is the ISIN itself.
        OwnValue own = new OwnValue(title, new LinkedHashSet<>(List.of(id, key)), relation, via, instrument == null ? link.instrument() : instrument);
        ends.putIfAbsent(key, ProductEnd.of(title, key, day, own, link.asOf().orElse(Instant.EPOCH)));
    }

    /** ISINs, identifiers and tickers of everything in the depot, for the calendar's group of open positions. */
    Set<String> positionKeys() {
        Set<String> keys = new LinkedHashSet<>();
        for (AccountPosition position : positions()) {
            String id = position.instrumentId();
            if (id == null || id.isBlank()) continue;
            keys.add(id);
            keys.addAll(links.of(links.product(new InstrumentRef(id, "", "", ""))).keys());
        }
        return keys;
    }

    /**
     * What the figures of a company move, the shares in the depot first, then the products there and those on the watchlists; a share
     * that is only watched has nothing at stake. Never blocks.
     *
     * @param companies the company as the sources name it
     */
    List<Stake> stakes(Collection<EventSubject> companies) {
        Map<String, Stake> stakes = new LinkedHashMap<>();
        String currency = currency();
        for (AccountPosition position : positions()) {
            String id = position.instrumentId();
            Holding holding = Holding.of(position).orElse(null);
            if (id == null || id.isBlank() || holding == null) continue;
            ProductLink link = links.product(new InstrumentRef(id, "", "", ""));
            if (!concerns(link, companies)) continue;
            Instrument instrument = instrument(id);
            Money value = link.product() || position.netValue() == null ? null : new Money(position.netValue(), currency);
            stakes.put(id, new Stake(instrument == null ? link.instrument() : instrument, link, holding, value));
        }
        for (Watchlist list : watchlists()) {
            if (list.index().isPresent()) continue;
            for (WatchlistEntry entry : list.entries()) {
                Instrument instrument = instrument(entry);
                ProductLink link = links.product(InstrumentRef.of(instrument));
                if (link.product() && concerns(link, companies)) stakes.putIfAbsent(instrument.id(), new Stake(instrument, link, null, null));
            }
        }
        return stakes.values().stream().sorted(Comparator.comparing(stake -> stake.link().product())).toList();
    }

    private boolean concerns(ProductLink link, Collection<EventSubject> companies) {
        Set<String> keys = links.of(link).keys();
        return companies.stream().anyMatch(company -> keys.contains(company.isin()) || keys.contains(company.symbol()));
    }

    private String currency() {
        AccountPortfolio portfolio = context.accountOverview() == null ? null : context.accountOverview().portfolioProperty().get();
        return portfolio == null || portfolio.currency() == null || portfolio.currency().isBlank() ? "EUR" : portfolio.currency();
    }

    private List<AccountPosition> positions() {
        Map<String, AccountPosition> positions = new LinkedHashMap<>();
        var accounts = context.accountOverview();
        AccountPortfolio portfolio = accounts == null ? null : accounts.portfolioProperty().get();
        if (portfolio != null) for (AccountPosition position : portfolio.positions()) positions.putIfAbsent(position.instrumentId(), position);
        var account = context.trading() == null ? null : context.trading().data().account();
        if (account != null && account.positionsKnown()) for (AccountPosition position : account.positions()) positions.putIfAbsent(position.instrumentId(), position);
        return new ArrayList<>(positions.values());
    }

    private Collection<Watchlist> watchlists() {
        return context.watchlists() == null ? List.of() : context.watchlists().all();
    }

    private static Instrument instrument(WatchlistEntry entry) {
        return new Instrument(entry.listing().instrumentId(), entry.instrumentName(), entry.listing().venue(), entry.listing().currency(),
                entry.isin(), entry.wkn(), BigDecimal.ONE, List.of());
    }

    private Instrument instrument(String id) {
        Optional<Instrument> known = instruments.get(id);
        if (known != null) return known.orElse(null);
        if (context.overview() != null && asked.add(id)) {
            context.worker().execute(() -> {
                try {
                    Optional<Instrument> found = context.overview().instrument(id);
                    if (found.isPresent()) {
                        instruments.put(id, found);
                        changed.run();
                    }
                } catch (RuntimeException failure) {
                    // The position keeps its date without a name of its own; the next look asks again.
                } finally {
                    if (!instruments.containsKey(id)) asked.remove(id);
                }
            });
        }
        return null;
    }
}
