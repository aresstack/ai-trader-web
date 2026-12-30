package demo.ui.fx.research.ideas;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the trading ideas: what could be bought or sold right now, and how earlier ideas turned out. Register the window with
 * {@code setup.views().panel(PanelKind.IDEAS, …)}; until then the program does not offer it.
 */
public final class IdeasFeature {
    private IdeasFeature() {
    }

    public static void install(ResearchSetup setup) {
        // The feature is built here; see docs/architecture/neue-fenster.md.
    }
}
