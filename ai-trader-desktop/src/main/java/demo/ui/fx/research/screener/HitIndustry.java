package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.sectors.SectorComparison;
import com.aresstack.aitrader.analysis.research.sectors.SectorText;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Industry of a screener hit and how far its day lies from the industry's, read from the sector
 * comparison. The figures are those of the sector board with its own date; nothing is computed from
 * the screener's columns, so the list and the sector view never disagree.
 *
 * @param industry name of the industry; empty when no board lists the stock
 * @param points   day return of the stock minus that of its industry in percentage points; null without a comparable pair
 * @param gap      the gap as text, e.g. "−3,5 PP", "k. A." when there is none, empty when no board lists the stock
 * @param detail   both returns, where the industry figure comes from and why a gap is missing; for the tooltip
 */
record HitIndustry(String industry, BigDecimal points, String gap, String detail) {
    static final HitIndustry NONE = new HitIndustry("", null, "", "");

    /** From the first board that lists the symbol; never contacts a source. */
    static HitIndustry of(SectorBoards boards, String symbol) {
        if (boards == null || symbol == null || symbol.isBlank()) return NONE;
        for (MarketUniverse universe : boards.universes()) {
            Optional<SectorBoard> board = boards.view(universe).current();
            Optional<SectorComparison.StockView> found = board.flatMap(current -> SectorComparison.stock(current, symbol, ReturnPeriod.DAY));
            if (found.isEmpty()) continue;
            SectorComparison.StockView view = found.get();
            BigDecimal points = view.vsIndustry().points().orElse(null);
            String stock = view.performance() == null ? SectorText.MISSING : SectorText.percent(view.performance().percent());
            String group = view.industry().value() == null ? SectorText.MISSING : SectorText.percent(view.industry().value().percent());
            String detail = "Aktie " + stock + " · Branche " + group + " (" + ReturnPeriod.DAY.label() + ", " + view.industry().origin().label() + ")"
                    + (points == null && !view.vsIndustry().reason().isEmpty() ? "\nKein Abstand: " + view.vsIndustry().reason() : "")
                    + "\nQuelle: " + board.get().source() + ", " + universe.label();
            return new HitIndustry(view.stock().industry(), points, SectorText.points(points), detail);
        }
        return NONE;
    }
}
