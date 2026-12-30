package demo.ui.fx.practice;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.practice.PracticeReport;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeSettings;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The practice accounts as the windows use them. Other features find it with
 * {@code context.research().find(PracticeDesk.class)}: {@link #order} opens the order ticket with
 * an idea filled in, {@link #positions} says what is held, {@link #broker} is the account itself.
 *
 * <p>Nothing here can reach a bank: the broker behind it knows no connection. Methods are called on
 * the FX thread unless they say otherwise.
 */
public final class PracticeDesk implements AutoCloseable {
    /** A ticket on its way to the order window of the workspace it was opened in. */
    private record Waiting(PracticeTicket ticket, FxWorkspace workspace, boolean send) {
    }

    private final PracticeBroker broker;
    private final AccountOverviewController accounts;
    private final Supplier<FxWorkspace> workspace;
    private final ResearchServices services;
    private final ReadOnlyObjectWrapper<PracticeSettings> settings;
    private final ReadOnlyObjectWrapper<PracticeReport> report = new ReadOnlyObjectWrapper<>();
    private final List<Runnable> ticketReaders = new CopyOnWriteArrayList<>();
    private final List<Subscription> subscriptions = new ArrayList<>();
    private Consumer<OrderSubmission> sentReader = result -> { };
    private Waiting waiting;
    private AccountId lastUsed;

    /**
     * @param workspace the workspace on screen, asked when a ticket is opened
     * @param services  what the other features offer; asked when it is needed
     */
    public PracticeDesk(PracticeBroker broker, AccountOverviewController accounts, Supplier<FxWorkspace> workspace, ResearchServices services) {
        this.broker = broker;
        this.accounts = accounts;
        this.workspace = workspace;
        this.services = services;
        settings = new ReadOnlyObjectWrapper<>(broker.settings());
        subscriptions.add(broker.onReport(account -> Platform.runLater(() -> {
            if (account.equals(accounts.selectedProperty().get())) showReport(account);
        })));
        accounts.selectedProperty().addListener((observable, before, now) -> selected(now));
        selected(accounts.selectedProperty().get());
    }

    private void selected(AccountId account) {
        if (own(account)) lastUsed = account;
        settings.set(broker.settings());
        showReport(account);
    }

    private void showReport(AccountId account) {
        report.set(PracticeAccounts.isPractice(account) && broker.accounts().contains(account) ? broker.report(account) : null);
    }

    /** The accounts themselves. Its methods may be called on any thread; its listeners do not run on the FX thread. */
    public PracticeBroker broker() {
        return broker;
    }

    ResearchServices services() {
        return services;
    }

    /** What the warrants and certificates in the accounts refer to. Any thread. */
    ProductLinks links() {
        return services.findOr(ProductLinks.class, ProductLinks.none());
    }

    /** The open positions of every practice account, the model accounts included. Any thread. */
    public List<PracticePosition> positions() {
        return broker.positions();
    }

    /** How the practice account chosen in the windows stands; null while a depot of the bank is chosen. */
    public ReadOnlyObjectProperty<PracticeReport> reportProperty() {
        return report.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<PracticeSettings> settingsProperty() {
        return settings.getReadOnlyProperty();
    }

    public void settings(PracticeSettings value) {
        broker.settings(value);
        settings.set(value);
    }

    /** Whether the user trades in this account; false for a model account and for a depot of the bank. */
    public boolean own(AccountId account) {
        return PracticeAccounts.isPractice(account) && broker.ownAccounts().contains(account);
    }

    /** The practice account a new order goes to: the one chosen now, else the one used last. */
    public AccountId account() {
        AccountId chosen = accounts.selectedProperty().get();
        if (own(chosen)) return chosen;
        return own(lastUsed) ? lastUsed : broker.ownAccounts().getFirst();
    }

    /** Show an account in every window that follows the depot. */
    public void choose(AccountId account) {
        if (accounts.accounts().contains(account)) accounts.select(account);
        // An account just opened reaches the list with the next turn of the FX thread.
        else Platform.runLater(() -> accounts.select(account));
    }

    /**
     * Open the order ticket with this idea in the practice account. When the user has switched the
     * confirmation off and the number of pieces is given, the click that led here is the order.
     */
    public void order(PracticeTicket ticket) {
        open(ticket, true);
    }

    /** Open the order ticket with these entries; nothing is sent before the user presses send there. */
    public void prepare(PracticeTicket ticket) {
        open(ticket, false);
    }

    private void open(PracticeTicket ticket, boolean mayGoAtOnce) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> open(ticket, mayGoAtOnce));
            return;
        }
        AccountId target = account();
        if (!target.equals(accounts.selectedProperty().get())) accounts.select(target);
        FxWorkspace current = workspace.get();
        if (current == null) return;
        boolean send = mayGoAtOnce && ticket.quantity() != null && broker.settings().confirmation() == PracticeSettings.Confirmation.OFF;
        // The ticket follows the instrument of the workspace; its entries go in once the instrument is there.
        current.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, ticket.instrument(), ticket.listing()))
                .thenAccept(selected -> {
                    if (!selected.ok()) return;
                    current.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true)).thenRun(() -> Platform.runLater(() -> {
                        waiting = new Waiting(ticket, current, send);
                        ticketReaders.forEach(Runnable::run);
                    }));
                });
    }

    /** An order window hears here that a ticket is waiting and asks for it with {@link #take}. */
    public Subscription onTicket(Runnable reader) {
        ticketReaders.add(reader);
        return () -> ticketReaders.remove(reader);
    }

    /** What an order window gets to fill in. {@code send} when the user's click was already the order. */
    public record Handed(PracticeTicket ticket, boolean send) {
    }

    /** The ticket opened in this workspace; it is handed out once. */
    public Optional<Handed> take(FxWorkspace asking) {
        if (waiting == null || !waiting.workspace().same(asking)) return Optional.empty();
        Handed handed = new Handed(waiting.ticket(), waiting.send());
        waiting = null;
        return Optional.of(handed);
    }

    /** Hears of an order whose ticket closed with it. */
    void onSent(Consumer<OrderSubmission> reader) {
        sentReader = reader;
    }

    /** An order went out and its ticket is gone, so what became of it has to be told somewhere else. */
    public void sent(OrderSubmission result) {
        sentReader.accept(result);
    }

    /** Brings the depot window on screen, e.g. from a notice. */
    void showDepot() {
        show(PerspectiveTemplates.PORTFOLIO);
    }

    /** Brings the list of orders on screen. */
    void showOrders() {
        show(PanelKind.ORDERS.id());
    }

    private void show(String window) {
        FxWorkspace current = workspace.get();
        if (current != null) current.execute(new WorkspaceCommand.ShowTool(window, true));
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
    }
}
