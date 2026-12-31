package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BusinessTrend;
import com.aresstack.aitrader.application.briefing.CompanyFacts;
import com.aresstack.aitrader.application.briefing.DividendYears;
import com.aresstack.aitrader.application.briefing.Expectations;
import com.aresstack.aitrader.application.briefing.FigureTable;
import com.aresstack.aitrader.application.briefing.PriceSpans;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.domain.Instrument;

import java.util.Set;

/**
 * Everything the tabs say about one security, worked out in the background from what is known about it.
 *
 * @param balance   what the company has reported, by years
 * @param quarters  the same by quarters; empty for a company that reports only once a year
 * @param customers the tabs whose content the source shows only to its customers after a login
 * @param unread    the tabs whose content nobody has asked for so far, or not with success
 */
record CompanyAnswers(StockBriefing briefing, CompanyFacts facts, BusinessTrend business, FigureTable balance, FigureTable quarters, Expectations expectations, DividendYears dividends,
                      PriceSpans spans, Set<CompanyTab> customers, Set<CompanyTab> unread) {
    /** What kind of security the answers are about. */
    SecurityForm form() {
        return briefing.subject().form();
    }

    /** The ISIN of the company; empty when there is none. */
    String isin() {
        Instrument company = briefing.subject().company();
        return company == null ? "" : company.isin().strip();
    }

    /** Where the company's figures come from. */
    TabContent.Origin figuresFrom() {
        return briefing.figures().latest().map(latest -> new TabContent.Origin(latest.collectedAt(), latest.source(), latest.sourceUrl())).orElse(TabContent.Origin.NONE);
    }
}
