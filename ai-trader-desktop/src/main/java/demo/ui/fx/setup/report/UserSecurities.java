package demo.ui.fx.setup.report;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.research.journal.JournalDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The securities that say something about the user: those in the watchlists, in the depot, behind orders, plans and alarms,
 * those of earlier trades and those the open windows show. Whatever stands in the list of an index is nobody's secret.
 *
 * <p>Used on the JavaFX thread. Nothing is looked up when the securities are asked for; the names of the positions, which
 * the account knows by a number only, are fetched beforehand.
 */
final class UserSecurities {
    /** The windows ask for the same names when the depot arrives; a little later the broker need not be asked again. */
    private static final long LATER_SECONDS = 20;

    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final Map<String, Instrument> named = new ConcurrentHashMap<>();

    UserSecurities(DesktopContext context, FxPerspectives perspectives) {
        this.context = context;
        this.perspectives = perspectives;
        context.accountOverview().portfolioProperty().addListener((observable, before, now) -> name());
        name();
    }

    private void name() {
        List<String> unknown = held().stream().filter(id -> !named.containsKey(id)).toList();
        if (unknown.isEmpty()) return;
        CompletableFuture.delayedExecutor(LATER_SECONDS, TimeUnit.SECONDS, context.worker()).execute(() -> {
            for (String id : unknown) attempt(() -> context.overview().instrument(id).ifPresent(instrument -> named.put(id, instrument)));
        });
    }

    /** What the broker calls the positions and what the open orders are about. */
    private Set<String> held() {
        Set<String> ids = new LinkedHashSet<>();
        Consumer<List<AccountPosition>> positions = list -> list.forEach(position -> ids.add(position.instrumentId()));
        attempt(() -> {
            var portfolio = context.accountOverview().portfolioProperty().get();
            if (portfolio != null) positions.accept(portfolio.positions());
        });
        attempt(() -> {
            var account = context.trading() == null ? null : context.trading().data().account();
            if (account != null && account.positionsKnown()) positions.accept(account.positions());
        });
        attempt(() -> {
            if (context.orders() != null) context.orders().feed().state().orders().forEach(order -> ids.add(order.instrumentId()));
        });
        ids.removeIf(id -> id == null || id.isBlank());
        return ids;
    }

    /** All of them, some more than once. */
    List<Instrument> all() {
        List<Instrument> found = new ArrayList<>();
        gather(found, () -> context.watchlists().all().stream().filter(list -> list.index().isEmpty()).flatMap(list -> list.entries().stream()).map(UserSecurities::of).toList());
        gather(found, () -> perspectives.tabs().stream().map(tab -> perspectives.workspace(tab.id())).filter(Objects::nonNull)
                .flatMap(desk -> desk.state().selections().values().stream()).map(selection -> selection.instrument()).toList());
        gather(found, () -> held().stream().map(id -> named.getOrDefault(id, new Instrument(id, "", "", ""))).toList());
        gather(found, () -> context.trading().plans().plans().stream().map(TradePlan::underlyingInstrument).map(UserSecurities::of).toList());
        gather(found, () -> context.research().find(AlertDesk.class).map(alerts -> alerts.all().stream().map(Alert::instrument).toList()).orElse(List.of()));
        gather(found, () -> context.research().find(JournalDesk.class).map(desk -> desk.journal().pages().stream().flatMap(page -> page.trades().trades().stream())
                .map(JournalTrade::instrument).distinct().map(UserSecurities::of).toList()).orElse(List.of()));
        // Who holds a warrant has an opinion about the share behind it.
        ProductLinks links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        for (Instrument instrument : List.copyOf(found)) {
            gather(found, () -> {
                ProductLink link = links.find(instrument);
                return link.underlying().map(underlying -> List.of(link.instrument(), underlying)).orElse(List.of());
            });
        }
        return found;
    }

    private static void gather(List<Instrument> found, Supplier<List<Instrument>> source) {
        attempt(() -> source.get().stream().filter(Objects::nonNull).forEach(found::add));
    }

    /** What one part of the program cannot tell must not keep the rest from being hidden. */
    private static void attempt(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException unreadable) {
            System.getLogger(UserSecurities.class.getName()).log(System.Logger.Level.WARNING, "Some securities may not be hidden", unreadable);
        }
    }

    private static Instrument of(WatchlistEntry entry) {
        return new Instrument(entry.listing().instrumentId(), entry.instrumentName(), "", "", entry.isin(), entry.wkn(), BigDecimal.ONE, List.of());
    }

    private static Instrument of(InstrumentRef reference) {
        return new Instrument(reference.instrumentId(), reference.name(), "", "", reference.isin(), reference.wkn(), BigDecimal.ONE, List.of());
    }
}
