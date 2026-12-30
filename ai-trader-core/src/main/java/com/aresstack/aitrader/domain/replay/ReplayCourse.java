package com.aresstack.aitrader.domain.replay;

import java.util.List;
import java.util.Objects;

/**
 * The past of one security, day by day, oldest first.
 *
 * @param id         ISIN, or the id of an invented course
 * @param market     where it is at home, in words the user knows ("US-Börsen", "Xetra")
 * @param invented   true for the courses that come with the program
 * @param happenings what is known to have happened meanwhile; empty when nothing is
 */
public record ReplayCourse(String id, String name, String market, boolean invented, List<ReplayBar> bars,
                           List<ReplayHappening> happenings) {
    public ReplayCourse {
        Objects.requireNonNull(id, "id");
        name = name == null || name.isBlank() ? id : name.strip();
        market = market == null ? "" : market.strip();
        bars = List.copyOf(bars);
        happenings = happenings == null ? List.of() : List.copyOf(happenings);
    }

    public ReplayCourse(String id, String name, String market, boolean invented, List<ReplayBar> bars) {
        this(id, name, market, invented, bars, List.of());
    }

    public ReplayCourse withHappenings(List<ReplayHappening> known) {
        return new ReplayCourse(id, name, market, invented, bars, known);
    }

    public ReplayBar bar(int index) {
        return bars.get(index);
    }

    public int size() {
        return bars.size();
    }
}
