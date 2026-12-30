package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.FundCourse;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.research.etf.EtfDesk.Fund;
import demo.ui.fx.research.etf.FundFilter.Swap;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FundFilterTest {
    private static Fund fund(String name, String charges, String millions, Distribution distribution, Replication replication) {
        return new Fund(new EtfFund("DEMO00000011", name, null, "", distribution, replication, charges == null ? null : new BigDecimal(charges),
                millions == null ? null : Money.eur(millions + "000000"), null), null, FundCourse.of(List.of()));
    }

    private static FundFilter filter(double charges, double size, Swap swap, String company) {
        return new FundFilter(Distribution.UNKNOWN, charges, size, swap, company);
    }

    @Test void eachConditionLeavesOutWhatIsKnownNotToFit() {
        Fund cheap = fund("iShares Demo", "0.20", "500", Distribution.ACCUMULATING, Replication.PHYSICAL), dear = fund("Amundi Demo", "0.45", "90", Distribution.DISTRIBUTING, Replication.SYNTHETIC);
        assertTrue(FundFilter.NONE.fits(cheap) && FundFilter.NONE.fits(dear));
        assertEquals(List.of(true, false), List.of(filter(0.2, Double.NaN, Swap.ANY, "").fits(cheap), filter(0.2, Double.NaN, Swap.ANY, "").fits(dear)));
        assertEquals(List.of(true, false), List.of(filter(Double.NaN, 500, Swap.ANY, "").fits(cheap), filter(Double.NaN, 500, Swap.ANY, "").fits(dear)));
        assertEquals(List.of(true, false), List.of(filter(Double.NaN, Double.NaN, Swap.WITHOUT, "").fits(cheap), filter(Double.NaN, Double.NaN, Swap.WITHOUT, "").fits(dear)));
        assertEquals(List.of(false, true), List.of(filter(Double.NaN, Double.NaN, Swap.ONLY, "").fits(cheap), filter(Double.NaN, Double.NaN, Swap.ONLY, "").fits(dear)));
        assertEquals(List.of(false, true), List.of(filter(Double.NaN, Double.NaN, Swap.ANY, "Amundi").fits(cheap), filter(Double.NaN, Double.NaN, Swap.ANY, "Amundi").fits(dear)));
        assertEquals(List.of(false, true), List.of(FundFilter.NONE.paying(Distribution.DISTRIBUTING).fits(cheap), FundFilter.NONE.paying(Distribution.DISTRIBUTING).fits(dear)));
    }

    @Test void whatNobodyKnowsHidesNoFund() {
        Fund unknown = fund("Beispiel", null, null, Distribution.UNKNOWN, Replication.UNKNOWN);
        assertTrue(new FundFilter(Distribution.DISTRIBUTING, 0.1, 10_000, Swap.WITHOUT, "Amundi").fits(unknown));
    }

    @Test void switchingTheFiltersOffLeavesTheDistribution() {
        FundFilter both = new FundFilter(Distribution.DISTRIBUTING, 0.2, Double.NaN, Swap.ANY, "");
        assertTrue(both.narrowed());
        assertFalse(both.wide().narrowed());
        assertEquals(Distribution.DISTRIBUTING, both.wide().distribution());
    }
}
