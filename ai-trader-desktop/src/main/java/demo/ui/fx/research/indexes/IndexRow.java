package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.briefing.Subject;

/** An index in the list. */
final class IndexRow extends Quoted {
    private IndexEntry entry;

    IndexRow(IndexEntry entry) {
        super(entry.index().isin(), entry.name(), () -> Subject.INDEXES);
        this.entry = entry;
    }

    @Override String type() {
        return "Index";
    }

    /** Its places, its lines of business and the companies in it. */
    IndexEntry entry() {
        return entry;
    }

    void entry(IndexEntry newer) {
        entry = newer;
    }
}
