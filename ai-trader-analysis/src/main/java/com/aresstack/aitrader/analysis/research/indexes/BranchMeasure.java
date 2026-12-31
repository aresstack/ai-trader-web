package com.aresstack.aitrader.analysis.research.indexes;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.indexes.BranchBoard;
import com.aresstack.aitrader.application.indexes.BranchBoard.Shelf;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * What a line of business is measured by at its home: the index that stands for it there, else a course computed from its
 * companies ({@link BranchCourse}), else nothing. Several indexes are never mixed: the one with the most companies counts, the
 * others stand beside it.
 *
 * @param shelf  the line of business with its indexes and companies
 * @param index  the official index it is measured by; null without one
 * @param course the computed one; null when there is an index, or when it cannot be computed
 * @param facts  the days of whichever it is; null without either
 * @param gap    why there is neither; null when there is one
 */
public record BranchMeasure(Shelf shelf, IndexEntry index, BranchCourse course, StockFacts facts, Gap gap) {
    /** Why nothing can be said about a line of business. */
    public enum Gap {
        /** No index, and too few companies among those whose prices are kept. */
        FEW,
        /** The days of its index or of its companies are not read yet. */
        UNREAD
    }

    /** An index without a price for longer than this is not computed any more. */
    private static final int STALE = 10;

    public BranchMeasure {
        Objects.requireNonNull(shelf, "shelf");
    }

    /**
     * @param indexes the stored days of an index by its ISIN; null for one without
     * @param home    the companies whose prices are kept at the home of the board; null while none are known
     */
    public static List<BranchMeasure> of(BranchBoard board, Function<String, StockFacts> indexes, MarketFacts home) {
        return board.shelves().stream().map(shelf -> of(shelf, indexes, home)).toList();
    }

    private static BranchMeasure of(Shelf shelf, Function<String, StockFacts> indexes, MarketFacts home) {
        for (IndexEntry index : shelf.own()) {
            StockFacts facts = indexes.apply(index.index().isin());
            if (facts != null && facts.size() > 1 && !stale(facts, home)) return new BranchMeasure(shelf, index, null, facts, null);
        }
        int kept = shelf.kept().size();
        if (home != null) {
            List<StockFacts> companies = shelf.companies().stream().filter(company -> shelf.kept().contains(company.isin()))
                    .flatMap(company -> home.find(company.isin()).stream()).toList();
            BranchCourse course = BranchCourse.of(shelf.name(), companies, kept, home).orElse(null);
            if (course != null) return new BranchMeasure(shelf, null, course, course.facts(), null);
        }
        return new BranchMeasure(shelf, null, null, null, shelf.own().isEmpty() && kept < BranchCourse.MINIMUM ? Gap.FEW : Gap.UNREAD);
    }

    private static boolean stale(StockFacts index, MarketFacts home) {
        return home != null && home.session() != null && index.session().isBefore(home.session().minusDays(STALE));
    }
}
