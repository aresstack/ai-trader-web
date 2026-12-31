package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.OrderOutlook;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.practice.OrderConditions;
import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeFees;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import com.aresstack.aitrader.domain.practice.PracticeLedger;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.practice.PracticeSettings;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * The broker of the practice accounts: play money, real prices. It answers through the same ports
 * as the bank's connection, so depot, order ticket and order list need no second version.
 *
 * <p><b>Safety by construction.</b> This class only knows a {@link PracticeMarket}, which can read
 * prices and nothing else. It holds no reference to a connection, refuses every account that is
 * not a practice account, and keeps its orders in its own books. No order given to it can reach a
 * bank, whatever the caller does.
 *
 * <p>Orders are executed by running quotes ({@link OrderWatch}). For the time in which the program
 * was off or had no connection the finished candles are gone through afterwards, so a limit that
 * was reached at noon is executed even when the program is started in the evening.
 *
 * <p>Works on one worker thread; the books are guarded by this object's monitor. Reading prices
 * and telling listeners happens outside of it.
 */
public final class PracticeBroker implements AccountDataPort, OrderTradingPort.PlayMoney, AutoCloseable {
    /** An interruption up to this length is bridged by the next quote. */
    static final Duration UNWATCHED = Duration.ofMinutes(3);
    static final Duration RETRY = Duration.ofMinutes(1);
    private static final Duration RATE_RETRY = Duration.ofSeconds(10);
    /** How often a missing history is asked for while quotes do arrive; then the gap is left open. */
    static final int HISTORY_ATTEMPTS = 3;
    /** An immediate order that sees no fresh quote for so long has found no match. */
    static final Duration IMMEDIATE = Duration.ofSeconds(30);
    /** Prices alone are written down now and then; orders and bookings at once. */
    private static final Duration SAVE_INTERVAL = Duration.ofMinutes(1);
    private static final Duration PULSE = Duration.ofMillis(400);
    /** Without new quotes the orders are looked at this often, for opening times and expiries. */
    private static final Duration IDLE = Duration.ofSeconds(2);

    private record Reader<T>(AccountId account, Consumer<T> onValue) {
    }

    private final PracticeStore store;
    private final Clock clock;
    private final Executor worker;
    private final Runnable stopWorker;
    private final Map<AccountId, PracticeBook> books = new LinkedHashMap<>();
    private final Set<AccountId> unsaved = new HashSet<>();
    private Instant saved = Instant.EPOCH;
    private volatile PracticeSettings settings;

    private volatile PracticeMarket market;
    private final Map<String, Subscription> followed = new HashMap<>();
    private final Set<String> quoted = ConcurrentHashMap.newKeySet();
    private final Map<String, BigDecimal> rates = new ConcurrentHashMap<>();
    /** When a rate is worth asking for again. */
    private final Map<String, Instant> rateDue = new HashMap<>();
    private final Map<String, Instant> retryAt = new HashMap<>();
    private final Map<String, Integer> attempts = new HashMap<>();
    private final AtomicBoolean arrived = new AtomicBoolean();
    private Instant looked = Instant.EPOCH;
    private final PracticeUpkeep upkeep = new PracticeUpkeep(this);
    private volatile boolean closed;

    private final List<Reader<AccountPortfolio>> portfolioReaders = new CopyOnWriteArrayList<>();
    private final List<Reader<List<AccountCash>>> cashReaders = new CopyOnWriteArrayList<>();
    private final List<Reader<List<BrokerOrder>>> orderReaders = new CopyOnWriteArrayList<>();
    private final List<Consumer<PracticeEvent>> eventReaders = new CopyOnWriteArrayList<>();
    private final List<Runnable> accountReaders = new CopyOnWriteArrayList<>();
    private final List<Consumer<AccountId>> reportReaders = new CopyOnWriteArrayList<>();

    private final PracticeBook.Pricing pricing = new PracticeBook.Pricing() {
        @Override public Optional<BigDecimal> perEuro(String currency) {
            return Optional.ofNullable(rates.get(currency));
        }

        @Override public Optional<BigDecimal> perEuro(String currency, Instant at) {
            LocalDate day = LocalDate.ofInstant(at, clock.getZone());
            PracticeMarket current = market;
            if (current == null || !day.isBefore(today())) return perEuro(currency);
            return current.perEuro(currency, day).filter(rate -> rate.signum() > 0).or(() -> perEuro(currency));
        }

        @Override public FeeQuote fee(FeeRequest request) {
            PracticeMarket current = market;
            return current == null ? FeeQuote.unknown("", "Die Preisliste ist noch nicht geladen.") : current.fee(request);
        }

        @Override public String feeGroup(Instrument instrument) {
            PracticeMarket current = market;
            return current == null ? "" : current.feeGroup(instrument);
        }

        @Override public TradingCalendar calendar(String exchangeId) {
            PracticeMarket current = market;
            return current == null ? TradingCalendar.weekdays(ZoneId.of("Europe/Berlin"), LocalTime.of(8, 0), LocalTime.of(22, 0), null)
                    : current.calendar(exchangeId);
        }
    };

    /** @param worker runs the work in the order it is given, one task at a time */
    public PracticeBroker(PracticeStore store, Clock clock, Executor worker) {
        this(store, clock, worker, () -> { });
    }

    private PracticeBroker(PracticeStore store, Clock clock, Executor worker, Runnable stopWorker) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.stopWorker = stopWorker;
        this.settings = store.settings();
        for (PracticeAccount account : store.load()) books.put(account.accountId(), new PracticeBook(account));
        for (PracticeBook book : books.values()) {
            for (PracticeInstrument entry : book.snapshot().instruments().values()) {
                if (entry.price() != null && entry.price().perEuro() != null) rates.putIfAbsent(entry.currency(), entry.price().perEuro());
            }
        }
        if (books.values().stream().noneMatch(book -> book.owner().isEmpty())) open("", PracticeAccount.USUAL_CAPITAL);
    }

    /** A broker with its own thread that looks at its orders every few seconds until closed. */
    public static PracticeBroker running(PracticeStore store, Clock clock) {
        ScheduledExecutorService thread = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread worker = new Thread(task, "practice-account");
            worker.setDaemon(true);
            return worker;
        });
        PracticeBroker broker = new PracticeBroker(store, clock, thread, thread::shutdown);
        thread.scheduleWithFixedDelay(broker::pulse, PULSE.toMillis(), PULSE.toMillis(), TimeUnit.MILLISECONDS);
        return broker;
    }

    /** Give the accounts their view of the market. Until then they can be read, but no order is accepted. */
    public void attach(PracticeMarket source) {
        market = Objects.requireNonNull(source, "market");
        execute(this::tick);
    }

    /**
     * The market may know more than before: a connection is there or exchange rates have arrived. What was looked for
     * in vain is looked for at once instead of after a pause.
     */
    public void lookAgain() {
        synchronized (rateDue) {
            rateDue.clear();
        }
        execute(() -> {
            retryAt.clear();
            upkeep.lookAgain();
            tick();
        });
    }

    private void execute(Runnable task) {
        try {
            worker.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException stopping) {
            // The program is closing; the books are already on disk.
        }
    }

    // ── The accounts ────────────────────────────────────────────

    /** The user's own accounts first, then the model accounts of others. */
    @Override public synchronized List<AccountId> accounts() {
        List<AccountId> all = new ArrayList<>(ownAccounts());
        books.values().stream().filter(book -> !book.owner().isEmpty()).forEach(book -> all.add(book.id()));
        return List.copyOf(all);
    }

    /** The accounts the user trades in. */
    public synchronized List<AccountId> ownAccounts() {
        return books.values().stream().filter(book -> book.owner().isEmpty()).map(PracticeBook::id).toList();
    }

    /** Who trades in an account instead of the user; empty for the user's own. */
    public synchronized String owner(AccountId account) {
        return book(account).owner();
    }

    public synchronized String name(AccountId account) {
        return book(account).name();
    }

    /**
     * Open another account of the user. The account chosen in the windows stays the same.
     *
     * @param name empty for the next free "Übungskonto n"
     */
    public AccountId open(String name, BigDecimal capital) {
        return open(name, "", capital);
    }

    /**
     * Open an account somebody else trades in, e.g. the model depot of an advisor. The user can look
     * into it but gives no orders there.
     */
    public AccountId openModel(String owner, String name, BigDecimal capital) {
        if (owner == null || owner.isBlank()) throw new IllegalArgumentException("A model account needs an owner.");
        return open(name, owner, capital);
    }

    private AccountId open(String name, String owner, BigDecimal capital) {
        AccountId id;
        synchronized (this) {
            int number = Math.max(store.nextNumber(), books.keySet().stream().mapToInt(PracticeAccounts::numberOf).max().orElse(0) + 1);
            id = PracticeAccounts.numbered(number);
            PracticeBook book = new PracticeBook(PracticeAccount.open(id, name == null || name.isBlank() ? freeName() : name, owner, capital, null,
                    clock.instant(), 1));
            books.put(id, book);
            save(book);
        }
        accountReaders.forEach(Runnable::run);
        return id;
    }

    private String freeName() {
        Set<String> taken = new HashSet<>();
        books.values().forEach(book -> taken.add(book.name()));
        if (!taken.contains(PracticeAccount.USUAL_NAME)) return PracticeAccount.USUAL_NAME;
        int number = 2;
        while (taken.contains(PracticeAccount.USUAL_NAME + " " + number)) number++;
        return PracticeAccount.USUAL_NAME + " " + number;
    }

    public void rename(AccountId account, String name) {
        synchronized (this) {
            book(account).rename(name);
            save(book(account));
        }
        accountReaders.forEach(Runnable::run);
    }

    /** Begin again with fresh play money; what was there is put aside, not thrown away. */
    public void startOver(AccountId account, BigDecimal capital) {
        synchronized (this) {
            PracticeBook old = book(account);
            // Numbers go on, so an order of the new account is never mistaken for one of the old.
            PracticeAccount fresh = PracticeAccount.open(account, old.name(), old.owner(), capital, old.fees(), clock.instant(),
                    old.snapshot().lastNumber() + 1);
            store.archive(old.snapshot());
            books.put(account, new PracticeBook(fresh));
            save(books.get(account));
        }
        execute(this::evaluate);
        publish(Set.of(account), List.of());
        accountReaders.forEach(Runnable::run);
    }

    /** Delete an account; the last one cannot go. */
    public void remove(AccountId account) {
        synchronized (this) {
            PracticeBook book = book(account);
            if (book.owner().isEmpty() && ownAccounts().size() == 1) throw new IllegalStateException("Ein Übungskonto bleibt immer bestehen. Du kannst es neu beginnen.");
            store.archive(book.snapshot());
            store.remove(book.snapshot());
            books.remove(account);
            unsaved.remove(account);
        }
        execute(this::evaluate);
        accountReaders.forEach(Runnable::run);
    }

    public synchronized PracticeFees fees(AccountId account) {
        return book(account).fees();
    }

    public void fees(AccountId account, PracticeFees fees) {
        synchronized (this) {
            book(account).fees(Objects.requireNonNull(fees, "fees"));
            save(book(account));
        }
        publish(Set.of(account), List.of());
    }

    public synchronized PracticeReport report(AccountId account) {
        return book(account).report(today(), pricing);
    }

    public synchronized List<PracticeBooking> bookings(AccountId account) {
        return book(account).bookings();
    }

    /** The result a booking closed with; empty for one that closed nothing. */
    public synchronized Optional<BigDecimal> resultOf(AccountId account, String bookingId) {
        return Optional.ofNullable(book(account).ledger().resultOf(bookingId));
    }

    public synchronized List<PracticeOrder> practiceOrders(AccountId account) {
        return book(account).orders();
    }

    /** What an account remembers of an instrument it holds, has traded or has orders for. */
    public synchronized Optional<PracticeInstrument> instrument(AccountId account, String instrumentId) {
        return book(account).instrument(instrumentId);
    }

    /** An instrument any practice account knows, so its name can be shown without a connection. */
    public synchronized Optional<Instrument> instrument(String instrumentId) {
        return books.values().stream().flatMap(book -> book.instrument(instrumentId).stream()).map(PracticeInstrument::instrument).findFirst();
    }

    /** The open positions of every account, with the stop and target their open sales stand for. */
    public synchronized List<PracticePosition> positions() {
        return accounts().stream().flatMap(account -> positions(account).stream()).toList();
    }

    public synchronized List<PracticePosition> positions(AccountId account) {
        return book(account).positions(pricing);
    }

    /** Pieces in the account, whether an open sale waits for them or not. */
    public synchronized BigDecimal held(AccountId account, String instrumentId) {
        return book(account).held(instrumentId);
    }

    /** Pieces no open sale is waiting for. */
    public synchronized BigDecimal free(AccountId account, String instrumentId) {
        return book(account).free(instrumentId, "").max(BigDecimal.ZERO);
    }

    private PracticeBook book(AccountId account) {
        PracticeBook book = books.get(account);
        if (book == null) throw new IllegalArgumentException("Dieses Übungskonto gibt es nicht.");
        return book;
    }

    // ── What the application reads ──────────────────────────────

    @Override public synchronized AccountPortfolio portfolio(AccountId account) {
        PracticeBook book = book(account);
        List<AccountPosition> positions = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (PracticeLedger.Holding holding : book.ledger().holdings().values()) {
            BigDecimal value = book.value(holding, pricing);
            BigDecimal units = holding.quantity().multiply(book.instrument(holding.instrumentId()).map(PracticeInstrument::factor).orElse(BigDecimal.ONE));
            positions.add(new AccountPosition(holding.instrumentId(), holding.quantity(), holding.cost().divide(units, MathContext.DECIMAL64), value));
            sum = sum.add(value);
        }
        return new AccountPortfolio(sum, "EUR", positions);
    }

    /** As at the bank: what a purchase can use, without the money open purchases hold. */
    @Override public synchronized List<AccountCash> cash(AccountId account) {
        return List.of(new AccountCash("EUR", available(account)));
    }

    @Override public synchronized List<BrokerOrder> orders(AccountId account) {
        return book(account).orders().stream().map(PracticeBroker::reported).toList();
    }

    @Override public Subscription subscribePortfolio(AccountId account, Consumer<AccountPortfolio> onValue, Consumer<Throwable> onError) {
        return register(portfolioReaders, new Reader<>(account, onValue));
    }

    @Override public Subscription subscribeCash(AccountId account, Consumer<List<AccountCash>> onValue, Consumer<Throwable> onError) {
        return register(cashReaders, new Reader<>(account, onValue));
    }

    @Override public Subscription subscribeOrders(AccountId account, Consumer<List<BrokerOrder>> onValue, Consumer<Throwable> onError) {
        return register(orderReaders, new Reader<>(account, onValue));
    }

    /** Executions, expired orders and dividends as they happen; not the direct answer to an order just sent. */
    public Subscription onEvent(Consumer<PracticeEvent> reader) {
        return register(eventReaders, reader);
    }

    /** Accounts were opened, renamed, started over or deleted. */
    public Subscription onAccounts(Runnable reader) {
        return register(accountReaders, reader);
    }

    /** The report of an account has new figures. */
    public Subscription onReport(Consumer<AccountId> reader) {
        return register(reportReaders, reader);
    }

    private static <T> Subscription register(List<T> readers, T reader) {
        readers.add(reader);
        return () -> readers.remove(reader);
    }

    /** One order as the depot windows know it from the bank. */
    static BrokerOrder reported(PracticeOrder order) {
        PracticeOrder.Terms terms = order.terms();
        OrderLifecycleStatus status = switch (order.state()) {
            case DORMANT -> OrderLifecycleStatus.UNTRIGGERED;
            case WORKING -> switch (terms.type()) {
                case MARKET, LIMIT -> OrderLifecycleStatus.ACTIVE;
                case STOP, TRAILING_STOP, OCO -> OrderLifecycleStatus.UNTRIGGERED;
                case STOP_LIMIT -> order.triggered() ? OrderLifecycleStatus.ACTIVE : OrderLifecycleStatus.UNTRIGGERED;
            };
            case FILLED -> OrderLifecycleStatus.FILLED;
            case CANCELLED -> OrderLifecycleStatus.CANCELED;
            case EXPIRED -> OrderLifecycleStatus.EXPIRED;
            case EXPIRED_IMMEDIATE -> OrderLifecycleStatus.EXPIRED_IMMEDIATE;
            case REJECTED -> OrderLifecycleStatus.REJECTED;
        };
        List<OrderExecution> executions = order.fills().stream()
                .map(fill -> new OrderExecution(fill.quantity(), fill.price(), fill.time(), ExecutionBookingStatus.BOOKED)).toList();
        BigDecimal executed = order.fills().stream().map(PracticeOrder.Fill::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new BrokerOrder(order.id(), terms.listing().instrumentId(), terms.listing().exchangeId(), terms.side(),
                typeName(terms.type()) + (order.state() == PracticeOrder.State.DORMANT ? " (Folgeorder)" : ""), terms.quantity(), terms.limit(),
                terms.type() == OrderDraft.Type.TRAILING_STOP ? order.trailingStop() : terms.stop(), validityName(terms), status,
                OrderActionState.NONE, executed, executions, order.created(), order.modified());
    }

    static String typeName(OrderDraft.Type type) {
        return switch (type) {
            case MARKET -> "Market";
            case LIMIT -> "Limit";
            case STOP -> "Stop";
            case STOP_LIMIT -> "Stop-Limit";
            case TRAILING_STOP -> "Trailing-Stop";
            case OCO -> "OCO";
        };
    }

    private static String validityName(PracticeOrder.Terms terms) {
        return switch (terms.validity()) {
            case GOOD_FOR_DAY -> "tagesgültig";
            case GOOD_TILL_DATE -> "bis " + PracticeText.DAY.format(terms.validUntil());
            case GOOD_TILL_CANCELLED -> "bis auf Widerruf";
            case END_OF_MONTH -> "Ultimo";
        };
    }

    // ── What the user orders ────────────────────────────────────

    @Override public synchronized Optional<BrokerOrder> order(AccountId account, String orderId) {
        return Optional.ofNullable(books.get(account)).flatMap(book -> book.order(orderId)).map(PracticeBroker::reported);
    }

    @Override public synchronized Optional<BrokerOrder> findByRequest(AccountId account, String requestId) {
        return Optional.ofNullable(books.get(account)).flatMap(book -> book.byRequest(requestId)).map(PracticeBroker::reported);
    }

    @Override public BrokerOrder place(AccountId account, String requestId, OrderDraft draft) {
        return place(account, requestId, draft, null, "");
    }

    /**
     * Place an order and say at once where its pieces are to be sold again.
     *
     * @param exit   stop and target of a purchase; they wait and become a sell order with the execution. {@code null} for none
     * @param origin where the idea came from, kept with the order and shown at the position; may be empty
     */
    public BrokerOrder place(AccountId account, String requestId, OrderDraft draft, PracticeExit exit, String origin) {
        PracticeMarket source = ready(account);
        Listing listing = draft.listing();
        Instrument instrument = instrumentFor(account, listing, source);
        PracticeInstrument known = PracticeInstrument.of(instrument, listing);
        readRate(source, known.currency(), clock.instant());
        QuoteSnapshot quote = quote(source, listing);
        BigDecimal market = priceOf(present(quote, draft.side()));
        PracticeOrder order;
        synchronized (this) {
            PracticeBook book = book(account);
            if (book.byRequest(requestId).isPresent()) throw new OrderRejectedException("Diese Order wurde schon gesendet.");
            order = book.place(requestId, draft, exit, origin, known, market, clock.instant(), pricing);
            price(book, listing, quote);
            save(book);
        }
        return settled(account, order, source);
    }

    @Override public BrokerOrder change(AccountId account, String requestId, String orderId, OrderChange change) {
        PracticeMarket source = ready(account);
        BigDecimal market = priceNow(account, orderId, source);
        PracticeOrder order;
        synchronized (this) {
            PracticeBook book = book(account);
            order = book.change(orderId, change, market, clock.instant(), pricing);
            save(book);
        }
        return settled(account, order, source);
    }

    /** Why a change would be refused now, in German; empty when it would be accepted. */
    public String refusal(AccountId account, String orderId, OrderChange change) {
        BigDecimal market = priceNow(account, orderId, ready(account));
        synchronized (this) {
            return book(account).refusal(copy -> copy.change(orderId, change, market, clock.instant(), pricing));
        }
    }

    /** What an execution of an order would cost or bring now, at the venue it waits at; {@code null} when that is not known. */
    private BigDecimal priceNow(AccountId account, String orderId, PracticeMarket source) {
        Optional<PracticeOrder> order;
        synchronized (this) {
            order = book(account).order(orderId);
        }
        return order.map(PracticeOrder::terms).map(terms -> priceOf(present(quote(source, terms.listing()), terms.side()))).orElse(null);
    }

    @Override public BrokerOrder cancel(AccountId account, String requestId, String orderId) {
        ready(account);
        PracticeOrder order;
        synchronized (this) {
            order = book(account).cancel(orderId, clock.instant());
            save(book(account));
        }
        publish(Set.of(account), List.of());
        execute(this::evaluate);
        return reported(order);
    }

    /** What an order would cost now, by the rule that books it. */
    CostEstimate estimate(AccountId account, OrderDraft draft) {
        PracticeCheck check = check(account, draft);
        PracticeCheck.Costs costs = check.costs().orElseThrow(() -> new IllegalStateException(check.missing()));
        return new CostEstimate(draft, Optional.of(costs.value()), "EUR", "EUR",
                Optional.of(new CostEstimate.PriceBasis(costs.price(), costs.currency(), costs.basis())),
                List.of(new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, costs.assumed() ? "Ordergebühr (angenommen)" : "Ordergebühr laut Preisliste",
                        costs.fee(), "EUR")), clock.instant());
    }

    /**
     * What the order ticket says about an order before it is sent: free money, free pieces and the costs.
     * May ask the market for an exchange rate, so it is not for the UI thread.
     */
    public PracticeCheck check(AccountId account, OrderDraft draft) {
        return check(account, draft, null);
    }

    /** @param exit where the pieces of a purchase are to be sold again; {@code null} for none */
    public PracticeCheck check(AccountId account, OrderDraft draft, PracticeExit exit) {
        PracticeMarket source = ready(account);
        Listing listing = draft.listing();
        PracticeInstrument instrument = PracticeInstrument.of(instrumentFor(account, listing, source), listing);
        readRate(source, instrument.currency(), clock.instant());
        QuoteSnapshot quote = quote(source, listing);
        Expected expected = expected(quote, draft);
        Expected now = present(quote, draft.side());
        synchronized (this) {
            PracticeBook book = book(account);
            String refusal = book.refusal(copy -> copy.place("", draft, exit, "", instrument, priceOf(now), clock.instant(), pricing));
            BigDecimal available = book.available(pricing);
            BigDecimal held = book.held(listing.instrumentId());
            BigDecimal free = book.free(listing.instrumentId(), "").max(BigDecimal.ZERO);
            List<PracticeCheck.Replaced> replaced = book.givingUp(PracticeOrder.Terms.of(draft));
            if (expected == null) return new PracticeCheck(available, held, free, Optional.empty(), "Ohne Kurs lassen sich die Kosten nicht berechnen.", replaced,
                    refusal, OrderOutlook.UNKNOWN);
            Optional<PracticeCheck.Costs> costs = book.most(PracticeOrder.Terms.of(draft), instrument, expected.price(), priceOf(now), clock.instant(), pricing)
                    .map(charge -> new PracticeCheck.Costs(charge.value(), charge.fee(), charge.assumed(), expected.price(), instrument.currency(),
                            expected.basis()));
            return new PracticeCheck(available, held, free, costs, costs.isPresent() ? "" : "Der Wechselkurs für " + instrument.currency() + " fehlt noch.",
                    replaced, refusal, book.outlook(draft, exit, instrument, priceOf(now), clock.instant(), pricing));
        }
    }

    /**
     * Whole pieces of an order that an amount in euros pays for, the fee included; empty without a price or an
     * exchange rate. May ask the market for the rate, so it is not for the UI thread.
     *
     * @param order the order as it stands, over any number of pieces
     */
    public Optional<BigDecimal> affordable(AccountId account, OrderDraft order, BigDecimal amount) {
        PracticeMarket source = ready(account);
        Listing listing = order.listing();
        PracticeInstrument instrument = PracticeInstrument.of(instrumentFor(account, listing, source), listing);
        readRate(source, instrument.currency(), clock.instant());
        QuoteSnapshot quote = quote(source, listing);
        Expected expected = expected(quote, order);
        if (expected == null) return Optional.empty();
        synchronized (this) {
            return book(account).affordable(PracticeOrder.Terms.of(order), instrument, expected.price(), priceOf(present(quote, order.side())), amount,
                    clock.instant(), pricing);
        }
    }

    /**
     * How many pieces of a purchase suit the user: sold at the stop they lose no more than one trade may lose, they tie up no
     * more than one trade may tie up, and the free money is enough for them. Asks the market, so it is not for the UI thread.
     *
     * @param purchase the order as it stands, over any number of pieces
     * @return empty without a price or an exchange rate
     * @throws OrderRejectedException when the stop does not lie below the price of the purchase
     */
    public Optional<PracticeSize> suiting(AccountId account, OrderDraft purchase, BigDecimal stop, TraderProfile limits) {
        PracticeMarket source = ready(account);
        Listing listing = purchase.listing();
        PracticeInstrument instrument = PracticeInstrument.of(instrumentFor(account, listing, source), listing);
        readRate(source, instrument.currency(), clock.instant());
        QuoteSnapshot quote = quote(source, listing);
        BigDecimal market = priceOf(present(quote, purchase.side())), price = priceOf(expected(quote, purchase));
        PracticeOrder.Terms terms = PracticeOrder.Terms.of(purchase);
        new PracticeExit(stop, null).around(terms, market);
        if (price == null) return Optional.empty();
        synchronized (this) {
            return book(account).suiting(terms, instrument, price, terms.conditions().entry(market), market, stop, limits.lossPerTrade().amount(),
                    limits.stakePerTrade().amount(), clock.instant(), pricing);
        }
    }

    /** What a piece costs to buy, or brings at a sale, now; empty without a price. Asks the market, so it is not for the UI thread. */
    public Optional<BigDecimal> priceNow(Listing listing, OrderDraft.Side side) {
        PracticeMarket source = market;
        Expected now = source == null ? null : present(quote(source, listing), side);
        return now == null ? Optional.empty() : Optional.of(now.price());
    }

    /** That an order at this venue has to wait for its opening and until when, in German; empty while it is open. */
    public String closed(Listing listing) {
        PracticeMarket source = market;
        return source == null ? "" : OrderWatch.closed(source.calendar(listing.exchangeId()), clock.instant());
    }

    /** Money a new purchase can use: the cash without what open purchases will need. */
    public synchronized BigDecimal available(AccountId account) {
        return book(account).available(pricing);
    }

    private record Expected(BigDecimal price, String basis) {
    }

    /**
     * The price an order reckons with, and what it is called; {@code null} when none is known. For a purchase it is the
     * one its money is set aside for, so what is shown as its costs is what the account has to have.
     */
    private static Expected expected(QuoteSnapshot quote, OrderDraft order) {
        Expected now = present(quote, order.side());
        OrderDraft.Type type = order.type();
        if (type == OrderDraft.Type.MARKET) return now;
        if (order.side() == OrderDraft.Side.BUY) {
            BigDecimal price = OrderConditions.of(order).purchasePrice(priceOf(now));
            return price == null ? null : new Expected(price, type == OrderDraft.Type.LIMIT || type == OrderDraft.Type.STOP_LIMIT ? "Limit" : "Stopp");
        }
        return type.requiresLimit() ? new Expected(order.limit(), "Limit") : type.requiresStop() ? new Expected(order.stop(), "Stopp") : now;
    }

    /** What the market pays or asks now; {@code null} when that is not known. */
    private static Expected present(QuoteSnapshot quote, OrderDraft.Side side) {
        boolean buy = side == OrderDraft.Side.BUY;
        return (buy ? quote.ask() : quote.bid()).known().filter(value -> value.signum() > 0)
                .map(value -> new Expected(value, buy ? "Briefkurs" : "Geldkurs"))
                .or(() -> quote.last().known().filter(value -> value.signum() > 0).map(value -> new Expected(value, "letzter Kurs"))).orElse(null);
    }

    private static BigDecimal priceOf(Expected expected) {
        return expected == null ? null : expected.price();
    }

    void later(Runnable task) {
        execute(task);
    }

    /** The first check of every order: a depot of the bank has no business here. */
    private PracticeMarket ready(AccountId account) {
        if (!PracticeAccounts.isPractice(account)) throw new OrderRejectedException("Diese Order gehört nicht zu einem Übungskonto.");
        synchronized (this) {
            if (!books.containsKey(account)) throw new OrderRejectedException("Dieses Übungskonto gibt es nicht mehr.");
        }
        PracticeMarket source = market;
        if (source == null) throw new OrderRejectedException("Die Kurse werden noch geladen. Bitte gleich noch einmal senden.");
        return source;
    }

    /** Look at the market once before answering, so an order that can be executed now already is. */
    private BrokerOrder settled(AccountId account, PracticeOrder order, PracticeMarket source) {
        publish(Set.of(account), process(account, order.id(), source, true));
        execute(this::evaluate);
        return order(account, order.id()).orElseThrow();
    }

    private Instrument instrumentFor(AccountId account, Listing listing, PracticeMarket source) {
        synchronized (this) {
            Optional<PracticeInstrument> known = book(account).instrument(listing.instrumentId());
            if (known.isPresent()) return known.get().instrument();
        }
        try {
            Optional<Instrument> found = source.instrument(listing.instrumentId());
            if (found.isPresent()) return found.get();
        } catch (RuntimeException unreachable) {
            // Without its master data the instrument is known by its id only; the order works all the same.
        }
        return new Instrument(listing.instrumentId(), listing.instrumentId(), listing.venue(), listing.currency(), "", "",
                listing.priceFactor(), List.of(listing.exchangeId()));
    }

    // ── The market ──────────────────────────────────────────────

    /** Everything that has to be looked after regularly. Package-private for tests, which have no thread. */
    void tick() {
        if (closed || market == null) return;
        try {
            evaluate();
            List<PracticeEvent> events = new ArrayList<>();
            Set<AccountId> changed = upkeep.run(market, clock.instant(), events);
            if (!changed.isEmpty() || !events.isEmpty()) publish(changed, events);
            saveLater();
        } catch (RuntimeException unexpected) {
            // The next turn tries again; the books are consistent because every step is applied as a whole.
            warn("Practice account upkeep failed.", unexpected);
        }
    }

    static void warn(String message, Throwable cause) {
        System.getLogger(PracticeBroker.class.getName()).log(System.Logger.Level.WARNING, message, cause);
    }

    private void onQuote(String listingId) {
        // Only noted here: the stream must not wait, and many quotes at once need only one look at the orders.
        quoted.add(listingId);
        arrived.set(true);
    }

    private void pulse() {
        Instant now = clock.instant();
        if (arrived.getAndSet(false) || Duration.between(looked, now).abs().compareTo(IDLE) >= 0) {
            looked = now;
            tick();
        }
    }

    private void evaluate() {
        PracticeMarket source = market;
        if (source == null || closed) return;
        follow(source);
        Set<AccountId> changed = new LinkedHashSet<>();
        List<PracticeEvent> events = new ArrayList<>();
        for (AccountId account : accounts()) {
            List<PracticeInstrument> watched;
            List<PracticeOrder> working;
            synchronized (this) {
                PracticeBook book = books.get(account);
                if (book == null) continue;
                watched = book.watched();
                working = book.workingOrders();
            }
            for (PracticeInstrument instrument : watched) {
                readRate(source, instrument.currency(), clock.instant());
                if (!quoted.contains(instrument.listing().id().value())) continue;
                QuoteSnapshot quote = quote(source, instrument.listing());
                synchronized (this) {
                    PracticeBook book = books.get(account);
                    if (book != null && price(book, instrument.listing(), quote)) changed.add(account);
                }
            }
            for (PracticeOrder order : working) {
                try {
                    events.addAll(process(account, order.id(), source, false));
                } catch (RuntimeException unexpected) {
                    warn("An order could not be looked at.", unexpected);
                }
                if (with(account, book -> book.order(order.id()).orElse(null)).filter(after -> looksTheSame(order, after)).isEmpty()) changed.add(account);
            }
        }
        publish(changed, events);
    }

    /** Whether a reader of the order list would see no difference. */
    private static boolean looksTheSame(PracticeOrder before, PracticeOrder after) {
        return before.state() == after.state() && before.triggered() == after.triggered() && before.fills().equals(after.fills())
                && before.waitingFor().equals(after.waitingFor()) && Objects.equals(before.trailingStop(), after.trailingStop())
                && before.terms().equals(after.terms());
    }

    /** Follow exactly the listings some account needs a price of. */
    private void follow(PracticeMarket source) {
        Map<String, Listing> wanted = new LinkedHashMap<>();
        synchronized (this) {
            for (PracticeBook book : books.values()) {
                book.watched().forEach(entry -> wanted.put(entry.listing().id().value(), entry.listing()));
                book.workingOrders().forEach(order -> wanted.put(order.terms().listing().id().value(), order.terms().listing()));
            }
        }
        upkeep.underlyings().forEach(listing -> wanted.put(listing.id().value(), listing));
        synchronized (followed) {
            if (closed) return;
            followed.entrySet().removeIf(entry -> {
                if (wanted.containsKey(entry.getKey())) return false;
                entry.getValue().close();
                quoted.remove(entry.getKey());
                return true;
            });
        }
        for (Listing listing : wanted.values()) {
            String key = listing.id().value();
            synchronized (followed) {
                if (followed.containsKey(key)) continue;
            }
            try {
                Subscription subscription = source.follow(listing, quote -> onQuote(key));
                synchronized (followed) {
                    Subscription earlier = closed ? subscription : followed.put(key, subscription);
                    if (earlier != null) earlier.close();
                }
            } catch (RuntimeException unreachable) {
                // Tried again with the next turn.
            }
        }
    }

    /** Whether a stream has delivered this listing, so reading it does not start a request of its own. */
    boolean quoted(Listing listing) {
        return quoted.contains(listing.id().value());
    }

    static QuoteSnapshot quote(PracticeMarket source, Listing listing) {
        try {
            return source.quote(listing);
        } catch (RuntimeException unreachable) {
            return QuoteSnapshot.unavailable(listing, "Kein Kurs.");
        }
    }

    /** Units of a currency per euro at a moment, also of a currency no position is quoted in. For the worker only. */
    Optional<BigDecimal> rate(PracticeMarket source, String currency, Instant at) {
        readRate(source, currency, clock.instant());
        return pricing.perEuro(currency, at);
    }

    private void readRate(PracticeMarket source, String currency, Instant now) {
        if (currency.equals("EUR")) return;
        synchronized (rateDue) {
            if (rateDue.getOrDefault(currency, Instant.MIN).isAfter(now)) return;
            rateDue.put(currency, now.plus(RATE_RETRY));
        }
        try {
            source.perEuro(currency).filter(rate -> rate.signum() > 0).ifPresent(rate -> {
                rates.put(currency, rate);
                synchronized (rateDue) {
                    rateDue.put(currency, now.plus(RETRY));
                }
            });
        } catch (RuntimeException unreachable) {
            // The last known rate stays, and is asked for again soon.
        }
    }

    /** Remember the newest price of a listing; returns whether it changed the value of a position. */
    private boolean price(PracticeBook book, Listing listing, QuoteSnapshot quote) {
        PracticeInstrument instrument = book.instrument(listing.instrumentId()).orElse(null);
        if (instrument == null || !instrument.listing().id().equals(listing.id())) return false;
        PracticeInstrument.Price before = instrument.price();
        BigDecimal last = quote.last().known().filter(value -> value.signum() > 0).orElse(null);
        BigDecimal bid = quote.bid().known().filter(value -> value.signum() > 0).orElse(null);
        Instant time = quote.bid().asOf();
        if (bid == null) {
            if (last == null || before != null && before.time() != null && quote.last().asOf() != null && !quote.last().asOf().isAfter(before.time())) return false;
            bid = last;
            time = quote.last().asOf();
        }
        BigDecimal perEuro = instrument.currency().equals("EUR") ? BigDecimal.ONE : rates.get(instrument.currency());
        PracticeInstrument.Price now = new PracticeInstrument.Price(bid, last, time == null ? clock.instant() : time, perEuro);
        if (now.equals(before)) return false;
        book.put(instrument.priced(now));
        unsaved.add(book.id());
        return true;
    }

    /**
     * Look at one order: catch up on the time nobody watched, then judge the running quote.
     *
     * @param direct whether the user has just sent it; the history is not asked for then
     */
    private List<PracticeEvent> process(AccountId account, String orderId, PracticeMarket source, boolean direct) {
        List<PracticeEvent> events = new ArrayList<>();
        PracticeOrder order = working(account, orderId);
        if (order == null) return events;
        TradingCalendar calendar = source.calendar(order.terms().listing().exchangeId());
        Instant now = clock.instant();
        if (!direct && unwatched(order.checkedUntil(), end(order, now), calendar)) {
            if (!catchUp(account, order, source, calendar, now, events)) return events;
            order = working(account, orderId);
            if (order == null) return events;
        }
        if (order.expiresAt() != null && !now.isBefore(order.expiresAt())) {
            apply(account, order, book -> events.addAll(book.expire(currentOf(book, orderId), PracticeOrder.State.EXPIRED, currentOf(book, orderId).expiresAt(), "")), true);
            return events;
        }
        Listing listing = order.terms().listing();
        QuoteSnapshot quote = direct || quoted(listing) ? quote(source, listing) : null;
        OrderWatch.Verdict verdict = OrderWatch.judge(order, quote, calendar, now);
        apply(account, order, book -> events.addAll(conclude(book, currentOf(book, orderId), verdict, now)), verdict.filled());
        return events;
    }

    private static PracticeOrder currentOf(PracticeBook book, String orderId) {
        return book.order(orderId).orElseThrow();
    }

    private synchronized PracticeOrder working(AccountId account, String orderId) {
        PracticeBook book = books.get(account);
        return book == null ? null : book.order(orderId).filter(PracticeOrder::working).orElse(null);
    }

    private static Instant end(PracticeOrder order, Instant now) {
        return order.expiresAt() != null && order.expiresAt().isBefore(now) ? order.expiresAt() : now;
    }

    static boolean unwatched(Instant from, Instant to, TradingCalendar calendar) {
        return Duration.between(from, to).compareTo(UNWATCHED) > 0 && OrderWatch.openBetween(calendar, from, to);
    }

    /** Change the books, unless the order was changed, cancelled or executed since it was looked at. */
    private void apply(AccountId account, PracticeOrder seen, Consumer<PracticeBook> step, boolean saveNow) {
        synchronized (this) {
            PracticeBook book = books.get(account);
            if (book == null || !book.order(seen.id()).filter(seen::equals).isPresent()) return;
            step.accept(book);
            if (saveNow) save(book); else unsaved.add(account);
        }
    }

    private List<PracticeEvent> conclude(PracticeBook book, PracticeOrder order, OrderWatch.Verdict verdict, Instant now) {
        PracticeOrder looked = order.with(verdict.conditions()).waitingFor(verdict.waitingFor());
        if (verdict.watched()) looked = looked.checkedUntil(now);
        OrderDraft.Restriction restriction = order.terms().restriction();
        BigDecimal ordered = order.terms().quantity();
        if (!verdict.filled()) {
            boolean missed = verdict.watched() && verdict.waitingFor().isEmpty();
            if (restriction != OrderDraft.Restriction.NONE && (missed || Duration.between(order.since(), now).compareTo(IMMEDIATE) > 0)) {
                return book.expire(looked, PracticeOrder.State.EXPIRED_IMMEDIATE, now,
                        missed ? "Zu diesem Preis war sofort kein Geschäft möglich." : verdict.waitingFor());
            }
            book.put(looked);
            return List.of();
        }
        BigDecimal offered = verdict.offered();
        boolean scarce = offered != null && offered.compareTo(ordered) < 0;
        if (scarce && restriction == OrderDraft.Restriction.FILL_OR_KILL) {
            return book.expire(looked, PracticeOrder.State.EXPIRED_IMMEDIATE, now, "Zu diesem Preis wurden nur " + PracticeText.pieces(offered) + " angeboten.");
        }
        BigDecimal quantity = scarce && restriction == OrderDraft.Restriction.IMMEDIATE_OR_CANCEL ? offered : ordered;
        String note = verdict.note();
        if (scarce && restriction == OrderDraft.Restriction.NONE) {
            note = (note.isEmpty() ? "" : note + " ") + "Zu diesem Preis wurden nur " + PracticeText.pieces(offered)
                    + " angeboten. Im Ernstfall wäre der Rest womöglich schlechter ausgeführt worden.";
        }
        return book.execute(looked, quantity, verdict.price(), verdict.time(), false, note, pricing);
    }

    /**
     * Go through the candles of the time nobody watched this order.
     *
     * @return whether the running quote may be judged now
     */
    private boolean catchUp(AccountId account, PracticeOrder order, PracticeMarket source, TradingCalendar calendar, Instant now, List<PracticeEvent> events) {
        String key = order.id();
        if (retryAt.getOrDefault(key, Instant.EPOCH).isAfter(now)) return false;
        Optional<PracticeMarket.Candles> history;
        try {
            history = source.candles(order.terms().listing(), order.checkedUntil(), now);
        } catch (RuntimeException unreachable) {
            history = Optional.empty();
        }
        if (history.isEmpty()) {
            Listing listing = order.terms().listing();
            boolean quotesArrive = quoted(listing) && quote(source, listing).last().fresh().isPresent();
            if (quotesArrive && attempts.merge(key, 1, Integer::sum) >= HISTORY_ATTEMPTS) {
                attempts.remove(key);
                apply(account, order, book -> book.put(order.checkedUntil(end(order, now))), false);
                return true;
            }
            retryAt.put(key, now.plus(RETRY));
            apply(account, order, book -> book.put(order.waitingFor("Wird nachgeholt, sobald die Kurse seit "
                    + PracticeText.moment(order.checkedUntil(), now, calendar.zone()) + " da sind.")), false);
            return false;
        }
        attempts.remove(key);
        retryAt.remove(key);
        PracticeMarket.Candles candles = history.get();
        OrderWatch.Verdict verdict = OrderWatch.replay(order, candles.candles(), candles.length(), calendar);
        Instant reached = candles.candles().stream().filter(candle -> !candle.time().isBefore(order.checkedUntil()))
                .reduce((first, second) -> second).map(candle -> candle.time().plus(candles.length())).orElse(now);
        Instant checked = reached.isAfter(now) || !reached.isAfter(order.checkedUntil()) ? now : reached;
        apply(account, order, book -> {
            PracticeOrder looked = order.with(verdict.conditions()).waitingFor("").checkedUntil(checked);
            if (verdict.filled()) {
                events.addAll(book.execute(looked, looked.terms().quantity(), verdict.price(), verdict.time(), true, verdict.note(), pricing));
            } else {
                book.put(looked);
            }
        }, verdict.filled());
        PracticeOrder after = working(account, order.id());
        if (verdict.filled() && after != null) {
            // Only its exchange rate is missing; it is found again once that is there.
            retryAt.put(key, now.plus(RETRY));
            return false;
        }
        // A long time comes in coarse candles first; its end is looked at again in finer ones with the next turn.
        return after == null || !unwatched(after.checkedUntil(), end(after, now), calendar) || catchUp(account, after, source, calendar, now, events);
    }

    // ── For the upkeep of products, dividends and days ──────────

    PracticeBook.Pricing pricing() {
        return pricing;
    }

    /** Read or change one account's books under the lock; returns nothing when the account is gone. */
    <T> Optional<T> with(AccountId account, java.util.function.Function<PracticeBook, T> step) {
        synchronized (this) {
            PracticeBook book = books.get(account);
            return book == null ? Optional.empty() : Optional.ofNullable(step.apply(book));
        }
    }

    void changed(AccountId account, boolean now) {
        synchronized (this) {
            PracticeBook book = books.get(account);
            if (book == null) return;
            if (now) save(book); else unsaved.add(account);
        }
    }

    LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), clock.getZone());
    }

    ZoneId zone() {
        return clock.getZone();
    }

    // ── Telling the application ─────────────────────────────────

    /** Never called with the lock held: a reader may ask back at once. */
    private void publish(Set<AccountId> changed, List<PracticeEvent> events) {
        for (AccountId account : changed) {
            if (!accounts().contains(account)) continue;
            tell(orderReaders, account, this::orders);
            tell(portfolioReaders, account, this::portfolio);
            tell(cashReaders, account, this::cash);
            for (Consumer<AccountId> reader : reportReaders) quietly(() -> reader.accept(account));
        }
        for (PracticeEvent event : events) {
            for (Consumer<PracticeEvent> reader : eventReaders) quietly(() -> reader.accept(event));
        }
    }

    private static <T> void tell(List<Reader<T>> readers, AccountId account, java.util.function.Function<AccountId, T> value) {
        if (readers.stream().noneMatch(reader -> reader.account().equals(account))) return;
        T current = value.apply(account);
        for (Reader<T> reader : readers) {
            if (reader.account().equals(account)) quietly(() -> reader.onValue().accept(current));
        }
    }

    private static void quietly(Runnable delivery) {
        try {
            delivery.run();
        } catch (RuntimeException failing) {
            // One failing reader must not stop the others.
        }
    }

    // ── Keeping ─────────────────────────────────────────────────

    /** Call with the lock held. */
    private void save(PracticeBook book) {
        try {
            store.save(book.snapshot());
            unsaved.remove(book.id());
        } catch (RuntimeException unwritable) {
            // Tried again with the next turn; the account works on in memory.
            unsaved.add(book.id());
            warn("Practice account could not be saved.", unwritable);
        }
    }

    private void saveLater() {
        Instant now = clock.instant();
        synchronized (this) {
            if (unsaved.isEmpty() || Duration.between(saved, now).abs().compareTo(SAVE_INTERVAL) < 0) return;
            saved = now;
            for (AccountId account : List.copyOf(unsaved)) {
                PracticeBook book = books.get(account);
                if (book == null) unsaved.remove(account); else save(book);
            }
        }
    }

    /** How the user wants to practise. */
    public PracticeSettings settings() {
        return settings;
    }

    public void settings(PracticeSettings chosen) {
        if (chosen.equals(settings)) return;
        settings = chosen;
        try {
            store.save(chosen);
        } catch (RuntimeException unwritable) {
            // The choice holds until the end of the program at least.
            warn("The practice settings could not be saved.", unwritable);
        }
    }

    /** The time the accounts go by; the demo's clock can stand still. */
    public Instant now() {
        return clock.instant();
    }

    /** Stop watching and write everything down. */
    @Override public void close() {
        closed = true;
        List<Subscription> streams;
        synchronized (followed) {
            streams = List.copyOf(followed.values());
            followed.clear();
        }
        streams.forEach(subscription -> quietly(subscription::close));
        synchronized (this) {
            for (AccountId account : List.copyOf(unsaved)) {
                if (books.containsKey(account)) save(books.get(account));
            }
        }
        stopWorker.run();
    }
}
