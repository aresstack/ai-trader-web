package demo.ui.fx.research.lab;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the research advisor's workbench. Register the window with
 * {@code setup.views().panel(PanelKind.LAB, …)}; until then the program does not offer it.
 */
public final class LabFeature {
    private LabFeature() {
    }

    public static void install(ResearchSetup setup) {
        // The feature is built here; see docs/architecture/neue-fenster.md.
    }
}
