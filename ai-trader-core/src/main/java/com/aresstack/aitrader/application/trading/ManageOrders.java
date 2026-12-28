package com.aresstack.aitrader.application.trading;

import com.aresstack.aitrader.application.ReviewOrderDraft;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.application.port.OrderTradingPort.BankApprovalRequiredException;
import com.aresstack.aitrader.application.port.OrderTradingPort.ConfirmationRequiredException;
import com.aresstack.aitrader.application.port.OrderTradingPort.OrderRejectedException;
import com.aresstack.aitrader.application.port.OrderTradingPort.OrderTimeoutException;
import com.aresstack.aitrader.application.trading.OrderSubmission.Outcome;
import com.aresstack.aitrader.application.trading.OrderSubmission.Reason;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Place, change, cancel and repeat orders in two explicit steps: preview, then confirm.
 *
 * <p>Rules that hold for every binding operation:
 * <ul>
 *   <li>Nothing is sent while the {@link TradingGate} is locked, which is the default.</li>
 *   <li>Only a confirmed, unexpired preview is sent, and each preview at most once. Confirming it
 *       again returns the first result.</li>
 *   <li>Changes and cancellations re-read the order before sending and are refused when its state
 *       or executed quantity differ from the preview, or when another request on it is open.</li>
 *   <li>A timeout is never answered with a second send. The use case looks the request up
 *       read-only; if it stays unclear, a repetition is blocked until {@link #reconcile} finds it
 *       or the user states that it was not executed.</li>
 *   <li>The class never sends on its own: there is no scheduler and no automatic retry.</li>
 * </ul>
 */
public final class ManageOrders {
    static final Duration PREVIEW_VALIDITY = Duration.ofSeconds(60);
    static final Duration DOUBLE_ENTRY_WINDOW = Duration.ofSeconds(30);
    private static final Set<OrderLifecycleStatus> MODIFIABLE = EnumSet.of(
            OrderLifecycleStatus.ACTIVE, OrderLifecycleStatus.UNTRIGGERED, OrderLifecycleStatus.ACCEPTED);

    private final OrderTradingPort broker;
    private final TradingGate gate;
    private final Clock clock;
    private final Supplier<String> requestIds;
    private final ReviewOrderDraft reviewer = new ReviewOrderDraft();
    private final Map<String, OrderSubmission> submissions = new LinkedHashMap<>();
    private final Map<String, OrderPreview> inFlight = new LinkedHashMap<>();
    private final Map<String, Instant> sentAt = new LinkedHashMap<>();
    private final List<Consumer<OrderSubmission>> listeners = new CopyOnWriteArrayList<>();

    public ManageOrders(OrderTradingPort broker, TradingGate gate, Clock clock) {
        this(broker, gate, clock, () -> UUID.randomUUID().toString());
    }

    ManageOrders(OrderTradingPort broker, TradingGate gate, Clock clock, Supplier<String> requestIds) {
        this.broker = Objects.requireNonNull(broker, "broker");
        this.gate = Objects.requireNonNull(gate, "gate");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.requestIds = Objects.requireNonNull(requestIds, "requestIds");
    }

    // ---------------------------------------------------------------- previews (no broker writes)

    public OrderPreview previewPlace(AccountId account, OrderDraft draft, MarketDataSnapshot quote,
                                     List<AccountCash> cash) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(draft, "draft");
        Instant now = clock.instant();
        ReviewOrderDraft.Review review = reviewer.review(draft, quote, cash, LocalDate.ofInstant(now, clock.getZone()));
        List<OrderPreview.Notice> notices = new ArrayList<>();
        if (recentlySentIdentical(account, draft, now)) notices.add(OrderPreview.Notice.IDENTICAL_ORDER_RECENTLY_SENT);
        return new OrderPreview(requestIds.get(), OrderOperation.PLACE, account, Optional.of(draft),
                Optional.of(review), Optional.empty(), Optional.empty(), BigDecimal.ZERO, notices,
                now, now.plus(PREVIEW_VALIDITY));
    }

    /** Prepare a new order from an earlier one; refused while the earlier outcome is unclear. */
    public OrderPreview previewRepeat(OrderSubmission previous, MarketDataSnapshot quote, List<AccountCash> cash) {
        Objects.requireNonNull(previous, "previous");
        OrderDraft draft = previous.preview().draft()
                .orElseThrow(() -> new IllegalArgumentException("Only placed orders can be repeated."));
        OrderSubmission latest = submission(previous.requestId()).orElse(previous);
        if (latest.unresolved()) {
            throw new IllegalStateException("Der Ausgang der früheren Order ist noch offen. Erst abgleichen, dann wiederholen.");
        }
        return previewPlace(previous.preview().account(), draft, quote, cash);
    }

    public OrderPreview previewChange(AccountId account, String orderId, OrderChange change) {
        Objects.requireNonNull(change, "change");
        BrokerOrder order = modifiableOrder(account, orderId);
        BigDecimal executed = executedQuantity(order);
        if (change.quantity() != null && change.quantity().compareTo(executed) <= 0) {
            throw new IllegalArgumentException("Die neue Stückzahl muss über der bereits ausgeführten Menge liegen.");
        }
        return orderPreview(OrderOperation.CHANGE, account, order, change);
    }

    public OrderPreview previewCancel(AccountId account, String orderId) {
        return orderPreview(OrderOperation.CANCEL, account, modifiableOrder(account, orderId), null);
    }

    private OrderPreview orderPreview(OrderOperation operation, AccountId account, BrokerOrder order, OrderChange change) {
        Instant now = clock.instant();
        BigDecimal executed = executedQuantity(order);
        List<OrderPreview.Notice> notices = executed.signum() > 0
                ? List.of(OrderPreview.Notice.PARTIALLY_EXECUTED) : List.of();
        return new OrderPreview(requestIds.get(), operation, account, Optional.empty(), Optional.empty(),
                Optional.of(order), Optional.ofNullable(change), executed, notices, now, now.plus(PREVIEW_VALIDITY));
    }

    private BrokerOrder modifiableOrder(AccountId account, String orderId) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(orderId, "orderId");
        BrokerOrder order = broker.order(account, orderId)
                .orElseThrow(() -> new IllegalStateException("Order nicht gefunden."));
        if (!MODIFIABLE.contains(order.status())) {
            throw new IllegalStateException("Order ist nicht mehr änderbar: " + order.status());
        }
        if (order.actionState() != OrderActionState.NONE || orderBusyLocally(orderId)) {
            throw new IllegalStateException("Für diese Order läuft bereits eine Anfrage.");
        }
        return order;
    }

    // ---------------------------------------------------------------- binding step

    /**
     * Send the previewed operation after the user confirmed it.
     *
     * <p>Call this only in direct response to a user's confirmation of exactly this preview.
     */
    public OrderSubmission confirm(OrderPreview preview) {
        Objects.requireNonNull(preview, "preview");
        Optional<OrderSubmission> refused = reserve(preview);
        if (refused.isPresent()) return refused.get();
        OrderSubmission result;
        try {
            result = checkCurrentOrder(preview).orElseGet(() -> send(preview));
        } catch (RuntimeException unexpected) {
            result = new OrderSubmission(preview, Outcome.UNKNOWN, Optional.empty(), Reason.TIMEOUT,
                    "Unerwarteter Fehler beim Senden; Ausführung ungeklärt: " + unexpected.getMessage());
        }
        return record(result);
    }

    /** Check and mark the preview as in flight; returns a result when it must not be sent. */
    private synchronized Optional<OrderSubmission> reserve(OrderPreview preview) {
        OrderSubmission earlier = submissions.get(preview.requestId());
        if (earlier != null) return Optional.of(earlier);
        if (inFlight.containsKey(preview.requestId())) {
            return Optional.of(refusal(preview, Reason.ALREADY_SUBMITTED, "Diese Order wird bereits übermittelt."));
        }
        if (!gate.enabled()) {
            return Optional.of(refusal(preview, Reason.READ_ONLY, "Handel ist gesperrt (nur lesen)."));
        }
        if (preview.expired(clock.instant())) {
            return Optional.of(refusal(preview, Reason.PREVIEW_EXPIRED, "Die Vorschau ist abgelaufen. Bitte neu prüfen."));
        }
        if (preview.operation() == OrderOperation.PLACE && unresolvedIdentical(preview)) {
            return Optional.of(refusal(preview, Reason.PREVIOUS_OUTCOME_UNCLEAR,
                    "Eine gleiche Order ist noch ungeklärt. Erst abgleichen."));
        }
        if (preview.orderId().filter(this::orderBusyLocally).isPresent()) {
            return Optional.of(refusal(preview, Reason.ORDER_BUSY, "Für diese Order läuft bereits eine Anfrage."));
        }
        inFlight.put(preview.requestId(), preview);
        sentAt.put(preview.requestId(), clock.instant());
        return Optional.empty();
    }

    /** Re-read the order of a change or cancellation and compare it with the preview. */
    private Optional<OrderSubmission> checkCurrentOrder(OrderPreview preview) {
        if (preview.operation() == OrderOperation.PLACE) return Optional.empty();
        BrokerOrder previewed = preview.currentOrder().orElseThrow();
        Optional<BrokerOrder> current = broker.order(preview.account(), previewed.id());
        if (current.isEmpty()) {
            return Optional.of(refusal(preview, Reason.ORDER_NOT_FOUND, "Order nicht mehr vorhanden."));
        }
        BrokerOrder order = current.get();
        if (!MODIFIABLE.contains(order.status())) {
            return Optional.of(new OrderSubmission(preview, Outcome.REJECTED, current, Reason.ORDER_NOT_MODIFIABLE,
                    "Order ist inzwischen " + order.status() + "."));
        }
        if (order.actionState() != OrderActionState.NONE) {
            return Optional.of(new OrderSubmission(preview, Outcome.REJECTED, current, Reason.ORDER_BUSY,
                    "Für diese Order läuft bereits eine Anfrage."));
        }
        BigDecimal executed = executedQuantity(order);
        if (order.status() != previewed.status() || executed.compareTo(preview.executedQuantity()) != 0) {
            return Optional.of(new OrderSubmission(preview, Outcome.REJECTED, current, Reason.ORDER_CHANGED_SINCE_PREVIEW,
                    "Order hat sich seit der Vorschau geändert. Bitte neu prüfen."));
        }
        Optional<BigDecimal> quantity = preview.change().map(OrderChange::quantity);
        if (quantity.isPresent() && quantity.get().compareTo(executed) <= 0) {
            return Optional.of(new OrderSubmission(preview, Outcome.REJECTED, current, Reason.QUANTITY_BELOW_EXECUTED,
                    "Neue Stückzahl liegt nicht über der ausgeführten Menge."));
        }
        return Optional.empty();
    }

    private OrderSubmission send(OrderPreview preview) {
        try {
            BrokerOrder answer = switch (preview.operation()) {
                case PLACE -> broker.place(preview.account(), preview.requestId(), preview.draft().orElseThrow());
                case CHANGE -> broker.change(preview.account(), preview.requestId(), preview.orderId().orElseThrow(),
                        preview.change().orElseThrow());
                case CANCEL -> broker.cancel(preview.account(), preview.requestId(), preview.orderId().orElseThrow());
            };
            return interpret(preview, answer, "");
        } catch (OrderRejectedException rejected) {
            return new OrderSubmission(preview, Outcome.REJECTED, Optional.empty(), Reason.BROKER_REJECTED,
                    rejected.getMessage());
        } catch (ConfirmationRequiredException held) {
            // The broker has the order but waits for the user's word on its notices; nothing is at the venue.
            return new OrderSubmission(preview, Outcome.APPROVAL_REQUIRED,
                    Optional.of(new BrokerOrder(held.orderId(), OrderLifecycleStatus.UNKNOWN, OrderActionState.REQUEST_PENDING, List.of())),
                    Reason.BROKER_NOTICE, held.getMessage());
        } catch (BankApprovalRequiredException approval) {
            return new OrderSubmission(preview, Outcome.APPROVAL_REQUIRED, Optional.empty(), Reason.NONE,
                    approval.getMessage());
        } catch (OrderTimeoutException timeout) {
            return lookUp(preview, "Keine Antwort des Brokers: " + timeout.getMessage());
        }
    }

    /**
     * Release an order the broker holds back until its notices are confirmed.
     *
     * <p>Call this only in direct response to the user agreeing to exactly these notices. It is
     * sent once; a second call returns the first result.
     */
    public OrderSubmission confirmNotices(OrderSubmission held) {
        Objects.requireNonNull(held, "held");
        OrderSubmission latest;
        OrderPreview preview;
        synchronized (this) {
            // Read inside the lock: a call that finished meanwhile has recorded its result and is returned.
            latest = submission(held.requestId()).orElse(held);
            if (latest.outcome() != Outcome.APPROVAL_REQUIRED || latest.reason() != Reason.BROKER_NOTICE || latest.order().isEmpty()) {
                return latest;
            }
            preview = latest.preview();
            if (!gate.enabled()) return latest;
            if (inFlight.containsKey(preview.requestId())) return latest;
            inFlight.put(preview.requestId(), preview);
        }
        Optional<BrokerOrder> heldOrder = latest.order();
        OrderSubmission result;
        try {
            result = interpret(preview, broker.confirmHeld(preview.account(), preview.requestId(), heldOrder.get().id()), "");
        } catch (OrderRejectedException rejected) {
            result = new OrderSubmission(preview, Outcome.REJECTED, Optional.empty(), Reason.BROKER_REJECTED, rejected.getMessage());
        } catch (ConfirmationRequiredException again) {
            result = new OrderSubmission(preview, Outcome.APPROVAL_REQUIRED, heldOrder, Reason.BROKER_NOTICE, again.getMessage());
        } catch (OrderTimeoutException timeout) {
            result = lookUp(preview, "Keine Antwort des Brokers: " + timeout.getMessage());
        } catch (RuntimeException unexpected) {
            result = new OrderSubmission(preview, Outcome.UNKNOWN, heldOrder, Reason.TIMEOUT,
                    "Unerwarteter Fehler beim Bestätigen; Ausführung ungeklärt: " + unexpected.getMessage());
        }
        return record(result);
    }

    // ---------------------------------------------------------------- unclear outcomes

    /** Look an unresolved request up again, read-only. Never sends it a second time. */
    public OrderSubmission reconcile(OrderSubmission submission) {
        Objects.requireNonNull(submission, "submission");
        OrderSubmission latest = submission(submission.requestId()).orElse(submission);
        if (!latest.unresolved()) return latest;
        OrderSubmission refreshed = lookUp(latest.preview(), latest.message());
        if (refreshed.outcome() == latest.outcome() && refreshed.order().isEmpty()) return latest;
        return record(refreshed);
    }

    /**
     * Close a request whose outcome stays unknown after the user checked the broker's order book
     * and found no such order. Only this unblocks repeating it.
     */
    public OrderSubmission acknowledgeNotExecuted(OrderSubmission submission, String checkedBy) {
        Objects.requireNonNull(submission, "submission");
        if (checkedBy == null || checkedBy.isBlank()) throw new IllegalArgumentException("checkedBy is required.");
        OrderSubmission latest = submission(submission.requestId()).orElse(submission);
        if (latest.outcome() != Outcome.UNKNOWN) return latest;
        return record(new OrderSubmission(latest.preview(), Outcome.REJECTED, Optional.empty(), Reason.TIMEOUT,
                "Nicht ausgeführt laut Prüfung durch " + checkedBy + "."));
    }

    /**
     * Find evidence of this request at the broker, read-only.
     *
     * <p>Only the request id proves that a request took effect: an unchanged open order says
     * nothing about a change that may still be on its way. A cancellation is also settled when the
     * order has reached a final state. A failed lookup is no evidence either way.
     */
    private OrderSubmission lookUp(OrderPreview preview, String message) {
        String unclear = message + " Ausführung ungeklärt; nicht automatisch wiederholt.";
        try {
            Optional<BrokerOrder> byRequest = broker.findByRequest(preview.account(), preview.requestId());
            if (byRequest.isPresent()) return interpret(preview, byRequest.get(), message);
            if (preview.operation() == OrderOperation.CANCEL) {
                Optional<BrokerOrder> order = broker.order(preview.account(), preview.orderId().orElseThrow());
                if (order.isPresent() && !MODIFIABLE.contains(order.get().status())) {
                    return interpret(preview, order.get(), message);
                }
            }
        } catch (RuntimeException lookupFailed) {
            unclear = unclear + " Abgleich fehlgeschlagen: " + lookupFailed.getMessage();
        }
        return new OrderSubmission(preview, Outcome.UNKNOWN, Optional.empty(), Reason.TIMEOUT, unclear);
    }

    /** Translate the broker's order state into the outcome of the requested operation. */
    private static OrderSubmission interpret(OrderPreview preview, BrokerOrder order, String message) {
        Optional<BrokerOrder> found = Optional.of(order);
        if (order.actionState() == OrderActionState.REQUEST_PENDING) {
            return new OrderSubmission(preview, Outcome.PENDING, found, Reason.NONE, message);
        }
        if (order.actionState() == OrderActionState.UNKNOWN) {
            return new OrderSubmission(preview, Outcome.UNKNOWN, found, Reason.TIMEOUT, message);
        }
        return switch (preview.operation()) {
            case PLACE -> order.status() == OrderLifecycleStatus.REJECTED
                    ? new OrderSubmission(preview, Outcome.REJECTED, found, Reason.BROKER_REJECTED, message)
                    : new OrderSubmission(preview, Outcome.ACCEPTED, found, Reason.NONE, message);
            case CHANGE -> MODIFIABLE.contains(order.status())
                    ? new OrderSubmission(preview, Outcome.ACCEPTED, found, Reason.NONE, message)
                    : new OrderSubmission(preview, Outcome.REJECTED, found, Reason.ORDER_NOT_MODIFIABLE,
                            "Order ist inzwischen " + order.status() + ".");
            case CANCEL -> switch (order.status()) {
                case CANCELED, EXPIRED, EXPIRED_IMMEDIATE ->
                        new OrderSubmission(preview, Outcome.ACCEPTED, found, Reason.NONE, message);
                case FILLED -> new OrderSubmission(preview, Outcome.REJECTED, found, Reason.ORDER_NOT_MODIFIABLE,
                        "Order wurde vor der Stornierung vollständig ausgeführt.");
                case REJECTED -> new OrderSubmission(preview, Outcome.REJECTED, found, Reason.ORDER_NOT_MODIFIABLE,
                        "Order wurde abgelehnt.");
                default -> new OrderSubmission(preview, Outcome.REJECTED, found, Reason.NONE,
                        "Order ist weiterhin aktiv; die Stornierung wurde nicht wirksam.");
            };
        };
    }

    // ---------------------------------------------------------------- journal

    /** All results of this session, oldest first, for the order list. */
    public synchronized List<OrderSubmission> submissions() {
        return List.copyOf(submissions.values());
    }

    public synchronized Optional<OrderSubmission> submission(String requestId) {
        return Optional.ofNullable(submissions.get(requestId));
    }

    /** Called after each new or updated result, on the calling thread. */
    public void onSubmission(Consumer<OrderSubmission> listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }

    private OrderSubmission record(OrderSubmission result) {
        synchronized (this) {
            inFlight.remove(result.requestId());
            submissions.put(result.requestId(), result);
        }
        for (Consumer<OrderSubmission> listener : listeners) listener.accept(result);
        return result;
    }

    private static OrderSubmission refusal(OrderPreview preview, Reason reason, String message) {
        return new OrderSubmission(preview, Outcome.REJECTED, Optional.empty(), reason, message);
    }

    private synchronized boolean orderBusyLocally(String orderId) {
        for (OrderPreview pending : inFlight.values()) {
            if (pending.orderId().filter(orderId::equals).isPresent()) return true;
        }
        for (OrderSubmission submission : submissions.values()) {
            if (submission.unresolved() && submission.preview().orderId().filter(orderId::equals).isPresent()) return true;
        }
        return false;
    }

    private synchronized boolean recentlySentIdentical(AccountId account, OrderDraft draft, Instant now) {
        String key = key(account, draft);
        Set<OrderPreview> candidates = new HashSet<>(inFlight.values());
        submissions.values().stream()
                .filter(submission -> submission.outcome() != Outcome.REJECTED)
                .map(OrderSubmission::preview)
                .forEach(candidates::add);
        return candidates.stream().anyMatch(preview -> preview.draft().isPresent()
                && key.equals(key(preview.account(), preview.draft().get()))
                && sentAt.getOrDefault(preview.requestId(), preview.createdAt()).isAfter(now.minus(DOUBLE_ENTRY_WINDOW)));
    }

    private boolean unresolvedIdentical(OrderPreview preview) {
        String key = key(preview.account(), preview.draft().orElseThrow());
        if (inFlight.values().stream().anyMatch(other -> other.draft().isPresent()
                && key.equals(key(other.account(), other.draft().get())))) return true;
        return submissions.values().stream().anyMatch(submission -> submission.unresolved()
                && submission.preview().draft().isPresent()
                && key.equals(key(submission.preview().account(), submission.preview().draft().get())));
    }

    static BigDecimal executedQuantity(BrokerOrder order) {
        return order.executions().stream().map(OrderExecution::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String key(AccountId account, OrderDraft draft) {
        return String.join("|", account.value(), draft.listing().id().value(), draft.side().name(),
                draft.type().name(), plain(draft.quantity()), plain(draft.limit()), plain(draft.stop()),
                String.valueOf(draft.validUntil()));
    }

    private static String plain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }
}
