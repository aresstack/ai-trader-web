package demo.ui.fx.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import demo.ui.fx.research.etf.EtfDesk.Fund;

/**
 * Which funds of a list are wanted. What nobody knows about a fund never hides it.
 *
 * @param distribution UNKNOWN for both kinds
 * @param charges      the most it may cost in percent a year; NaN for any
 * @param size         the least assets in millions of euros; NaN for any
 * @param swap         whether the index is followed by a swap
 * @param company      empty for any
 */
record FundFilter(Distribution distribution, double charges, double size, Swap swap, String company) {
    enum Swap { ANY, WITHOUT, ONLY }

    static final FundFilter NONE = new FundFilter(Distribution.UNKNOWN, Double.NaN, Double.NaN, Swap.ANY, "");

    boolean fits(Fund fund) {
        Distribution pays = fund.about().distribution();
        Replication follows = fund.about().replication();
        return (distribution == Distribution.UNKNOWN || pays == Distribution.UNKNOWN || pays == distribution)
                && !(fund.charges() > charges) && !(fund.size() < size * 1_000_000)
                && (swap == Swap.ANY || follows == Replication.UNKNOWN || follows == Replication.SYNTHETIC == (swap == Swap.ONLY))
                && (company.isEmpty() || fund.about().company().map(company::equals).orElse(true));
    }

    /** Whether anything but the distribution is asked for. */
    boolean narrowed() {
        return !Double.isNaN(charges) || !Double.isNaN(size) || swap != Swap.ANY || !company.isEmpty();
    }

    FundFilter paying(Distribution next) {
        return new FundFilter(next, charges, size, swap, company);
    }

    /** Only the distribution is left. */
    FundFilter wide() {
        return NONE.paying(distribution);
    }
}
