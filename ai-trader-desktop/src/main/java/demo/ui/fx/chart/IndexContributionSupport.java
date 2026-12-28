package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.contribution.IndexContributions;
import com.aresstack.aitrader.analysis.contribution.MemberSeries;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketIndex;

import java.util.Optional;

/** What a chart window needs to show the members of an index under its chart. */
public interface IndexContributionSupport {
    /** The index of the catalog the instrument stands for, if it is one. May read stored data; call off the FX thread. */
    Optional<MarketIndex> indexOf(Instrument instrument);

    IndexContributions service();

    /** Why the index has no weights right now, in plain words; empty when it has some or nothing is known. */
    default String weightsNote(String indexIsin) {
        return "";
    }

    /** True while data the weights need is still being collected by itself: asking again later is worthwhile. */
    default boolean weightsPending() {
        return false;
    }

    /** Open the member's own chart with the same range and interval. Called on the FX thread. */
    void openMember(MemberSeries member, ChartRange range, AggregationPeriod period);
}
