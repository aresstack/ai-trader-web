package demo.ui.fx.watchlist;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the watchlist that thinks along: provides the {@link WatchDesk} all watchlist windows share. Other parts of
 * the program add their reasons for a look through {@link com.aresstack.aitrader.application.watchlist.WatchHints}, see
 * docs/oberflaeche/watchlist.md.
 */
public final class WatchlistFeature {
    private WatchlistFeature() {
    }

    public static void install(ResearchSetup setup) {
        setup.services().provide(WatchDesk.class, WatchDesk.of(setup));
    }
}
