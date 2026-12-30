package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.insider.InsiderDeals;
import com.aresstack.aitrader.application.insider.InsiderRow;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.domain.Instrument;

import java.util.List;

/**
 * What is known of the insiders of one company, worked out in the background.
 *
 * @param result what the source has told so far, under which symbol and how its last round went
 * @param deals  its reports as deals
 * @param rows   the deals next to what the price has done since, the newest first
 */
record InsiderAnswers(StockBriefing briefing, InsiderTrades.Result result, InsiderDeals deals, List<InsiderRow> rows) {
    /** The share whose insiders these are; null for a security without one. */
    Instrument company() {
        return briefing.subject().company();
    }
}
