package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.research.sectors.MarketFocus;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.SectorBoardPort;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;

import java.util.Optional;

/**
 * Where the other packages plug into the market overview. Each method has a fixed signature; the
 * package that owns the feature replaces the body, so nobody has to touch the composition root
 * or the views here. A body may throw: the overview then shows a hint in that one place and
 * everything else keeps working.
 */
public final class MarketSeams {
    private MarketSeams() {
    }

    /**
     * The automatic source of sectors, industries and stocks (Finviz adapter). Empty until one is
     * connected; the overview then offers the table import and the example data.
     */
    public static Optional<SectorBoardPort> liveSource(DesktopContext context) {
        return Optional.empty();
    }

    /** The current hits of the active screener profile (S6); they are outlined on the map and marked in the lists. */
    public static ScreenerHits screenerHits(DesktopContext context) {
        return ScreenerHits.none();
    }

    /** The next known event per symbol from the event calendar (S8). */
    public static UpcomingEvents events(DesktopContext context) {
        return UpcomingEvents.none();
    }

    /** The event calendar as a section of the overview (S8). */
    public static Optional<MarketSection> calendar(DesktopContext context, FxWorkspace workspace, MarketFocus focus) {
        return Optional.empty();
    }

    /** The screener as a section of the overview (S6). */
    public static Optional<MarketSection> screener(DesktopContext context, FxWorkspace workspace, MarketFocus focus) {
        return Optional.empty();
    }
}
