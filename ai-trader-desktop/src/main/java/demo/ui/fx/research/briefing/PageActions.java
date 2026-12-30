package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;

/** What a card can ask the page it stands on for. */
interface PageActions {
    BriefingDesk desk();

    /** The one currency all prices of the page are told in: that of the price in its head. */
    PageCurrency currency();

    /** Opens the window that says more about the company of this page. */
    void open(PanelKind kind);

    /** Shows another security in this window; it is looked up at the broker first. */
    void go(String isin, String name);

    /** Shows a security in this window of which only the broker's id is known, e.g. one in the depot. */
    void go(String instrumentId);

    void go(Instrument instrument);

    /**
     * Opens a report: the broker's in the news window, everybody else's in the browser.
     *
     * @param url address at the publisher; empty for a report of the broker
     */
    void read(String newsId, String url);

    void hide(BriefingCard card);

    /** Moves a card by one place, -1 to the front. */
    void step(BriefingCard card, int step);

    /** Puts a card directly before another one; null moves it to the end. */
    void move(BriefingCard card, BriefingCard before);
}
