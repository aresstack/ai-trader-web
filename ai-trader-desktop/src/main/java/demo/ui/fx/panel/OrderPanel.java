package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.defaults.Defaults;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.OrderDesk;
import demo.ui.fx.OrderPreparationView;
import demo.ui.fx.practice.IndexOffer;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.practice.ShareOffer;
import demo.ui.fx.research.events.EventViews;
import demo.ui.fx.research.product.UnderlyingPrices;
import demo.ui.fx.settings.FeeSettings;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.StackPane;

import java.util.Optional;

/**
 * The order ticket. It shows what its chain says like every other window about one security, so nobody looks at one chart
 * and buys something else, and takes the orders other windows prepare. What the title says is always what the order is
 * for: where the ticket turns to a security by itself, it names it there as well.
 */
final class OrderPanel implements WorkspacePanel {
    private final FxWorkspace workspace;
    private final OrderPreparationView view;
    private final Node node;
    private final ObservableValue<String> title = new ReadOnlyStringWrapper(PanelKind.ORDER.label()).getReadOnlyProperty();
    private final Subscription events;
    private Subscription tickets = () -> { };
    private PanelState state;

    OrderPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.workspace = workspace;
        view = new OrderPreparationView(context.overview(), context.connection(),
                context.accountOverview() == null ? null : context.accountOverview().cash(),
                desk(context).map(OrderDesk::costs).orElse(null), context.orderCapabilities());
        desk(context).ifPresent(view::attachOrderDesk);
        view.setLinked(true);
        view.setListingPreference(context.listingPreference() instanceof Defaults defaults ? defaults::chooseForOrder : context.listingPreference());
        view.attachLiveTrading(context.liveTrading());
        if (context.trading() != null) view.attachTrading(context.trading());
        if (context.research() != null) context.research().find(CurrencyRates.class).ifPresent(view::attachRates);
        if (context.research() != null) view.attachFees(after -> FeeSettings.open(context.research(), view, after));
        view.attachAccounts(context.accountOverview());
        PracticeDesk practice = context.research() == null ? null : context.research().find(PracticeDesk.class).orElse(null);
        view.attachPractice(practice);
        if (context.research() != null) view.attachOffers(new IndexOffer(context, workspace, practice), new ShareOffer(context, workspace, practice));
        if (context.research() != null) context.research().find(EventViews.class).ifPresent(events -> view.attachDates(events.ahead(workspace)));
        UnderlyingPrices.of(context.research()).ifPresent(view::attachUnderlying);
        view.setOnReturn(this::name);
        ScrollPane scroll = new ScrollPane(view);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinHeight(0);
        Node sendBar = view.sendBar(scroll);
        StackPane.setAlignment(sendBar, Pos.BOTTOM_CENTER);
        node = new StackPane(scroll, sendBar);
        events = workspace.onEvent(this::onEvent);
        if (practice == null) return;
        Runnable fetch = () -> practice.take(workspace).ifPresent(this::fill);
        tickets = practice.onTicket(fetch);
        // This window may only have been opened for an order that is waiting. It hears first what it shows.
        Platform.runLater(fetch);
        view.setOnSent(result -> {
            if (context.accountOverview().practising() && !practice.settingsProperty().get().keepTicketOpen()) {
                workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, false));
                practice.sent(result);
            }
        });
    }

    private static Optional<OrderDesk> desk(DesktopContext context) {
        return context.research() == null ? Optional.empty() : context.research().find(OrderDesk.class);
    }

    @Override public Node node() {
        return node;
    }

    @Override public ObservableValue<String> title() {
        return title;
    }

    /** The form can be looked at without a security, too. */
    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void apply(PanelState updated) {
        state = updated;
    }

    /** Turn to this security. A venue that suits charts says nothing about where to trade: the order goes to the usual one. */
    @Override public void selectionChanged(Selection selection) {
        if (selection == null) view.showSelection(null, null);
        else if (!view.shows(selection.instrument())) view.showSelection(selection.instrument(), selection.venueChosen() ? null : selection.listing());
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.InstrumentSelected selected when pickedFor(selected) -> takeVenue(selected.selection());
            // A venue the user takes for this security in another window is meant for its order, too.
            case WorkspaceEvent.ListingSelected selected when state.followsFocus() || selected.group().equals(state.selectionGroup()) ->
                    takeVenue(selected.selection());
            case WorkspaceEvent.OrderDraftPrepared draft -> {
                selectionChanged(draft.selection());
                takeVenue(draft.selection());
                view.applyDraft(draft.side(), draft.type(), draft.quantity(), draft.limit(), draft.stop(), draft.validUntil());
            }
            default -> { }
        }
    }

    /** Picked in a list, perhaps once more and at another venue, or dropped onto this window. */
    private boolean pickedFor(WorkspaceEvent.InstrumentSelected selected) {
        // A venue the program found by itself is no wish for the order either.
        return selected.group().equals(state.followsFocus() ? WorkspaceState.DEFAULT_GROUP : state.selectionGroup()) && !selected.selection().venueChosen();
    }

    private void takeVenue(Selection selection) {
        if (view.shows(selection.instrument()) && !view.shows(selection.listing())) view.showSelection(selection.instrument(), selection.listing());
    }

    /** An order for practising. The user may have been faster and looked at something else before it came. */
    private void fill(PracticeTicket ticket) {
        view.prepare(ticket);
        if (workspace.instrument(state.selectionGroup()).filter(ticket.instrument()::sameAs).isEmpty()) name(ticket.instrument(), ticket.listing());
    }

    /**
     * The ticket goes to a security by itself, e.g. back to an unfinished order. The windows linked with it go along; a
     * venue picked in the ticket stays local, the chart keeps its own.
     */
    private void name(Instrument instrument, Listing listing) {
        workspace.execute(state.followsFocus() ? WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, listing)
                : WorkspaceCommand.AssignInstrument.of(state.panelId(), instrument, listing));
    }

    @Override public void close() {
        events.close();
        tickets.close();
        view.close();
    }
}
