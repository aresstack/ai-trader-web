package demo.ui.fx.setup.report;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The securities that say something about the user: those in the watchlists, in the depot, behind orders, plans and alarms,
 * and those the open windows show. Whatever stands in the list of an index is nobody's secret.
 */
final class UserSecurities {
    private final List<Instrument> found = new ArrayList<>();

    private UserSecurities() {
    }

    /** On the JavaFX thread; nothing is asked of a provider. */
    static List<Instrument> of(DesktopContext context, FxPerspectives perspectives) {
        UserSecurities user = new UserSecurities();
        // What one part of the program cannot tell must not keep the rest from being hidden.
        user.gather(() -> context.watchlists().all().stream().filter(list -> list.index().isEmpty()).flatMap(list -> list.entries().stream())
                .map(UserSecurities::of).toList());
        if (perspectives != null) user.gather(() -> perspectives.tabs().stream().map(tab -> perspectives.workspace(tab.id())).filter(java.util.Objects::nonNull)
                .flatMap(desk -> desk.state().selections().values().stream()).map(selection -> selection.instrument()).toList());
        user.gather(() -> {
            var portfolio = context.accountOverview().portfolioProperty().get();
            return portfolio == null ? List.of() : portfolio.positions().stream().map(position -> position.instrumentId()).map(UserSecurities::byId).toList();
        });
        if (context.orders() != null) user.gather(() -> context.orders().feed().state().orders().stream().map(order -> byId(order.instrumentId())).toList());
        user.gather(() -> context.trading().plans().plans().stream().map(TradePlan::underlyingInstrument).map(UserSecurities::of).toList());
        ResearchServices services = context.research();
        services.find(AlertDesk.class).ifPresent(alerts -> user.gather(() -> alerts.all().stream().map(Alert::instrument).toList()));
        return List.copyOf(user.found);
    }

    private void gather(Supplier<List<Instrument>> source) {
        try {
            for (Instrument instrument : source.get()) if (instrument != null) found.add(instrument);
        } catch (RuntimeException unreadable) {
            System.getLogger(UserSecurities.class.getName()).log(System.Logger.Level.WARNING, "Some securities are not hidden by their names", unreadable);
        }
    }

    private static Instrument byId(String id) {
        return new Instrument(id, "", "", "");
    }

    private static Instrument of(WatchlistEntry entry) {
        return new Instrument(entry.listing().instrumentId(), entry.instrumentName(), "", "", entry.isin(), entry.wkn(), BigDecimal.ONE, List.of());
    }

    private static Instrument of(InstrumentRef reference) {
        return new Instrument(reference.instrumentId(), reference.name(), "", "", reference.isin(), reference.wkn(), BigDecimal.ONE, List.of());
    }
}
