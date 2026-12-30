package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.OrderFilter;
import com.aresstack.aitrader.application.OwnOrderBook;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.sources.OwnOrders;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms.Position;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms.Purchase;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeEvent;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import demo.ui.fx.notify.NoticeSettings;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Asks after a purchase whether its stop and its target should become alarms: once, on a card that leaves by itself.
 * It hears of purchases in the user's own practice accounts and of those the bank reports, and takes the alarms away
 * when the position is sold.
 */
final class PositionOffers implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(PositionOffers.class.getName());
    private static final String OFFER = "alert-offer:";

    private final PositionAlarms alarms;
    private final AlertDesk desk;
    private final AlertNotices.Mentions mentions;
    private final Function<Instrument, Runnable> chart;
    private final Executor worker;
    private final Clock clock;
    private final List<Subscription> subscriptions = new ArrayList<>();
    /** Sold at the bank in this run; whatever of it is still in the depot was sold only in part. */
    private final Set<String> soldAtBank = ConcurrentHashMap.newKeySet();

    /** @param chart brings the chart of a security on screen */
    PositionOffers(PositionAlarms alarms, AlertDesk desk, AlertNotices.Mentions mentions, Function<Instrument, Runnable> chart, Executor worker, Clock clock) {
        this.alarms = alarms;
        this.desk = desk;
        this.mentions = mentions;
        this.chart = chart;
        this.worker = worker;
        this.clock = clock;
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
    }

    // ── The practice accounts ──────────────────────────────────

    void follow(PracticeBroker broker) {
        subscriptions.add(broker.onEvent(event -> later(() -> practised(broker, event))));
        subscriptions.add(broker.onAccounts(() -> later(() -> gone(broker))));
    }

    private void practised(PracticeBroker broker, PracticeEvent event) {
        boolean bought = event.kind() == PracticeEvent.Kind.EXECUTED && event.order().filter(order -> order.terms().side() == OrderDraft.Side.BUY).isPresent();
        if (!bought) {
            gone(broker);
            return;
        }
        // A model account belongs to somebody else, who looks after it.
        if (!broker.ownAccounts().contains(event.account())) return;
        broker.positions(event.account()).stream().filter(position -> position.instrument().id().equals(event.instrument().id())).findFirst()
                .ifPresent(position -> ask(new Purchase(event.account(), position.instrument(), position.listing(), position.stop() != null, position.target() != null)));
    }

    /** The account knows at any time what it holds, also when it was begun anew or deleted. */
    private void gone(PracticeBroker broker) {
        alarms.known().stream().filter(position -> position.practice() != null)
                .filter(position -> !broker.accounts().contains(position.practice()) || broker.held(position.practice(), position.instrumentId()).signum() == 0)
                .forEach(alarms::sold);
    }

    // ── The depot of the bank ──────────────────────────────────

    void follow(OwnOrderFeed orders, TradingData data, MarketOverview market) {
        subscriptions.add(orders.subscribe(state -> {
            if (!state.changes().isEmpty()) later(() -> {
                executed(state, market);
                // The depot may have told before the order did.
                depot(data.account());
            });
        }));
        subscriptions.add(data.followAccount(this::depot));
    }

    private void executed(OwnOrderFeed.State state, MarketOverview market) {
        for (BrokerOrder order : OwnOrders.executed(state)) {
            if (order.instrumentId() == null) continue;
            if (order.side() == OrderDraft.Side.SELL) soldAtBank.add(order.instrumentId());
            if (order.side() != OrderDraft.Side.BUY) continue;
            soldAtBank.remove(order.instrumentId());
            Instrument bought = market.instrument(order.instrumentId()).orElse(null);
            if (bought == null) continue;
            List<BrokerOrder> exits = OwnOrderBook.filter(state.orders(), OrderFilter.OPEN, order.instrumentId()).stream()
                    .filter(open -> open.side() == OrderDraft.Side.SELL).toList();
            Listing venue = market.listings(bought).stream().filter(listing -> listing.exchangeId().equals(order.exchangeId())).findFirst().orElse(null);
            ask(new Purchase(null, bought, venue, exits.stream().anyMatch(exit -> exit.stop() != null), exits.stream().anyMatch(exit -> exit.stop() == null && exit.limit() != null)));
        }
    }

    private void depot(AccountState depot) {
        if (soldAtBank.isEmpty() || !depot.positionsKnown()) return;
        Set<String> held = depot.positions().stream().filter(position -> position.quantity() != null && position.quantity().signum() != 0)
                .map(AccountPosition::instrumentId).collect(Collectors.toSet());
        for (String sold : List.copyOf(soldAtBank)) {
            if (!held.contains(sold) && soldAtBank.remove(sold)) later(() -> alarms.sold(new Position(null, sold)));
        }
    }

    // ── The question ───────────────────────────────────────────

    private void ask(Purchase purchase) {
        if (!NoticeSettings.get().current().exits()) return;
        alarms.after(purchase).ifPresent(offer -> mentions.mention(new Notice(OFFER + place(purchase.practice()) + purchase.security().id(), Notice.Kind.INFO,
                offer.title(), offer.text(), offer.about(), clock.instant(), chart.apply(offer.about()))
                .offering(Notice.Action.of("Setzen", () -> desk.addAll(offer.alarms()))), false));
    }

    private static String place(AccountId practice) {
        return practice == null ? "" : practice.value() + ":";
    }

    /** Out of the way of whoever reported; a purchase that cannot be looked up is not asked about. */
    private void later(Runnable work) {
        worker.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Alarme zu einer Position nicht nachgeführt", failure);
            }
        });
    }
}
