package demo.ui.fx.search;

import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.domain.Instrument;

import java.util.ArrayList;
import java.util.List;

/** One row of the hits: a security, or something the program itself has to offer. */
sealed interface HitRow {
    /** Of a word such as "Chart" more things have the name than anyone wants to see before the securities. */
    int MOST_ON_TOP = 3;

    record Security(Instrument instrument) implements HitRow {
    }

    record Program(ProgramEntry entry) implements HitRow {
    }

    /**
     * Securities and what the program offers in one list. What has exactly the name that was typed stands on top,
     * only a security that is meant without a doubt comes before it; everything else the program offers stands below
     * the securities. What merely looks alike is listed when there is no security at all.
     *
     * @param meant the security nobody can doubt; null when there is none
     */
    static List<HitRow> join(List<Instrument> securities, Instrument meant, List<ProgramSearch.Hit> program) {
        List<HitRow> rows = new ArrayList<>();
        securities.forEach(security -> rows.add(new Security(security)));
        int top = meant == null ? 0 : securities.indexOf(meant) + 1;
        int below = top + MOST_ON_TOP;
        for (ProgramSearch.Hit hit : program) {
            if (hit.closeness() == ProgramSearch.Closeness.GUESS && !securities.isEmpty()) continue;
            if (hit.exact() && top < below) rows.add(top++, new Program(hit.entry()));
            else rows.add(new Program(hit.entry()));
        }
        return rows;
    }

    static List<Instrument> securities(List<HitRow> rows) {
        return rows.stream().filter(Security.class::isInstance).map(row -> ((Security) row).instrument()).toList();
    }
}
