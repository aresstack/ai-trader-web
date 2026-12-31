package demo.ui.fx.watchlist;

import com.aresstack.aitrader.adapter.local.watchlist.JsonWatchMemory;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.watchlist.tools.WatchTools;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.ActiveDesk;

import java.util.List;

/**
 * Entry point of the watchlist that thinks along: provides the {@link WatchDesk} all watchlist windows share, and the tools with
 * which the advisors read and fill the lists. Other parts of the program add their reasons for a look through {@link com.aresstack.aitrader.application.watchlist.WatchHints}, see
 * docs/oberflaeche/watchlist.md.
 */
public final class WatchlistFeature {
    private WatchlistFeature() {
    }

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        services.provide(WatchDesk.class, WatchDesk.of(setup));
        Stars stars = new Stars(setup.context(), JsonWatchMemory.standard(setup.folder("watchlist").resolve("standard.json")));
        services.provide(Stars.class, stars);
        if (stars.available()) new WatchTools(new ToolWorld(setup.context()), setup.context().worker()).register(setup.tools());
        services.find(InstrumentActions.class).ifPresent(actions -> actions.register("watchlist", 400, target -> services.find(ActiveDesk.class)
                .map(desk -> List.of(stars.entry(desk.get(), InstrumentTransfer.of(target.instrument(), target.listing())))).orElse(List.of())));
    }
}
