package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Optional;

/**
 * Industry of a hit from an imported list and how far its day lies from that of its sector, taken from the same state of the
 * market as the windows about sectors, so they never disagree.
 *
 * @param industry name of the industry, or of the sector without one; empty when no market knows the share
 * @param points   change of the share on the last day minus that of its sector in percentage points; null when unknown
 * @param gap      the same as text, e.g. "−3,5", empty when unknown
 * @param detail   both changes, for the tooltip
 */
record HitIndustry(String industry, BigDecimal points, String gap, String detail) {
    static final HitIndustry NONE = new HitIndustry("", null, "", "");

    /** From the first index that lists the ticker; never contacts a source. */
    static HitIndustry of(StockDesk desk, String symbol) {
        Optional<StockDesk.Place> found = desk == null ? Optional.empty() : desk.byTicker(symbol);
        if (found.isEmpty()) return NONE;
        MarketFacts market = found.get().market();
        StockFacts stock = found.get().stock();
        String sector = stock.sector().map(Sector::label).orElse("");
        String industry = stock.industry().isBlank() ? sector : stock.industry();
        double own = market.change(stock, 1, 0), group = market.sectorChange(stock, 1, 0);
        if (sector.isEmpty() || Double.isNaN(own) || Double.isNaN(group)) return new HitIndustry(industry, null, "", "");
        return new HitIndustry(industry, BigDecimal.valueOf(own - group).setScale(2, RoundingMode.HALF_UP), signed(own - group),
                "Aktie " + signed(own) + " %, Branche " + sector + " " + signed(group) + " % am letzten Handelstag in " + market.label());
    }

    private static String signed(double value) {
        String text = String.format(Locale.GERMANY, "%.1f", Math.abs(value));
        return (text.equals("0,0") ? "" : value < 0 ? "−" : "+") + text;
    }
}
