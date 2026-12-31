package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.adapter.demo.app.DemoPortraits;
import com.aresstack.aitrader.application.analysts.RatingWeight;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.DemoMode;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.company.CompanyWindow;
import demo.ui.fx.research.company.InsiderSettings;
import demo.ui.fx.research.company.InsiderWindow;
import demo.ui.fx.research.company.RatingSettings;

/**
 * Entry point of the one-page view of a security: name, price and small chart, below it a card for every question a
 * private investor asks. Without it the stacked sections of the other packages are shown in its place. Whoever wants to
 * know more about the company finds all of it in the window "Unternehmen", and what its insiders do in the window
 * "Insidergeschäfte". Both live on the same knowledge.
 *
 * <p>Offers {@link SecurityNotes} to every window: what the user and the advisors wrote about a security, and
 * {@link RatingWeight}: from when on a rating of an analyst says little.
 */
public final class BriefingFeature {
    private BriefingFeature() {
    }

    public static void install(ResearchSetup setup) {
        BriefingFiles files = new BriefingFiles(setup.folder("briefing"), setup.context().worker());
        SecurityNotes notes = new SecurityNotes(files.notes(), setup.environment().clock());
        setup.services().provide(SecurityNotes.class, notes);
        CompanyDirectory companies = DemoMode.active() ? DemoPortraits.directory().and(CompanyDirectory.bundled()) : CompanyDirectory.bundled();
        BriefingDesk desk = new BriefingDesk(setup.context(), setup.environment().clock(), files, companies, notes);
        setup.services().provide(BriefingDesk.class, desk);
        desk.start();
        RatingSettings ratings = new RatingSettings(setup.folder("briefing"), setup.context().worker());
        setup.services().provide(RatingWeight.class, ratings.weight());
        setup.views().panel(PanelKind.STOCK_BRIEFING, (state, context, workspace) -> new BriefingPanel(desk, state, workspace));
        setup.views().panel(PanelKind.COMPANY, (state, context, workspace) -> new CompanyWindow(desk, state, workspace, ratings));
        InsiderSettings insiders = new InsiderSettings(setup.folder("briefing"), setup.context().worker());
        setup.views().panel(PanelKind.INSIDER_TRADES, (state, context, workspace) -> new InsiderWindow(desk, state, insiders));
    }
}
