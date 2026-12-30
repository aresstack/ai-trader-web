package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Companies whose last quarterly report was better than expected and whose price answered it at once: such a move
 * often goes on for weeks. A report the price punished speaks against an idea of somebody else.
 */
public final class ReportSource implements IdeaSource {
    public static final String ID = "earnings";
    /** Trading days a report stays news. */
    private static final int FRESH = 12;
    private static final int DAYS_BACK = 25;
    /** A move of that size is an answer and not noise, in percent. */
    private static final double ANSWER = 4;
    /** Share of the answer that has to be left. */
    private static final double KEPT = 0.5;

    /** The quarterly reports of a stretch of time, whichever company they are of. */
    public interface Reports {
        List<CalendarEntry> between(LocalDate from, LocalDate to);
    }

    private final Reports reports;

    public ReportSource(Reports reports) {
        this.reports = reports;
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Quartalszahlen";
    }

    @Override public String description() {
        return "Firmen, deren letzte Zahlen besser waren als erwartet und deren Kurs sofort darauf angesprungen ist.";
    }

    @Override public Search begin(IdeaRun run) {
        LocalDate day = LocalDate.ofInstant(run.now(), MarketSession.BERLIN);
        Map<String, List<CalendarEntry>> bySubject = new HashMap<>();
        for (CalendarEntry entry : reports.between(day.minusDays(DAYS_BACK), day)) {
            if (!entry.subject().symbol().isEmpty()) bySubject.computeIfAbsent(entry.subject().symbol(), key -> new ArrayList<>()).add(entry);
            if (!entry.subject().isin().isEmpty()) bySubject.computeIfAbsent(entry.subject().isin(), key -> new ArrayList<>()).add(entry);
        }
        List<Candidate> found = new ArrayList<>();
        return new Search() {
            @Override public void look(IdeaStock stock) {
                List<CalendarEntry> mine = bySubject.getOrDefault(stock.security().isin(), bySubject.get(key(stock.security())));
                if (mine != null) judge(stock, mine, run, found);
            }

            @Override public List<Candidate> finish() {
                return found;
            }
        };
    }

    /** American tickers stand in the calendar; those of other markets may mean another company there. */
    private static String key(IdeaSecurity security) {
        return "us".equals(security.market()) ? security.symbol().toUpperCase(java.util.Locale.ROOT) : "";
    }

    private static void judge(IdeaStock stock, List<CalendarEntry> entries, IdeaRun run, List<Candidate> found) {
        IdeaSecurity security = stock.security();
        LocalDate today = MarketDays.today(security.market(), run.now());
        MarketSession hours = MarketSession.of(MarketDays.of(security.market()).zone()).orElse(MarketSession.XETRA);
        List<ReportReactions.Release> releases = ReportReactions.releases(List.of(), entries, hours, today);
        ReportReactions.Reaction reaction = ReportReactions.of(releases, stock.bars(), 1).reactions().stream().findFirst().orElse(null);
        if (reaction == null || MarketDays.between(security.market(), reaction.session(), today) > FRESH) return;
        ReportReactions.Surprise surprise = reaction.release().surprise();
        String day = IdeaText.day(reaction.release().date(), today);
        String basis = "Ereigniskalender und Tageskurse der Heimatbörse";
        if (reaction.percent() <= -ANSWER || surprise == ReportReactions.Surprise.WORSE) {
            found.add(Candidate.support(ID, security, IdeaDirection.RISING).but(new IdeaReason(ID, ReasonOrigin.COMPANY,
                    surprise == ReportReactions.Surprise.WORSE
                            ? "Die Zahlen vom " + day + " waren schlechter als erwartet" + expected(entries) + ", der Kurs reagierte mit " + IdeaText.percent(reaction.percent()) + "."
                            : "Nach den Zahlen vom " + day + " fiel der Kurs um " + IdeaText.share(-reaction.percent()) + ".",
                    basis, reaction.percent() <= -2 * ANSWER ? 12 : 8)).build());
            return;
        }
        if (reaction.percent() < ANSWER || kept(stock, reaction) < KEPT) return;
        boolean better = surprise == ReportReactions.Surprise.BETTER;
        String text = better ? "Die Zahlen vom " + day + " waren besser als erwartet" + expected(entries) + ", der Kurs stieg darauf um " + IdeaText.share(reaction.percent()) + "."
                : "Nach den Zahlen vom " + day + " stieg der Kurs um " + IdeaText.share(reaction.percent()) + ".";
        IdeaReason reason = new IdeaReason(ID, ReasonOrigin.COMPANY, text, basis, (better ? 22 : 12) + (reaction.percent() >= 2 * ANSWER ? 6 : 0), reaction.release().link());
        Candidate.Builder idea = better ? Candidate.lead(ID, security, IdeaDirection.RISING, Horizon.WEEKS)
                .lapses("Fällt die Aktie auf den Kurs vor den Zahlen zurück, hat die gute Nachricht nicht getragen.") : Candidate.support(ID, security, IdeaDirection.RISING);
        found.add(idea.because(reason).build());
    }

    /** How much of the answer is left: 1 for all of it, 0 when the price is back where it was before the report. */
    private static double kept(IdeaStock stock, ReportReactions.Reaction reaction) {
        double then = 0;
        for (var bar : stock.bars()) if (bar.session().equals(reaction.session())) then = bar.close().doubleValue();
        double before = then / (1 + reaction.percent() / 100);
        return then <= before ? 0 : (stock.price().orElseThrow().doubleValue() - before) / (then - before);
    }

    /** " (1,40 $ statt 1,25 $ je Aktie)"; empty without both figures. */
    private static String expected(List<CalendarEntry> entries) {
        for (CalendarEntry entry : entries) {
            if (entry.details() instanceof EventDetails.Earnings earnings && earnings.epsSurprise().isPresent()) {
                return " (" + BriefingText.price(earnings.epsActual(), earnings.currency()) + " statt " + BriefingText.price(earnings.epsEstimate(), earnings.currency()) + " Gewinn je Aktie)";
            }
        }
        return "";
    }
}
