package demo.ui.fx;

import com.aresstack.aitrader.application.practice.PracticeCheck;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.trading.OrderPreview;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.practice.PracticeWords;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The steps of one order operation as the user goes through them: preview, the user's explicit
 * yes to exactly that preview, sending, and the outcome in words. A notice of the broker that
 * holds the order back is shown and needs its own yes.
 *
 * <p>Broker calls run on the worker, questions and reports on the window's thread. Nothing is
 * sent without a yes, and a no ends the operation without a trace at the broker. Only for a
 * practice account may the user switch the question off, or ask for a second one; the button
 * itself is then the yes.
 */
public final class OrderFlow {
    /** How the window asks the user. */
    public interface Asker {
        /** True only for an explicit yes. */
        boolean confirm(String title, String text);

        /** Like {@link #confirm}, but the overview has to be ticked off before it can be sent. */
        default boolean confirmTwice(String title, String text) {
            return confirm(title, text);
        }

        /** The new values for an order, or empty when the user gave up. */
        Optional<OrderChange> change(BrokerOrder order);

        /** @param title names the order to the user */
        default Optional<OrderChange> change(BrokerOrder order, String title) {
            return change(order);
        }
    }

    /** One operation ready to be put to the user. {@code text} is null when the venue does not allow it. */
    private record Prepared(OrderPreview preview, String text) {
    }

    private final OrderDesk desk;
    /** So many orders are named in the question about several. */
    private static final int SHOWN = 8;

    private final Asker asker;
    private final Executor worker;
    private final Executor window;
    private final Consumer<String> report;
    private Consumer<OrderSubmission> accepted = result -> { };
    private Consumer<String> refused = reason -> { };

    public OrderFlow(OrderDesk desk, Asker asker, Executor worker, Executor window, Consumer<String> report) {
        this.desk = desk;
        this.asker = asker;
        this.worker = worker;
        this.window = window;
        this.report = report;
    }

    /** Called on the window's thread after an order, a change or a cancellation was accepted. */
    public OrderFlow onAccepted(Consumer<OrderSubmission> handler) {
        accepted = handler;
        return this;
    }

    /**
     * Called on the window's thread when the operation ended without being accepted, with the reason in words;
     * the reason is empty when the user said no.
     */
    public OrderFlow onRefused(Consumer<String> handler) {
        refused = handler;
        return this;
    }

    /** The usual questions as dialogs over the given window. */
    public static Asker dialogs(Supplier<javafx.stage.Window> owner) {
        return new FxOrderAsker(owner);
    }

    /** Place a new order from the ticket's draft; {@code description} is what the ticket shows for it. */
    public void place(OrderDraft draft, MarketDataSnapshot quote, List<AccountCash> cash, String description) {
        run(account -> {
            OrderPreview preview = desk.previewPlace(account, draft, null, "", quote, cash);
            if (preview.review().filter(review -> review.rejected()).isPresent()) return new Prepared(preview, null);
            List<String> lines = new ArrayList<>(List.of(description.replace("Unverbindlicher Entwurf", "Verbindliche Order")));
            notices(preview, lines);
            return new Prepared(preview, String.join("\n", lines));
        }, "Order senden?");
    }

    /**
     * Place an order in the practice account chosen now.
     *
     * @param exit   where the purchase is to be sold again; null for none
     * @param origin where the idea came from; may be empty
     */
    public void practise(OrderDraft draft, PracticeExit exit, String origin, String instrumentName) {
        run(account -> {
            PracticeCheck check = desk.practiceBroker().orElseThrow().check(account, draft, exit);
            refusedBeforehand(check.refusal());
            OrderPreview preview = desk.previewPlace(account, draft, exit, origin, null, List.of());
            List<String> lines = new ArrayList<>(List.of(PracticeWords.overview(draft, exit, instrumentName, check)));
            notices(preview, lines);
            return new Prepared(preview, String.join("\n", lines));
        }, "Übungsorder senden?");
    }

    /** What the user knows an order by: the bank's number, or for a practice order what it does. */
    private String title(BrokerOrder order) {
        if (!desk.practising()) return "Order " + order.id();
        String name = desk.practiceBroker().flatMap(broker -> broker.instrument(order.instrumentId())).map(found -> found.name()).orElse(order.instrumentId());
        return OrderText.side(order.side()) + " " + name;
    }

    /** Ask for new values and change the order. */
    public void change(BrokerOrder order) {
        asker.change(order, title(order) + " ändern").ifPresent(values -> change(order, values));
    }

    /** Change the order to values the user has already chosen, e.g. by moving its line in the chart. */
    public void change(BrokerOrder order, OrderChange values) {
        run(account -> {
            if (PracticeAccounts.isPractice(account)) refusedBeforehand(desk.practiceBroker().orElseThrow().refusal(account, order.id(), values));
            OrderPreview preview = desk.previewChange(account, order.id(), values);
            List<String> lines = new ArrayList<>(List.of(title(order) + " ändern"));
            if (values.quantity() != null) lines.add("Menge: " + OrderText.quantity(order.quantity()) + " → " + OrderText.quantity(values.quantity()));
            if (values.limit() != null) lines.add("Limit: " + OrderText.price(order.limit()) + " → " + OrderText.price(values.limit()));
            if (values.stop() != null) lines.add("Stopp: " + OrderText.price(order.stop()) + " → " + OrderText.price(values.stop()));
            if (values.validUntil() != null) lines.add("Gültig bis: " + values.validUntil());
            notices(preview, lines);
            return new Prepared(preview, String.join("\n", lines));
        }, "Order ändern?");
    }

    public void cancel(BrokerOrder order) {
        run(account -> {
            OrderPreview preview = desk.previewCancel(account, order.id());
            List<String> lines = new ArrayList<>(List.of(title(order) + " streichen",
                    OrderText.side(order.side()) + " · " + OrderText.quantity(order.quantity()) + " · " + OrderText.text(order.type())));
            notices(preview, lines);
            return new Prepared(preview, String.join("\n", lines));
        }, "Order streichen?");
    }

    /**
     * Cancel several orders of the practice account after one question, which is asked even where single orders are sent
     * without one. A bank's orders are cancelled one at a time, each with its own question.
     */
    public void cancelAll(List<BrokerOrder> orders) {
        if (orders.isEmpty()) return;
        if (!desk.open() || !desk.practising()) {
            refuse(desk.open() ? "Mehrere Orders auf einmal streichen geht nur im Übungskonto." : desk.lockReason());
            return;
        }
        AccountId account = desk.account();
        worker.execute(guarded(() -> {
            List<OrderPreview> previews = new ArrayList<>();
            List<String> lines = new ArrayList<>(List.of(orders.size() + " Orders im Übungskonto streichen:"));
            for (BrokerOrder order : orders) {
                previews.add(desk.previewCancel(account, order.id()));
                if (lines.size() <= SHOWN) lines.add(title(order) + " · " + OrderText.quantity(order.quantity()) + " Stück · " + OrderText.condition(order));
            }
            if (orders.size() > SHOWN) lines.add("und " + (orders.size() - SHOWN) + " weitere");
            window.execute(guarded(() -> {
                if (!asker.confirm("Orders streichen?", String.join("\n", lines))) {
                    report.accept("Abgebrochen. Nichts gestrichen.");
                    refused.accept("");
                    return;
                }
                worker.execute(guarded(() -> cancelled(previews)));
            }));
        }));
    }

    private void cancelled(List<OrderPreview> previews) {
        int done = 0;
        String problem = "";
        for (OrderPreview preview : previews) {
            try {
                OrderSubmission result = desk.confirm(preview);
                if (result.outcome() == OrderSubmission.Outcome.ACCEPTED) done++;
                else problem = result.message();
            } catch (RuntimeException failure) {
                // One that was executed or fell away meanwhile, e.g. the other half of a pair, does not hold up the rest.
                problem = failure.getMessage() == null ? "" : failure.getMessage();
            }
        }
        String text = done == previews.size() ? done + " Orders gestrichen."
                : done + " von " + previews.size() + " Orders gestrichen." + (problem.isBlank() ? "" : " " + problem);
        window.execute(() -> report.accept(text));
    }

    private void run(Function<AccountId, Prepared> preparing, String title) {
        if (!desk.open()) {
            refuse(desk.lockReason());
            return;
        }
        AccountId account = desk.account();
        if (account == null) {
            refuse("Kein Depot ausgewählt.");
            return;
        }
        worker.execute(guarded(() -> {
            Prepared prepared = preparing.apply(account);
            window.execute(guarded(() -> {
                if (prepared.text() == null) {
                    refuse("Am Handelsplatz so nicht zulässig. Nichts gesendet.");
                    return;
                }
                if (!agreed(prepared, title)) {
                    report.accept("Abgebrochen. Nichts gesendet.");
                    refused.accept("");
                    return;
                }
                worker.execute(guarded(() -> finish(desk.confirm(prepared.preview()))));
            }));
        }));
    }

    private void refuse(String reason) {
        report.accept(reason);
        refused.accept(reason);
    }

    /** Refuses, like the practice account itself would, before anybody is asked. */
    private static void refusedBeforehand(String reason) {
        if (!reason.isEmpty()) throw new IllegalArgumentException(reason);
    }

    private boolean agreed(Prepared prepared, String title) {
        return switch (desk.confirmation()) {
            // Without the question a double entry would pass unnoticed, so that one is still asked.
            case OFF -> prepared.preview().notices().isEmpty() || asker.confirm(title, prepared.text());
            case ONE_CLICK -> asker.confirm(title, prepared.text());
            case TWO_CLICKS -> asker.confirmTwice(title, prepared.text());
        };
    }

    /** Report the outcome; a notice of the broker is put to the user first. */
    private void finish(OrderSubmission result) {
        if (result.outcome() == OrderSubmission.Outcome.APPROVAL_REQUIRED && result.reason() == OrderSubmission.Reason.BROKER_NOTICE) {
            window.execute(guarded(() -> {
                if (asker.confirm("Hinweis des Brokers", result.message() + "\n\nTrotzdem senden?")) {
                    worker.execute(guarded(() -> finish(desk.confirmNotices(result))));
                } else {
                    report.accept("Nicht bestätigt. Die Order liegt beim Broker zur Bestätigung und ist nicht am Handelsplatz.");
                }
            }));
            return;
        }
        String text = PracticeAccounts.isPractice(result.preview().account())
                ? desk.practiceBroker().map(broker -> PracticeWords.outcome(result, broker)).orElseGet(result::message) : describe(result);
        window.execute(() -> {
            report.accept(text);
            if (result.outcome() == OrderSubmission.Outcome.ACCEPTED) accepted.accept(result);
            else refused.accept(text);
        });
    }

    /** A failure of one step ends the operation with its message instead of vanishing on a worker thread. */
    private Runnable guarded(Runnable step) {
        return () -> {
            try {
                step.run();
            } catch (RuntimeException failure) {
                String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
                window.execute(() -> refuse(message));
            }
        };
    }

    private static void notices(OrderPreview preview, List<String> lines) {
        for (OrderPreview.Notice notice : preview.notices()) {
            lines.add(switch (notice) {
                case IDENTICAL_ORDER_RECENTLY_SENT -> "Achtung: Eine gleiche Order wurde gerade erst gesendet.";
                case PARTIALLY_EXECUTED -> "Teilweise ausgeführt (" + OrderText.quantity(preview.executedQuantity()) + "); betrifft nur den offenen Rest.";
            });
        }
    }

    /** The outcome of an operation in one line. */
    public static String describe(OrderSubmission result) {
        String order = result.order().map(found -> " Order " + found.id() + ".").orElse("");
        String detail = result.message().isBlank() ? "" : " " + result.message();
        String operation = switch (result.preview().operation()) {
            case PLACE -> "Order";
            case CHANGE -> "Änderung";
            case CANCEL -> "Streichung";
        };
        return switch (result.outcome()) {
            case ACCEPTED -> operation + " angenommen." + order + detail;
            case PENDING -> operation + " angefragt, noch nicht bestätigt." + order + detail;
            case APPROVAL_REQUIRED -> operation + " wartet auf Freigabe." + detail;
            case REJECTED -> operation + " nicht ausgeführt." + detail;
            case UNKNOWN -> operation + ": Ausgang offen. Orderliste prüfen." + detail;
        };
    }

    /** The desk of a window's services, or empty where none is installed. */
    public static Supplier<Optional<OrderDesk>> finder(com.aresstack.aitrader.application.research.ResearchServices services) {
        return () -> services == null ? Optional.empty() : services.find(OrderDesk.class);
    }
}
