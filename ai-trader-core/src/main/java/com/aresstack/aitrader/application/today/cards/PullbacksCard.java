package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayLine.Course;
import com.aresstack.aitrader.application.today.TodayLine.Trend;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** The five fallen shares that deserve a second look, each with the reason of its fall. */
public final class PullbacksCard implements TodayCard {
    public static final String KEY = "pullbacks";
    private static final int MOST = 5;
    /** So many falls are looked at to find the interesting ones. */
    private static final int LOOKED = 40;

    private final Supplier<Optional<PullbackRadar>> radar;

    /** @param radar empty while the program has no such service */
    public PullbacksCard(Supplier<Optional<PullbackRadar>> radar) {
        this.radar = Objects.requireNonNull(radar, "radar");
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Stark gefallen"; }
    @Override public String meaning() {
        return "Aktien, die gefallen sind und einen zweiten Blick lohnen: bekannter Grund, der Fall beruhigt sich, und nach ähnlichen Fällen erholte sich der Kurs. Keine Empfehlung.";
    }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.PULLBACKS); }

    @Override public int rank(DayPhase phase) {
        return switch (phase) {
            case MORNING -> 25;
            case TRADING -> 35;
            case EVENING -> 25;
            case WEEKEND -> 25;
        };
    }

    @Override public TodayContent load(TodayMoment moment) {
        PullbackRadar service = radar.get().orElse(null);
        if (service == null) return TodayContent.NOTHING;
        PullbackUniverse universe = PullbackUniverse.byClock(moment.now());
        PullbackSpan span = moment.weekend() ? PullbackSpan.WEEK : PullbackSpan.TODAY;
        PullbackList list = service.list(universe, span, LOOKED);
        if (list.progress().state() == PullbackList.State.UNKNOWN) return TodayContent.NOTHING;
        // A dip of one percent is an ordinary day, not a fall.
        double fallen = moment.weekend() ? -4 : -2;
        List<TodayLine> lines = list.interesting(LOOKED).stream().filter(row -> row.drop().percent() <= fallen).limit(MOST).map(row -> line(row)).toList();
        String where = universe.equals(PullbackUniverse.USA) ? " in den USA" : universe.single() ? " im " + universe.label() : " in " + universe.label();
        String title = "Stark gefallen" + where + (moment.weekend() ? ", diese Woche" : "");
        // Right after the connection the radar has not noticed it yet.
        boolean pending = !list.progress().settled() || list.progress().state() == PullbackList.State.OFFLINE;
        if (!lines.isEmpty()) return TodayContent.of(lines).titled(title).pending(pending);
        if (pending) return TodayContent.PENDING.titled(title);
        return list.day() == null ? TodayContent.NOTHING : TodayContent.nothing("Nichts ist stark gefallen.").titled(title);
    }

    /** The prices of the day are the broker's; without them the falls of the last visit stay. */
    @Override public boolean needsBroker() {
        return true;
    }

    private static TodayLine line(Pullback row) {
        List<String> detail = new ArrayList<>();
        detail.add(row.stock().name() + ": " + PullbackText.way(row.drop(), row.stock().currency()) + " " + row.span().phrase());
        if (!row.finding().brief().isEmpty()) detail.add(TodayText.capital(row.finding().brief()));
        if (row.parts() != null) detail.add(PullbackText.parts(row.parts()));
        if (row.cases() != null && row.cases().enough()) detail.add("Nach ähnlichen Fällen: " + PullbackText.brief(row.cases()) + " nach 20 Handelstagen");
        if (row.verdict() != null) detail.add(TodayText.capital(row.verdict().text()));
        return TodayLine.of(row.isin(), TodayText.name(row.stock().name())).note(row.finding().brief())
                .value(TodayText.price(BigDecimal.valueOf(row.drop().price()), row.stock().currency()))
                .change(TodayText.percent(row.drop().percent()), Trend.of(row.drop().percent())).course(course(row.line())).detail(String.join("\n", detail))
                .to(TodayTarget.in(PanelKind.PULLBACKS, row.isin()).about(row.stock().instrument(), row.stock().listing()));
    }

    /** The closes of the last weeks, evenly spaced. */
    private static Course course(List<Double> closes) {
        if (closes.size() < 2) return null;
        List<Double> places = new ArrayList<>();
        for (int i = 0; i < closes.size(); i++) places.add(i / (double) (closes.size() - 1));
        return new Course(places, closes, null);
    }

    @Override public Duration every(DayPhase phase) {
        return Duration.ofSeconds(phase == DayPhase.WEEKEND ? 60 : 15);
    }
}
