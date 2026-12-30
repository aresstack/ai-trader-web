package demo.ui.fx.research.briefing;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the one-page view of a stock, in place of the stacked sections. Register the page with
 * {@code setup.views().panel(PanelKind.STOCK_BRIEFING, …)}; until then the stacked sections are shown.
 */
public final class BriefingFeature {
    private BriefingFeature() {
    }

    public static void install(ResearchSetup setup) {
        // The feature is built here; see docs/architecture/neue-fenster.md.
    }
}
