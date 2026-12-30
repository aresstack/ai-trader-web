package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** The best ideas of the day, three at most, or the plain word that nothing suggests itself. */
public final class IdeasCard implements TodayCard {
    public static final String KEY = "ideas";
    private static final int MOST = 3;
    private static final int WATCHED = 2;

    /** What the ideas say right now. */
    public record Ideas(IdeaBoard board, boolean running) {
    }

    private final Supplier<Optional<Ideas>> ideas;
    private final TodayInstruments instruments;

    /** @param ideas empty while the program has no such service */
    public IdeasCard(Supplier<Optional<Ideas>> ideas, TodayInstruments instruments) {
        this.ideas = Objects.requireNonNull(ideas, "ideas");
        this.instruments = Objects.requireNonNull(instruments, "instruments");
    }

    public static Ideas of(TradeIdeas service) {
        return new Ideas(service.board(), service.progress().running());
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Ideen"; }
    @Override public String meaning() { return IdeaText.MEANING; }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.IDEAS); }

    @Override public int rank(DayPhase phase) {
        return switch (phase) {
            case MORNING -> 20;
            case TRADING -> 60;
            case EVENING -> 50;
            case WEEKEND -> 30;
        };
    }

    @Override public TodayContent load(TodayMoment moment) {
        Ideas now = ideas.get().orElse(null);
        if (now == null) return TodayContent.NOTHING;
        IdeaBoard board = now.board();
        if (!board.computed()) return now.running() ? TodayContent.PENDING : TodayContent.NOTHING;
        List<TodayLine> lines = new ArrayList<>();
        board.buy().stream().map(IdeaEntry::idea).limit(MOST).map(this::line).forEach(lines::add);
        if (!lines.isEmpty()) return TodayContent.of(lines);
        if (board.watch().isEmpty()) return TodayContent.nothing("Heute nichts, was sich aufdrängt.");
        lines.add(TodayLine.of("none", "Heute nichts, was sich aufdrängt.").to(target()));
        board.watch().stream().limit(WATCHED).map(this::line).forEach(lines::add);
        return TodayContent.of(lines);
    }

    private TodayLine line(TradeIdea idea) {
        return TodayLine.of(idea.id(), TodayText.name(idea.security().name())).note(idea.summary())
                .detail(idea.summary() + "\n" + IdeaText.odds(idea.levels()) + ", gedacht für " + idea.horizon().phrase() + ".\nDieselbe Regel früher: "
                        + IdeaText.brief(idea.record()) + ".")
                .to(about(TodayTarget.in(PanelKind.IDEAS, idea.id()), idea.security()));
    }

    private TodayLine line(WatchIdea watch) {
        return TodayLine.of("watch-" + watch.security().key(), TodayText.name(watch.security().name())).note(IdeaText.condition(watch))
                .detail(watch.summary()).to(about(TodayTarget.window(PanelKind.IDEAS), watch.security()));
    }

    /** The broker's security joins as soon as it is found, so that the actions of a right click are there. */
    private TodayTarget about(TodayTarget target, IdeaSecurity security) {
        return instruments.byIds(List.of(security.key())).get().map(found -> target.about(found.instrument(), found.listing())).orElse(target);
    }
}
