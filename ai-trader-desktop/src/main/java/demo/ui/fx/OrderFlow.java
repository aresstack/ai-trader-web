package demo.ui.fx;

import com.aresstack.aitrader.application.trading.OrderPreview;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import demo.ui.fx.account.OrderText;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The steps of one order operation as the user goes through them: preview, the user's explicit
 * yes to exactly that preview, sending, and the outcome in words. A notice of the broker that
 * holds the order back is shown and needs its own yes.
 *
 * <p>Broker calls run on the worker, questions and reports on the window's thread. Nothing is
 * sent without a yes, and a no ends the operation without a trace at the broker.
 */
public final class OrderFlow {
    /** How the window asks the user. */
    public interface Asker {
        /** True only for an explicit yes. */
        boolean confirm(String title, String text);

        /** The new values for an order, or empty when the user gave up. */
        Optional<OrderChange> change(BrokerOrder order);
    }

    private final OrderDesk desk;
    private final Asker asker;
    private final Executor worker;
    private final Executor window;
    private final Consumer<String> report;

    public OrderFlow(OrderDesk desk, Asker asker, Executor worker, Executor window, Consumer<String> report) {
        this.desk = desk;
        this.asker = asker;
        this.worker = worker;
        this.window = window;
        this.report = report;
    }

    /** Place a new order from the ticket's draft; {@code description} is what the ticket shows for it. */
    public void place(OrderDraft draft, MarketDataSnapshot quote, List<AccountCash> cash, String description) {
        run(account -> desk.orders().previewPlace(account, draft, quote, cash), preview -> {
            List<String> lines = new ArrayList<>(List.of(description.replace("Unverbindlicher Entwurf", "Verbindliche Order")));
            if (preview.review().filter(review -> review.rejected()).isPresent()) return null;
            notices(preview, lines);
            return String.join("\n", lines);
        }, "Order senden?");
    }

    /** Ask for new values and change the order. */
    public void change(BrokerOrder order) {
        Optional<OrderChange> change = asker.change(order);
        if (change.isEmpty()) return;
        run(account -> desk.orders().previewChange(account, order.id(), change.get()), preview -> {
            List<String> lines = new ArrayList<>(List.of("Order " + order.id() + " ändern"));
            OrderChange values = change.get();
            if (values.quantity() != null) lines.add("Menge: " + OrderText.quantity(order.quantity()) + " → " + OrderText.quantity(values.quantity()));
            if (values.limit() != null) lines.add("Limit: " + OrderText.price(order.limit()) + " → " + OrderText.price(values.limit()));
            if (values.stop() != null) lines.add("Stop: " + OrderText.price(order.stop()) + " → " + OrderText.price(values.stop()));
            if (values.validUntil() != null) lines.add("Gültig bis: " + values.validUntil());
            notices(preview, lines);
            return String.join("\n", lines);
        }, "Order ändern?");
    }

    public void cancel(BrokerOrder order) {
        run(account -> desk.orders().previewCancel(account, order.id()), preview -> {
            List<String> lines = new ArrayList<>(List.of("Order " + order.id() + " streichen",
                    OrderText.side(order.side()) + " · " + OrderText.quantity(order.quantity()) + " · " + OrderText.text(order.type())));
            notices(preview, lines);
            return String.join("\n", lines);
        }, "Order streichen?");
    }

    private interface Previewer {
        OrderPreview preview(AccountId account);
    }

    private void run(Previewer previewer, java.util.function.Function<OrderPreview, String> question, String title) {
        if (!desk.open()) {
            report.accept(desk.lockReason());
            return;
        }
        AccountId account = desk.account();
        if (account == null) {
            report.accept("Kein Depot ausgewählt.");
            return;
        }
        worker.execute(guarded(() -> {
            OrderPreview preview = previewer.preview(account);
            window.execute(guarded(() -> {
                String text = question.apply(preview);
                if (text == null) {
                    report.accept("Am Handelsplatz so nicht zulässig. Nichts gesendet.");
                    return;
                }
                if (!asker.confirm(title, text)) {
                    report.accept("Abgebrochen. Nichts gesendet.");
                    return;
                }
                worker.execute(guarded(() -> finish(desk.orders().confirm(preview))));
            }));
        }));
    }

    /** Report the outcome; a notice of the broker is put to the user first. */
    private void finish(OrderSubmission result) {
        if (result.outcome() == OrderSubmission.Outcome.APPROVAL_REQUIRED && result.reason() == OrderSubmission.Reason.BROKER_NOTICE) {
            window.execute(guarded(() -> {
                if (asker.confirm("Hinweis des Brokers", result.message() + "\n\nTrotzdem senden?")) {
                    worker.execute(guarded(() -> finish(desk.orders().confirmNotices(result))));
                } else {
                    report.accept("Nicht bestätigt. Die Order liegt beim Broker zur Bestätigung und ist nicht am Handelsplatz.");
                }
            }));
            return;
        }
        String text = describe(result);
        window.execute(() -> report.accept(text));
    }

    /** A failure of one step ends the operation with its message instead of vanishing on a worker thread. */
    private Runnable guarded(Runnable step) {
        return () -> {
            try {
                step.run();
            } catch (RuntimeException failure) {
                String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
                window.execute(() -> report.accept(message));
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
