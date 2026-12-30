package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.workspace.FxWorkspace;

/** Takes a venue the user clicked over into the other windows, as his own choice for this security. */
final class VenueHandOver {
    private VenueHandOver() {
    }

    /**
     * Chart and order go to this venue: those of the window's group, and the common ones when they show the same security.
     * The workspace does not tell the window itself about it.
     *
     * @param shown where the window's group is now, or null
     */
    static void take(FxWorkspace workspace, PanelState window, Instrument instrument, ListingId shown, Listing venue) {
        String group = window.selectionGroup();
        if (!venue.id().equals(shown)) workspace.execute(new WorkspaceCommand.SelectListing(group, venue, null, window.panelId()));
        if (group.equals(WorkspaceState.DEFAULT_GROUP)) return;
        boolean same = workspace.selection(WorkspaceState.DEFAULT_GROUP).filter(selection -> selection.instrument() != null
                && selection.instrument().id().equals(instrument.id()) && !venue.equals(selection.listing())).isPresent();
        if (same) workspace.execute(new WorkspaceCommand.SelectListing(WorkspaceState.DEFAULT_GROUP, venue, null, window.panelId()));
    }
}
