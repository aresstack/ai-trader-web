package demo.ui.fx.research.journal;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the trading journal: every trade with its reason and outcome. Register the window with
 * {@code setup.views().panel(PanelKind.JOURNAL, …)}; until then the program does not offer it.
 */
public final class JournalFeature {
    private JournalFeature() {
    }

    public static void install(ResearchSetup setup) {
        // The feature is built here; see docs/architecture/neue-fenster.md.
    }
}
