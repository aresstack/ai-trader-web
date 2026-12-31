package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.etf.FundCourse;
import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;

import java.util.List;

/** The stored days of a security and what the lists read from them, worked out when it is needed. */
final class Stored {
    static final Stored NONE = new Stored(null);

    private final StockFacts facts;
    private FundCourse course;

    private Stored(StockFacts facts) {
        this.facts = facts;
    }

    static Stored of(StockFacts facts) {
        return facts == null ? NONE : new Stored(facts);
    }

    /** Null while none are stored. */
    StockFacts facts() {
        return facts;
    }

    double week() {
        return facts == null ? Double.NaN : facts.change(StockFacts.WEEK, 0);
    }

    double month() {
        return course().change(Span.MONTH);
    }

    double year() {
        return course().change(Span.YEAR);
    }

    /** How far the price is below the highest one of the last twelve months, in percent. */
    double belowHigh() {
        return facts == null ? Double.NaN : facts.belowYearHigh();
    }

    /** The closes of the small line. */
    double[] line(LineSpan span) {
        return course().recent(span.closes());
    }

    private FundCourse course() {
        if (course == null) {
            int newest = facts == null ? 0 : facts.size() - 1;
            course = facts == null ? FundCourse.of(List.of()) : FundCourse.of(facts.size(), at -> facts.day(newest - at), at -> facts.close(newest - at));
        }
        return course;
    }
}
