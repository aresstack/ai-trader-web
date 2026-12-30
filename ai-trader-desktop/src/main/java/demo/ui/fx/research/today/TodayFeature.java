package demo.ui.fx.research.today;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the start page „Heute“: the day on one page. Register the window with
 * {@code setup.views().panel(PanelKind.TODAY, …)}; until then the program does not offer it.
 */
public final class TodayFeature {
    private TodayFeature() {
    }

    public static void install(ResearchSetup setup) {
        // The feature is built here; see docs/architecture/neue-fenster.md.
    }
}
