package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.adapter.demo.app.DemoPortraits;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.DemoMode;
import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the one-page view of a security: name, price and small chart, below it a card for every question a
 * private investor asks. Without it the stacked sections of the other packages are shown in its place.
 *
 * <p>Offers {@link SecurityNotes} to every window: what the user and the advisors wrote about a security.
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
        desk.start();
        setup.views().panel(PanelKind.STOCK_BRIEFING, (state, context, workspace) -> new BriefingPanel(desk, state, workspace));
    }
}
