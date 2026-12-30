package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.domain.replay.ReplayBar;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayHappening;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The daily prices the application has on disk anyway, of every index it knows the members of.
 * Nothing is ever read from the broker here.
 */
public final class StoredCourses implements ReplayLibrary {
    /** What is known to have happened to a company. */
    @FunctionalInterface
    public interface Happenings {
        List<ReplayHappening> of(String isin, LocalDate from, LocalDate to);
    }

    /** With fewer days there is no room for a past and what followed. */
    private static final int SHORTEST = ReplayCase.SHORTEST_HISTORY + 60;

    private final Supplier<Optional<DailyHistory>> history;
    private final Supplier<List<HistoryGroup>> groups;
    private final Happenings happenings;
    private final Clock clock;

    /** @param groups the markets whose members may come up; a share in several of them counts once */
    public StoredCourses(Supplier<Optional<DailyHistory>> history, Supplier<List<HistoryGroup>> groups, Happenings happenings, Clock clock) {
        this.history = history;
        this.groups = groups;
        this.happenings = happenings;
        this.clock = clock;
    }

    @Override public List<Entry> entries() {
        if (history.get().isEmpty()) return List.of();
        return members().values().stream().map(member -> new Entry(member.isin(), member.name())).toList();
    }

    @Override public Optional<ReplayCourse> course(Entry entry) {
        HistoryGroup.Member member = members().get(entry.id());
        Optional<DailyHistory> store = history.get();
        if (member == null || store.isEmpty()) return Optional.empty();
        // A listing abroad trades a few hundred shares a day; its candles and its turnover teach nothing.
        return store.get().stored(member.isin(), member.market()).filter(DailySeries::homeListing)
                .map(series -> course(member, series)).filter(course -> course.size() >= SHORTEST);
    }

    private ReplayCourse course(HistoryGroup.Member member, DailySeries series) {
        LocalDate today = LocalDate.now(clock.withZone(member.market().zone()));
        List<ReplayBar> bars = new ArrayList<>(series.bars().size());
        for (DailyBar bar : series.bars()) {
            double open = bar.open().doubleValue(), high = bar.high().doubleValue(), low = bar.low().doubleValue(), close = bar.close().doubleValue();
            // The running day is not over yet, and a day without a price is none.
            if (!bar.session().isBefore(today) || !(open > 0 && high > 0 && low > 0 && close > 0)) continue;
            bars.add(new ReplayBar(bar.session(), open, high, low, close, bar.volume() == null ? 0 : bar.volume().doubleValue()));
        }
        return new ReplayCourse(member.isin(), member.name(), member.market().label(), false, bars);
    }

    @Override public List<ReplayHappening> happenings(ReplayCourse course, LocalDate from, LocalDate to) {
        return happenings.of(course.id(), from, to);
    }

    private Map<String, HistoryGroup.Member> members() {
        Map<String, HistoryGroup.Member> members = new LinkedHashMap<>();
        for (HistoryGroup group : groups.get()) for (HistoryGroup.Member member : group.members()) members.putIfAbsent(member.isin(), member);
        return members;
    }
}
