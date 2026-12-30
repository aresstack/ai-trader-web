package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.SecurityNotes;
import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the one-page view of a stock, in place of the stacked sections. Register the page with
 * {@code setup.views().panel(PanelKind.STOCK_BRIEFING, …)}; until then the stacked sections are shown.
 *
 * <p>Offers {@link SecurityNotes} to every window: what the user and the advisors wrote about a security.
 */
public final class BriefingFeature {
    private BriefingFeature() {
    }

    public static void install(ResearchSetup setup) {
        BriefingFiles files = new BriefingFiles(setup.folder("briefing"), setup.context().worker());
        setup.services().provide(SecurityNotes.class, new SecurityNotes(files.notes(), setup.environment().clock()));
    }
}
