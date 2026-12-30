package demo.ui.fx.world;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.WorldImpact.Own;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.value.ChangeListener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Which shares the user means: those in the depot and on the watchlists, and the one a window shows. A warrant counts
 * as the share behind it. Lists that follow an index are not the user's choice and stay out, as do indexes and funds,
 * which no event reaches as a company.
 *
 * <p>Answers at once from any thread with what is known. What a product refers to and which industry a share belongs
 * to may follow later; {@link #onChange} tells.
 */
final class OwnShares implements AutoCloseable {
    private static final ProductLinks NO_LINKS = ProductLinks.none();

    private final Companies companies;
    private final Supplier<List<AccountPosition>> positions;
    private final Supplier<List<Watchlist>> watchlists;
    private final Supplier<ProductLinks> links;
    private final Function<String, String> branches;
    private final Map<String, String> branchOf = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final List<Subscription> subscriptions = new CopyOnWriteArrayList<>();
    private volatile List<AccountPosition> portfolio = List.of();
    private volatile ProductLinks followed = NO_LINKS;

    /** @param branches the industry label of a share by ISIN as its source words it; empty when unknown */
    OwnShares(Companies companies, Supplier<List<AccountPosition>> positions, Supplier<List<Watchlist>> watchlists,
              Supplier<ProductLinks> links, Function<String, String> branches) {
        this.companies = companies;
        this.positions = positions;
        this.watchlists = watchlists;
        this.links = links;
        this.branches = branches;
    }

    /** Reads depot and watchlists of the application and follows their changes; call on the interface thread. */
    static OwnShares of(DesktopContext context, Companies companies) {
        List<Supplier<List<AccountPosition>>> depots = new ArrayList<>();
        SecurityInformation information = context.securityInfo();
        OwnShares own = new OwnShares(companies, () -> depots.stream().flatMap(depot -> depot.get().stream()).toList(),
                () -> context.watchlists() == null ? List.of() : context.watchlists().all(),
                () -> context.research().findOr(ProductLinks.class, NO_LINKS),
                isin -> information == null ? "" : information.fundamentals(isin).filter(SecurityFundamentals::available)
                        .map(found -> found.profile().branch().strip()).orElse(""));
        if (context.accountOverview() != null) {
            var shown = context.accountOverview().portfolioProperty();
            own.portfolio = shown.get() == null ? List.of() : List.copyOf(shown.get().positions());
            depots.add(() -> own.portfolio);
            ChangeListener<com.aresstack.aitrader.domain.AccountPortfolio> follow = (observable, before, now) -> {
                // While the account is read again the last known positions stay, so nothing jumps.
                if (now == null) return;
                own.portfolio = List.copyOf(now.positions());
                own.changed();
            };
            shown.addListener(follow);
            own.subscriptions.add(() -> shown.removeListener(follow));
        }
        if (context.trading() != null) {
            depots.add(() -> {
                AccountState account = context.trading().data().account();
                return account == null || !account.positionsKnown() ? List.of() : account.positions();
            });
        }
        if (context.watchlists() != null) own.subscriptions.add(context.watchlists().observe(lists -> own.changed()));
        if (information != null) {
            own.subscriptions.add(information.observe(event -> {
                if (event instanceof SecurityInformation.Event.FundamentalsUpdated updated && own.branchOf.remove(updated.snapshot().isin()) != null) {
                    own.changed();
                }
            }));
        }
        return own;
    }

    /** The user's shares, those in the depot first. */
    List<Own> list() {
        Map<String, Own> found = new LinkedHashMap<>();
        for (AccountPosition position : positions.get()) {
            if (position.instrumentId() == null || position.instrumentId().isBlank() || position.quantity() != null && position.quantity().signum() == 0) continue;
            share(new Instrument(position.instrumentId(), "", "", "")).ifPresent(company -> found.put(company.isin(), new Own(company, true, false)));
        }
        for (Watchlist list : watchlists.get()) {
            if (list.index().isPresent()) continue;
            for (WatchlistEntry entry : list.entries()) {
                share(instrument(entry)).ifPresent(company -> found.merge(company.isin(), new Own(company, false, true),
                        (held, watched) -> new Own(held.company(), held.held(), true)));
            }
        }
        return List.copyOf(found.values());
    }

    /**
     * The share a security stands for: the share itself, or the one behind a warrant. Empty for an index, a fund, a
     * currency, and for a product nobody has looked up yet.
     */
    Optional<Company> share(Instrument asked) {
        if (asked == null) return Optional.empty();
        Optional<Company> listed = companies.find(isin(asked));
        if (listed.isPresent()) return listed;
        Instrument subject = links().find(DemoCompanies.withIsin(asked)).subject();
        String isin = isin(subject);
        if (isin.isEmpty() || subject.isIndex()) return Optional.empty();
        listed = companies.find(isin);
        if (listed.isPresent()) return listed;
        String branch = branchOf.computeIfAbsent(isin, branches);
        // The broker says what kind of security it is; without that only a company has an industry.
        boolean share = subject.type().equalsIgnoreCase("Aktie") || subject.type().isBlank() && !branch.isEmpty();
        return share ? Optional.of(companies.outside(isin, subject.name(), branch)) : Optional.empty();
    }

    /** The service may be installed after this one; its answers are followed from the first question on. */
    private ProductLinks links() {
        ProductLinks found = links.get();
        if (found != followed) {
            synchronized (this) {
                if (found != followed) {
                    followed = found;
                    subscriptions.add(found.onChange(link -> changed()));
                }
            }
        }
        return found;
    }

    /** Called on any thread when the user's shares, or what is known of them, changed. */
    Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    void changed() {
        listeners.forEach(Runnable::run);
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
        listeners.clear();
    }

    private static Instrument instrument(WatchlistEntry entry) {
        return new Instrument(entry.listing().instrumentId(), entry.instrumentName(), entry.listing().venue(), entry.listing().currency(),
                entry.isin(), entry.wkn(), null, List.of());
    }

    /** The broker's instrument id is the ISIN for most securities; the demo's ids name their company. */
    private static String isin(Instrument instrument) {
        String isin = InstrumentMasterData.withIsinFromId(DemoCompanies.withIsin(instrument)).isin();
        return Isin.valid(isin) ? isin : "";
    }
}
