package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.OrderPreparationView;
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

    public OrderPanel(DesktopContext context, FxWorkspace workspace) {
        view = new OrderPreparationView(context.overview(), context.connection(),
                context.accountOverview() == null ? null : context.accountOverview().cash(),
                context.orderCapabilities());
        view.setLinked(true);
        view.attachLiveTrading(context.liveTrading());
        view.setOnListingChosen(listing -> workspace.execute(
                new WorkspaceCommand.SelectListing(WorkspaceState.DEFAULT_GROUP, listing, null, "order-panel")));
        scroll = new ScrollPane(view);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinHeight(0);
        events = workspace.onEvent(this::onEvent);
        workspace.selection(WorkspaceState.DEFAULT_GROUP).ifPresent(this::follow);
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
        view.close();
    }
}
