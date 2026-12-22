package demo.ui.fx.research.news;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the feature "S9 und S12: internationale Nachrichten und Insidergeschäfte". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 */
public final class NewsFeature {
    private NewsFeature() {
    }

    public static void install(ResearchSetup setup) {
        // nothing installed yet
    }
}
