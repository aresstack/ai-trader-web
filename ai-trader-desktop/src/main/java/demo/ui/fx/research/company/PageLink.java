package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.research.briefing.BriefingDesk;

/**
 * The window as a tab and all its parts know it. The tab can be taken out into another window; it is this link that is turned
 * then, and nothing in the tab has to know.
 */
final class PageLink implements CompanyPage {
    private CompanyWindow window;

    PageLink(CompanyWindow window) {
        this.window = window;
    }

    /** The window the tab stands in now. */
    CompanyWindow window() {
        return window;
    }

    void leadTo(CompanyWindow next) {
        window = next;
    }

    @Override public BriefingDesk desk() {
        return window.desk();
    }

    @Override public PageCurrency currency() {
        return window.currency();
    }

    @Override public void open(PanelKind kind) {
        window.open(kind);
    }

    @Override public void go(String code, String name) {
        window.go(code, name);
    }

    @Override public void go(Instrument instrument) {
        window.go(instrument);
    }

    @Override public boolean quarters() {
        return window.quarters();
    }

    @Override public void quarters(boolean wanted) {
        window.quarters(wanted);
    }
}
