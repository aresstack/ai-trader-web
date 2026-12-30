package demo.ui.fx.research.journal;

import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.journal.Journal;
import com.aresstack.aitrader.application.journal.JournalBook;
import com.aresstack.aitrader.application.journal.JournalSources;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.journal.JournalProduct;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hands the journal every execution: of the practice accounts as soon as one happens, of the real depot when the bank
 * reports its orders. Reads only. The user's real trades go nowhere but into the journal's file.
 */
final class JournalFeed implements AutoCloseable {
    private final DesktopContext context;
    private final List<Subscription> following = new ArrayList<>();
    private final Map<String, JournalProduct> products = new ConcurrentHashMap<>();
    private final Set<String> asked = ConcurrentHashMap.newKeySet();
    private volatile Journal journal;

    JournalFeed(DesktopContext context) {
        this.context = context;
    }

    void follow(Journal target) {
        journal = target;
        following.add(context.trading().history().onChange(target::refresh));
        if (context.accountOverview() != null) context.accountOverview().practice().ifPresent(this::practice);
        if (context.orders() != null) following.add(context.orders().feed().subscribe(state -> context.worker().execute(() -> bank(state))));
    }

    private void practice(PracticeBroker broker) {
        following.add(broker.onReport(account -> context.worker().execute(() -> hand(broker, account))));
        following.add(broker.onAccounts(() -> context.worker().execute(() -> accounts(broker))));
        context.worker().execute(() -> accounts(broker));
    }

    private void accounts(PracticeBroker broker) {
        List<AccountId> own = broker.ownAccounts();
        own.forEach(account -> hand(broker, account));
        journal.practising(own.stream().flatMap(account -> JournalSources.practiceBook(broker, account).stream()).map(JournalBook::id).toList());
    }

    private void hand(PracticeBroker broker, AccountId account) {
        try {
            // Accounts of advisors and ideas are not the user's trades.
            if (!broker.ownAccounts().contains(account)) return;
            JournalSources.practiceBook(broker, account).ifPresent(book -> journal.complete(book, JournalSources.practice(broker, account)));
        } catch (IllegalArgumentException | IllegalStateException removed) {
            // The account has just been deleted.
        }
    }

    // ── The bank ────────────────────────────────────────────────

    private void bank(OwnOrderFeed.State state) {
        if (state.account() == null || !state.status().hasOrders()) return;
        String id = state.account().value();
        JournalBook book = new JournalBook(id, "Depot" + ending(id), false, false);
        journal.latest(book, JournalSources.bank(id, state.orders(), this::instrument, this::currency, this::fee));
    }

    static String ending(String account) {
        String digits = account.replaceAll("\\D", "");
        return digits.length() < 4 ? "" : " …" + digits.substring(digits.length() - 4);
    }

    private Optional<Instrument> instrument(String id) {
        try {
            return context.overview().instrument(id);
        } catch (RuntimeException unreachable) {
            return Optional.empty();
        }
    }

    private String currency(BrokerOrder order) {
        try {
            return instrument(order.instrumentId()).map(instrument -> listing(order, instrument).map(Listing::currency)
                    .filter(known -> !known.isBlank()).orElse(instrument.currency())).orElse("EUR");
        } catch (RuntimeException unreachable) {
            return "EUR";
        }
    }

    private Optional<Listing> listing(BrokerOrder order, Instrument instrument) {
        return context.overview().listings(instrument).stream().filter(listing -> listing.exchangeId().equals(order.exchangeId())).findFirst();
    }

    private Optional<BigDecimal> fee(BrokerOrder order, Instrument instrument, OrderExecution execution) {
        Instant at = execution.time() == null ? order.lastChange() : execution.time();
        if (at == null || instrument == null) return Optional.empty();
        BigDecimal factor = instrument.priceFactor() == null || instrument.priceFactor().signum() <= 0 ? BigDecimal.ONE : instrument.priceFactor();
        Money volume = new Money(execution.price().multiply(execution.quantity()).multiply(factor), currency(order));
        OrderDraft.Type type = order.stop() != null ? OrderDraft.Type.STOP : order.limit() != null ? OrderDraft.Type.LIMIT : OrderDraft.Type.MARKET;
        try {
            String venue = listing(order, instrument).map(listing -> DirectTrading.names(listing, instrument.issuer())).orElse(order.exchangeId());
            return context.trading().costs().fee(new FeeRequest("", "", venue, instrument.issuer(), ProductType.tariffGroupOf(instrument.type()),
                    order.side(), type, execution.quantity(), volume, at, 1)).total().filter(fee -> fee.currency().equals("EUR")).map(Money::amount);
        } catch (RuntimeException noTariff) {
            return Optional.empty();
        }
    }

    // ── Papers from files ───────────────────────────────────────

    /** What a paper of a file is: from its name at once, from the bank as soon as it has answered. */
    JournalProduct product(InstrumentRef paper) {
        JournalProduct known = products.get(paper.key());
        if (known != null) return known;
        if (connected() && asked.add(paper.key())) context.worker().execute(() -> {
            try {
                context.trading().data().instrument(paper).ifPresent(found -> {
                    products.put(paper.key(), JournalSources.product(found, null));
                    if (journal != null) journal.refresh();
                });
            } catch (RuntimeException unreachable) {
                asked.remove(paper.key());
            }
        });
        return byName(paper.name());
    }

    static JournalProduct byName(String name) {
        String text = " " + name.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{N}]+", " ") + " ";
        if (text.contains(" call ") || text.contains(" put ") || text.contains("optionsschein")) return JournalProduct.WARRANT;
        if (text.contains("turbo") || text.contains("knock") || text.contains("faktor") || text.contains("zertifikat") || text.contains(" mini ")) return JournalProduct.CERTIFICATE;
        return text.contains(" etf ") || text.contains(" ucits ") ? JournalProduct.FUND : JournalProduct.OTHER;
    }

    private boolean connected() {
        return context.connection() != null && context.connection().state() == demo.ui.fx.connection.ConnectionController.State.CONNECTED;
    }

    @Override public void close() {
        following.forEach(Subscription::close);
    }
}
