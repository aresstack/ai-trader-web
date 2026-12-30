package demo.ui.fx.research.pullback;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the pullback radar: stocks that fell, why, and what followed similar falls. Register the window with
 * {@code setup.views().panel(PanelKind.PULLBACKS, …)}; until then the program does not offer it.
 */
public final class PullbackFeature {
    private PullbackFeature() {
    }

    public static void install(ResearchSetup setup) {
        // The feature is built here; see docs/architecture/neue-fenster.md.
    }
}
