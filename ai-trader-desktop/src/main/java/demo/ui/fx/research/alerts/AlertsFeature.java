package demo.ui.fx.research.alerts;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of alarms on prices, moves, indicators, news and dates, and of showing notices to the user. Register the window with
 * {@code setup.views().panel(PanelKind.ALERTS, …)}; until then the program does not offer it.
 */
public final class AlertsFeature {
    private AlertsFeature() {
    }

    public static void install(ResearchSetup setup) {
        // The feature is built here; see docs/architecture/neue-fenster.md.
    }
}
