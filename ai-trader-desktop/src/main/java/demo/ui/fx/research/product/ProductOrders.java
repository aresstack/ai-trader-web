package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.product.ProductSuccessors.Successor;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Fills the order ticket with the two halves of a change, the sale of the old product and the purchase of its
 * successor, in the account the windows show. Nothing is sent: checking and sending stay with the user. Once the old
 * product is sold, a notice offers the other half.
 */
final class ProductOrders {
    /** A sale that was prepared, and what the user wants to buy after it. */
    private record Half(ProductLink old, Successor next, String account, LocalDate day) {
    }

    private final DesktopContext context;
    private final ResearchServices services;
    private final ProductLinks links;
    private final ProductSituations situations;
    private final Holdings holdings;
    private final Notifications notifications;
    private final Executor worker;
    private final Clock clock;
    private final AtomicReference<Half> prepared = new AtomicReference<>();

    ProductOrders(ResearchSetup setup, ProductLinks links, ProductSituations situations, Holdings holdings) {
        context = setup.context();
        services = setup.services();
        this.links = links;
        this.situations = situations;
        this.holdings = holdings;
        notifications = services.findOr(Notifications.class, new Notifications());
        worker = setup.environment().worker();
        clock = setup.environment().clock();
        holdings.onChange(this::sold);
    }

    /** All pieces of the old product. Called on the FX thread. */
    void sell(ProductSituation old, Successor next) {
        if (old.holding().isEmpty()) return;
        prepared.set(new Half(old.link(), next, holdings.account().orElse(""), LocalDate.now(clock)));
        prepare(old.link().instrument(), OrderDraft.Side.SELL, old.holding().get().quantity(), null, "");
    }

    /** As many pieces of the successor as the money from the sale buys, for no more than they cost now. */
    void buy(Successor successor, ProductLink old) {
        prepared.set(null);
        String number = old.instrument().wkn().isBlank() ? ProductText.title(old) : old.instrument().wkn();
        worker.execute(() -> known(successor).ifPresent(instrument -> {
            // Only what it costs itself counts; how it stands would take the prices of its share too.
            BigDecimal ask = situations.venue(links.find(instrument)).map(context.trading().data()::quote).flatMap(quote -> quote.ask().known())
                    .filter(price -> price.signum() > 0).orElse(null);
            Platform.runLater(() -> prepare(instrument, OrderDraft.Side.BUY, pieces(successor).orElse(null), ask, "Nachfolger für " + number));
        }));
    }

    /** The successor as the broker knows it. Goes on with it on the FX thread. */
    void found(Successor successor, Consumer<Instrument> then) {
        worker.execute(() -> known(successor).ifPresent(instrument -> Platform.runLater(() -> then.accept(instrument))));
    }

    static Optional<BigDecimal> pieces(Successor successor) {
        return successor.change().flatMap(change -> change.next().holding()).map(Holding::quantity);
    }

    /** Blocks; tells the user when the broker does not know it. */
    private Optional<Instrument> known(Successor successor) {
        ProductLink link = successor.situation().link();
        InstrumentRef reference = successor.product().product();
        Optional<Instrument> found;
        try {
            found = context.trading().data().instrument(reference);
        } catch (RuntimeException unreachable) {
            found = Optional.empty();
        }
        // Whoever trades it later finds the way back to the share.
        found.ifPresent(instrument -> links.learn(instrument, link.subject(), link.terms().orElseThrow()));
        if (found.isEmpty()) Platform.runLater(() -> services.find(ActiveDesk.class).ifPresent(front ->
                front.get().reportFailure(ProductText.brief(link) + " ist beim Broker gerade nicht zu finden.")));
        return found;
    }

    private void prepare(Instrument instrument, OrderDraft.Side side, BigDecimal pieces, BigDecimal limit, String origin) {
        if (context.accountOverview() != null && context.accountOverview().practising()) {
            services.find(PracticeDesk.class).ifPresent(practice -> practice.prepare(new PracticeTicket(instrument, null, side, pieces, null, null, null, origin)));
            return;
        }
        services.find(ActiveDesk.class).map(ActiveDesk::get).ifPresent(workspace ->
                // Only after the security is selected, so that the pieces never land on another one.
                workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, null)).thenAccept(selected -> {
                    if (!selected.ok()) return;
                    workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
                    workspace.execute(new WorkspaceCommand.PrepareOrder(WorkspaceState.DEFAULT_GROUP, side, limit == null ? null : OrderDraft.Type.LIMIT, pieces, limit, null, null));
                }));
    }

    /** Something changed in the depot. When the old product is gone from the account it was sold in, its successor is next. */
    private void sold() {
        Half half = prepared.get();
        if (half == null || half.account().isEmpty() || !half.account().equals(holdings.account().orElse("")) || holdings.of(half.old().instrument()).isPresent()) return;
        if (!prepared.compareAndSet(half, null) || !half.day().equals(LocalDate.now(clock))) return;
        Runnable buy = () -> buy(half.next(), half.old());
        String pieces = pieces(half.next()).map(count -> AlertText.number(count) + " Stück ").orElse("");
        notifications.tell(new Notice("product-switch:" + InstrumentRef.of(half.old().instrument()).key(), Notice.Kind.ORDER, "Verkauft: " + ProductText.title(half.old()),
                "Fehlt noch der Nachfolger: " + pieces + ProductText.brief(half.next().situation().link()) + ".", half.old().instrument(), clock.instant(), buy)
                .offering(Notice.Action.of("Kaufen", buy)));
    }
}
