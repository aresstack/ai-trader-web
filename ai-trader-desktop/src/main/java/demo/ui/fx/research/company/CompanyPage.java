package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.research.briefing.BriefingDesk;

/** What a tab can ask its window for. */
interface CompanyPage {
    BriefingDesk desk();

    /** The one currency all prices of the window are told in: that of the price at the user's venue. */
    PageCurrency currency();

    /** Opens another window about the company shown here. */
    void open(PanelKind kind);

    /** Shows another security in this window; it is looked up at the broker first. */
    void go(String code, String name);

    void go(Instrument instrument);

    /** Whether the user wants the balance sheet by quarters where a company reports them. Every window remembers its own answer. */
    boolean quarters();

    void quarters(boolean wanted);
}
