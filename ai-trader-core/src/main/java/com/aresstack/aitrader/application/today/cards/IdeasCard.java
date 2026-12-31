package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.ideas.IdeaSchedule;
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
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The best ideas of the day, three at most, or the plain word that nothing suggests itself. Below them stands what the
 * same rules say about the user's own positions, but only where something is to be done. What is worth watching comes
 * in between when there is no idea, or room for it.
 */
public final class IdeasCard implements TodayCard {
    public static final String KEY = "ideas";
    private static final int MOST = 3;
    private static final int WATCHED = 2;
    private static final int DETAILED = 6;
    private static final String NOTHING = "Heute nichts, was sich aufdrängt.", NOTHING_YET = "Noch nichts, was sich aufdrängt.";
    /** Advice that asks for a decision; to keep something is no news. */
    private static final Set<PositionAdvice.Action> PRESSING = Set.of(PositionAdvice.Action.EXIT, PositionAdvice.Action.TAKE_PARTIAL, PositionAdvice.Action.SWITCH);

    /**
     * What the ideas say right now.
     *
     * @param running   a run is under way
     * @param missing   what is still missing before the ideas rest on everything there is, as the end of a sentence; empty when nothing is
     * @param preferred what the user buys most of the time; the figures of an idea are those of such a product
     */
    public record Ideas(IdeaBoard board, boolean running, String missing, TraderProfile.Product preferred) {
    }

    private final Supplier<Optional<Ideas>> ideas;
    private final TodayInstruments instruments;

    /** @param ideas empty while the program has no such service */
    public IdeasCard(Supplier<Optional<Ideas>> ideas, TodayInstruments instruments) {
        this.ideas = Objects.requireNonNull(ideas, "ideas");
        this.instruments = Objects.requireNonNull(instruments, "instruments");
    }

    public static Ideas of(TradeIdeas service, String missing, TraderProfile.Product preferred) {
        return new Ideas(service.board(), service.progress().running(), missing, preferred);
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Ideen"; }
    @Override public String meaning() { return IdeaText.MEANING; }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.IDEAS); }
    /** Nothing has to be fetched for it, and what the user puts aside or buys in another window leaves the page soon. */
    @Override public Duration every(DayPhase phase) { return Duration.ofSeconds(5); }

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
        // While a run is due or at it, or prices are still loaded or measured, nobody can say for good that there is nothing.
        boolean due = IdeaSchedule.due(board.computedAt(), moment.now());
        boolean open = due || now.running() || !now.missing().isEmpty();
        String missing = now.missing().isEmpty() ? "" : TodayText.capital(now.missing()) + ".";
        List<TodayLine> lines = new ArrayList<>();
        board.buy().stream().map(IdeaEntry::idea).limit(MOST).map(idea -> line(idea, now.preferred())).forEach(lines::add);
        Optional<TodayLine> held = held(board);
        if (lines.isEmpty()) {
            // Without any prices nobody has looked, and so nobody can say anything.
            if (board.session() != null || !missing.isEmpty()) {
                String nothing = open ? NOTHING_YET : NOTHING;
                if (board.watch().isEmpty() && held.isEmpty()) return TodayContent.nothing((nothing + " " + missing).strip()).pending(open);
                lines.add(TodayLine.of("none", nothing).note(missing).to(target()));
            }
        }
        int more = moment.lines() - Math.max(TodayMoment.FEW, lines.size() + (held.isPresent() ? 1 : 0));
        board.watch().stream().limit(Math.max(board.buy().isEmpty() ? WATCHED : 0, more)).map(this::line).forEach(lines::add);
        held.ifPresent(lines::add);
        if (lines.isEmpty()) return open ? TodayContent.PENDING : TodayContent.NOTHING;
        // Ideas that stand there stay while a later run looks again.
        return TodayContent.of(lines).pending(due || open && board.buy().isEmpty());
    }

    private TodayLine line(TradeIdea idea, TraderProfile.Product preferred) {
        IdeaProduct product = preferred == null ? null : idea.product(preferred).orElse(null);
        String odds = IdeaText.odds(idea.levels());
        String detail = idea.summary() + "\n" + (product == null ? odds : "Aktie: " + odds + "\n" + IdeaText.shortly(product) + ": " + IdeaText.odds(product))
                + "\nGedacht für " + idea.horizon().phrase() + ". Dieselbe Regel früher: " + IdeaText.brief(idea.record()) + ".";
        TodayLine line = TodayLine.of(idea.id(), TodayText.name(idea.security().name())).lead("Kaufen").detail(detail)
                .to(about(TodayTarget.in(PanelKind.IDEAS, idea.id()), idea.security()));
        if (product == null) {
            return line.note(idea.summary()).value("Chance " + IdeaText.share(idea.levels().chancePercent()))
                    .change("Risiko " + IdeaText.share(idea.levels().riskPercent()), TodayLine.Trend.NONE);
        }
        return line.note(IdeaText.shortly(product) + " · " + idea.summary()).value("Chance " + Math.round(product.chancePercent()) + " %")
                .change("Risiko " + Math.round(product.riskPercent()) + " %", TodayLine.Trend.NONE);
    }

    private TodayLine line(WatchIdea watch) {
        return TodayLine.of("watch-" + watch.security().key(), TodayText.name(watch.security().name())).lead("Beobachten").note(IdeaText.condition(watch))
                .detail(watch.summary()).to(about(TodayTarget.in(PanelKind.IDEAS, watch.security().key()), watch.security()));
    }

    /** The positions something is to be done about, in one line: those of the real depot before practised ones. */
    private Optional<TodayLine> held(IdeaBoard board) {
        List<PositionAdvice> pressing = board.positions().stream().filter(advice -> PRESSING.contains(advice.action()))
                .sorted(Comparator.comparing((PositionAdvice advice) -> advice.position().practice())).toList();
        if (pressing.isEmpty()) return Optional.empty();
        PositionAdvice first = pressing.get(0);
        boolean practice = first.position().practice();
        List<PositionAdvice> alike = pressing.stream().filter(advice -> advice.action() == first.action() && advice.position().practice() == practice).toList();
        String others = alike.size() == 1 ? "" : alike.size() == 2 ? " und eine weitere" : " und " + (alike.size() - 1) + " weitere";
        String text = TodayText.name(first.position().label()) + others;
        String detail = alike.stream().limit(DETAILED).map(advice -> TodayText.name(advice.position().label()) + ": " + advice.sentence()).collect(Collectors.joining("\n"));
        return Optional.of(TodayLine.of("held", text).lead(first.title()).note((practice ? "Übungskonto: " : "") + first.sentence()).detail(detail).own(true)
                .to(about(TodayTarget.in(PanelKind.IDEAS, first.position().security().key()), first.position().security())));
    }

    /** The broker's security joins as soon as it is found, so that the actions of a right click are there. */
    private TodayTarget about(TodayTarget target, IdeaSecurity security) {
        return instruments.byIds(List.of(security.key())).get().map(found -> target.about(found.instrument(), found.listing())).orElse(target);
    }
}
