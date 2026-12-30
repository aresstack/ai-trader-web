package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.practice.PracticeReport;
import com.aresstack.aitrader.application.today.cards.DepotSource;
import com.aresstack.aitrader.application.today.cards.TodayInstruments;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import demo.ui.fx.account.AccountDisplay;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.practice.PracticeDesk;
import javafx.beans.InvalidationListener;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The practice account the user trades in as the start page reads it: the one chosen last. It is told from the first
 * trade on, or once the user has chosen it by hand; play money that nobody has touched says nothing.
 */
final class PracticeDepot implements DepotSource, AutoCloseable {
    private final PracticeDesk desk;
    private final AccountOverviewController accounts;
    private final InvalidationListener listener = changed -> choose();
    private volatile AccountId account;

    /** Made and closed on the JavaFX thread. */
    PracticeDepot(PracticeDesk desk, AccountOverviewController accounts) {
        this.desk = desk;
        this.accounts = accounts;
        accounts.selectedProperty().addListener(listener);
        choose();
    }

    private void choose() {
        accounts.selectedProperty().get();
        account = desk.account();
    }

    @Override public Optional<Depot> read() {
        PracticeBroker broker = desk.broker();
        List<AccountId> own = broker.ownAccounts();
        AccountId last = account;
        AccountId shown = own.contains(last) ? last : own.getFirst();
        List<PracticePosition> positions = broker.positions(shown);
        List<BrokerOrder> orders = broker.orders(shown);
        boolean used = !positions.isEmpty() || !orders.isEmpty() || !broker.bookings(shown).isEmpty();
        if (!used && !shown.value().equals(broker.settings().selected())) return Optional.of(Depot.UNUSED);
        PracticeReport report = broker.report(shown);
        Map<String, TodayInstruments.Found> known = new LinkedHashMap<>();
        positions.forEach(position -> known.put(position.instrument().id(), new TodayInstruments.Found(position.instrument(), position.listing())));
        orders.forEach(order -> broker.instrument(shown, order.instrumentId()).map(PracticeDepot::found).ifPresent(found -> known.putIfAbsent(order.instrumentId(), found)));
        return Optional.of(new Depot(own.size() > 1 ? AccountDisplay.identifier(shown) : "Spielgeld", "EUR", report.total(), broker.portfolio(shown).positions(), orders,
                List.copyOf(known.values()), new Course(report.startCapital(), report.days())));
    }

    private static TodayInstruments.Found found(PracticeInstrument kept) {
        return new TodayInstruments.Found(kept.instrument(), kept.listing());
    }

    @Override public void close() {
        accounts.selectedProperty().removeListener(listener);
    }
}
