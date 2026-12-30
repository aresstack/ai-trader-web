package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.insight.Hypothesis;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Open hypotheses of the investment analysis: a security they name can carry an idea when something else speaks for
 * it as well, a branch they name only supports. A hypothesis for falling prices is an objection.
 */
public final class ThesisSource implements IdeaSource {
    public static final String ID = "thesis";
    private final Supplier<List<Hypothesis>> hypotheses;

    public ThesisSource(Supplier<List<Hypothesis>> hypotheses) {
        this.hypotheses = hypotheses;
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Thesen";
    }

    @Override public String description() {
        return "Aktien und Branchen aus deinen offenen Thesen und denen der Berater.";
    }

    @Override public Search begin(IdeaRun run) {
        List<Hypothesis> open = hypotheses.get().stream()
                .filter(one -> one.state() == Hypothesis.State.OPEN && one.direction() != Hypothesis.Direction.OPEN && !one.changedAt().isAfter(run.now())).toList();
        List<Candidate> found = new ArrayList<>();
        return new Search() {
            @Override public void look(IdeaStock stock) {
                LocalDate today = MarketDays.today(stock.security().market(), run.now());
                for (Hypothesis one : open) {
                    boolean named = one.instruments().stream().anyMatch(security -> names(security, stock.security()));
                    if (named || sector(one, stock.security())) found.add(candidate(one, stock.security(), named, today));
                }
            }

            @Override public List<Candidate> finish() {
                return found;
            }
        };
    }

    private static Candidate candidate(Hypothesis one, IdeaSecurity security, boolean named, LocalDate today) {
        boolean rising = one.direction() == Hypothesis.Direction.RISING;
        String text = (rising ? "Dafür spricht die These „" : "Dagegen spricht die These „") + one.title() + "“" + (named ? "." : ", sie betrifft die ganze Branche.");
        String basis = (one.origin() == Hypothesis.Origin.MANUAL ? "Deine These" : "These eines Beraters") + " vom "
                + IdeaText.day(one.changedAt().atZone(ZoneOffset.UTC).toLocalDate(), today);
        if (!rising) {
            return Candidate.support(ID, security, IdeaDirection.RISING).but(new IdeaReason(ID, origin(named), text, basis, named ? 12 : 5)).build();
        }
        IdeaReason reason = new IdeaReason(ID, origin(named), text, basis, named ? 18 : 8);
        if (!named) return Candidate.support(ID, security, IdeaDirection.RISING).because(reason).build();
        Candidate.Builder idea = Candidate.lead(ID, security, IdeaDirection.RISING, horizon(one.horizon())).because(reason);
        if (!one.refutation().isEmpty()) idea.lapses("Die These ist widerlegt, wenn: " + one.refutation().getFirst());
        return idea.build();
    }

    private static ReasonOrigin origin(boolean named) {
        return named ? ReasonOrigin.NEWS : ReasonOrigin.SECTOR;
    }

    private static boolean names(Hypothesis.Security named, IdeaSecurity security) {
        return !named.isin().isEmpty() ? named.isin().equalsIgnoreCase(security.isin())
                : !named.instrumentId().isEmpty() && named.instrumentId().equals(security.instrumentId());
    }

    private static boolean sector(Hypothesis one, IdeaSecurity security) {
        String mine = security.sector().toLowerCase(Locale.GERMANY);
        if (mine.isEmpty()) return false;
        // A sector counts only where the hypothesis is about nothing narrower.
        return one.instruments().isEmpty() && one.sectors().stream().anyMatch(sector -> sector.toLowerCase(Locale.GERMANY).equals(mine));
    }

    /** The free text of a hypothesis, e.g. "6 bis 12 Monate"; some weeks when it says nothing. */
    static Horizon horizon(String text) {
        String wanted = text.toLowerCase(Locale.GERMANY);
        if (wanted.contains("monat") || wanted.contains("jahr") || wanted.contains("quartal")) return Horizon.MONTHS;
        if (wanted.contains("tag") || wanted.contains("kurzfristig")) return Horizon.DAYS;
        return Horizon.WEEKS;
    }
}
