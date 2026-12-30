package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.OrderPreparationView;
import demo.ui.fx.practice.IndexOffer;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.ShareOffer;
import demo.ui.fx.research.events.EventViews;
import demo.ui.fx.research.product.UnderlyingPrices;
import demo.ui.fx.settings.FeeSettings;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.StackPane;

/**
 * Order ticket in the right column. It shows the security in focus like every window with the plain chain, so nobody
 * looks at one chart and buys something else, and accepts prepared drafts. It is not part of the panel grid, so it
 * manages its own event subscription.
 */
public final class OrderPanel implements AutoCloseable {
    private final FxWorkspace workspace;
    private final OrderPreparationView view;
    private final Node node;
    private final Subscription events;
    private final Subscription tickets;

    public OrderPanel(DesktopContext context, FxWorkspace workspace) {
        this.workspace = workspace;
        view = new OrderPreparationView(context.overview(), context.connection(),
                context.accountOverview() == null ? null : context.accountOverview().cash(),
                desk(context).map(demo.ui.fx.OrderDesk::costs).orElse(null), context.orderCapabilities());
        desk(context).ifPresent(view::attachOrderDesk);
        view.setLinked(true);
        view.setListingPreference(context.listingPreference());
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
        // Back to an unfinished order goes the whole desk; a venue picked in the ticket stays local, the chart keeps its own.
        view.setOnReturn((instrument, listing) ->
                workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, listing)));
        ScrollPane scroll = new ScrollPane(view);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinHeight(0);
        Node sendBar = view.sendBar(scroll);
        StackPane.setAlignment(sendBar, Pos.BOTTOM_CENTER);
        node = new StackPane(scroll, sendBar);
        events = workspace.onEvent(this::onEvent);
        workspace.selection(WorkspaceState.FOCUS_GROUP).or(() -> workspace.selection(WorkspaceState.DEFAULT_GROUP)).ifPresent(this::follow);
        if (practice == null) {
            tickets = () -> { };
            return;
        }
        // An order another window has prepared; this one may only have been opened for it.
        Runnable fetch = () -> practice.take(workspace).ifPresent(handed -> view.prepare(handed.ticket(), handed.send()));
        tickets = practice.onTicket(fetch);
        fetch.run();
        view.setOnSent(result -> {
            if (context.accountOverview().practising() && !practice.settingsProperty().get().keepTicketOpen()) {
                workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, false));
                practice.sent(result);
            }
        });
    }

    private static java.util.Optional<demo.ui.fx.OrderDesk> desk(DesktopContext context) {
        return context.research() == null ? java.util.Optional.empty() : context.research().find(demo.ui.fx.OrderDesk.class);
    }

    public Node node() {
        return node;
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.InstrumentSelected selected when WorkspaceState.FOCUS_GROUP.equals(selected.group()) ->
                    follow(selected.selection());
            // Picked in a list once more, perhaps at another venue.
            case WorkspaceEvent.InstrumentSelected selected when WorkspaceState.DEFAULT_GROUP.equals(selected.group()) ->
                    takeVenue(selected.selection());
            // A venue the user takes for this security in another window is meant for its order, too.
            case WorkspaceEvent.ListingSelected selected -> takeVenue(selected.selection());
            case WorkspaceEvent.OrderDraftPrepared draft when WorkspaceState.DEFAULT_GROUP.equals(draft.group()) -> {
                // It is for the last pick in a list, whichever window has the focus by now.
                workspace.selection(WorkspaceState.DEFAULT_GROUP).ifPresent(pick -> {
                    follow(pick);
                    takeVenue(pick);
                });
                view.applyDraft(draft.side(), draft.type(), draft.quantity(), draft.limit(), draft.stop(), draft.validUntil());
            }
            default -> { }
        }
    }

    /** Turn to this security. A venue that suits charts says nothing about where to trade: the order goes to the usual one. */
    private void follow(Selection selection) {
        if (!view.shows(selection.instrument())) view.showSelection(selection.instrument(), selection.venueChosen() ? null : selection.listing());
    }

    private void takeVenue(Selection selection) {
        if (view.shows(selection.instrument()) && !view.shows(selection.listing())) view.showSelection(selection.instrument(), selection.listing());
    }

    @Override public void close() {
        events.close();
        tickets.close();
        view.close();
    }
}
