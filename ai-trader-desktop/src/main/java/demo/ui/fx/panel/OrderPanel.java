package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.OrderPreparationView;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.research.events.EventViews;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;

/**
 * Order ticket in the right column. Follows group A and accepts prepared drafts; it is not
 * part of the panel grid, so it manages its own event subscription.
 */
public final class OrderPanel implements AutoCloseable {
    private final OrderPreparationView view;
    private final ScrollPane scroll;
    private final Subscription events;
    private final Subscription tickets;

    public OrderPanel(DesktopContext context, FxWorkspace workspace) {
        view = new OrderPreparationView(context.overview(), context.connection(),
                context.accountOverview() == null ? null : context.accountOverview().cash(),
                desk(context).map(demo.ui.fx.OrderDesk::costs).orElse(null), context.orderCapabilities());
        desk(context).ifPresent(view::attachOrderDesk);
        view.setLinked(true);
        view.setListingPreference(context.listingPreference());
        view.attachLiveTrading(context.liveTrading());
        if (context.trading() != null) view.attachTrading(context.trading());
        if (context.research() != null) context.research().find(CurrencyRates.class).ifPresent(view::attachRates);
        view.attachAccounts(context.accountOverview());
        PracticeDesk practice = context.research() == null ? null : context.research().find(PracticeDesk.class).orElse(null);
        view.attachPractice(practice);
        if (context.research() != null) context.research().find(EventViews.class).ifPresent(events -> view.attachDates(events.ahead(workspace)));
        // A venue picked in the ticket stays local: the chart of the group keeps its own venue.
        scroll = new ScrollPane(view);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinHeight(0);
        events = workspace.onEvent(this::onEvent);
        workspace.selection(WorkspaceState.DEFAULT_GROUP).ifPresent(this::follow);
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
        return scroll;
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.InstrumentSelected selected -> {
                if (isGroupA(selected.group()) && !"order-panel".equals(selected.sourcePanelId())) follow(selected.selection());
            }
            case WorkspaceEvent.ListingSelected selected -> {
                if (isGroupA(selected.group()) && !"order-panel".equals(selected.sourcePanelId())) follow(selected.selection());
            }
            case WorkspaceEvent.OrderDraftPrepared draft -> {
                if (isGroupA(draft.group())) {
                    view.applyDraft(draft.side(), draft.type(), draft.quantity(), draft.limit(), draft.stop(), draft.validUntil());
                }
            }
            default -> { }
        }
    }

    private static boolean isGroupA(String group) {
        return WorkspaceState.DEFAULT_GROUP.equals(group);
    }

    private void follow(Selection selection) {
        view.showSelection(selection.instrument(), selection.listing());
    }

    @Override public void close() {
        events.close();
        tickets.close();
        view.close();
    }
}
