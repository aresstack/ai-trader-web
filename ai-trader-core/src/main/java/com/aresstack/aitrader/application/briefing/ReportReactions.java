package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * How the price answered the last quarterly reports. A report before the open or during the session is
 * answered the same day, one after the close on the next trading day; when only the day is known, both
 * days together are taken instead of guessing.
 *
 * @param reactions newest first
 */
public record ReportReactions(List<Reaction> reactions) {
    /** Two years of quarters. */
    public static final int MOST = 8;
    private static final int USUAL_MINIMUM = 3;
    /** Two sources describe the same report when their days are this close. */
    private static final int SAME_REPORT_DAYS = 3;

    /** Whether the company beat what analysts expected. */
    public enum Surprise {
        BETTER, WORSE, AS_EXPECTED, UNKNOWN
    }

    /**
     * One publication of results as far as it is known.
     *
     * @param date     day in the market's zone
     * @param phase    part of the day, {@link MarketPhase#UNKNOWN} when no source states it
     * @param period   reporting period, e.g. "Q3 2026"; empty when unknown
     * @param surprise result against expectation
     * @param link     original document; empty when unknown
     */
    public record Release(LocalDate date, MarketPhase phase, String period, Surprise surprise, String link) {
        public Release {
            phase = phase == null ? MarketPhase.UNKNOWN : phase;
            period = period == null ? "" : period;
            surprise = surprise == null ? Surprise.UNKNOWN : surprise;
            link = link == null ? "" : link;
        }
    }

    /**
     * @param session the trading day that answered; null when the source of the report names the move itself
     * @param percent move of that day against the close before the report
     * @param twoDays true when the time of the report is unknown and the move covers two trading days
     */
    public record Reaction(Release release, LocalDate session, double percent, boolean twoDays) {
    }

    public ReportReactions {
        reactions = reactions == null ? List.of() : List.copyOf(reactions);
    }

    /**
     * Joins the publications of the official directory with the entries of the calendar, newest first. The
     * directory knows the minute, the calendar the expectation; a report both know appears once.
     */
    public static List<Release> releases(Collection<ReportDays.ReportDay> documents, Collection<CalendarEntry> entries, MarketSession market,
                                         LocalDate today) {
        List<Release> published = new ArrayList<>();
        for (ReportDays.ReportDay document : documents) {
            ZonedDateTime at = document.published().atZone(market.zone());
            if (at.toLocalDate().isAfter(today) || known(published, at.toLocalDate()) != null) continue;
            published.add(new Release(at.toLocalDate(), phase(at.toLocalTime(), market), "", Surprise.UNKNOWN, document.link()));
        }
        return join(published, entries, today);
    }

    /**
     * Adds what the calendar tells to publications known already, newest first; a report both know appears once. An estimated
     * day that passed without a result was a guess, not a report.
     */
    public static List<Release> join(Collection<Release> known, Collection<CalendarEntry> entries, LocalDate today) {
        List<Release> releases = new ArrayList<>(known);
        for (CalendarEntry entry : entries) {
            if (entry.kind() != EventKind.EARNINGS_RELEASE || !entry.timing().dated() || entry.timing().date().isAfter(today)) continue;
            boolean out = entry.details() instanceof EventDetails.Earnings earnings && earnings.published();
            if (entry.status() == EventStatus.ESTIMATED && !out) continue;
            Release same = known(releases, entry.timing().date());
            Surprise surprise = surprise(entry.details());
            if (same == null) releases.add(new Release(entry.timing().date(), entry.timing().phase(), entry.period(), surprise, ""));
            else releases.set(releases.indexOf(same), new Release(same.date(), same.phase(), entry.period().isEmpty() ? same.period() : entry.period(),
                    surprise == Surprise.UNKNOWN ? same.surprise() : surprise, same.link()));
        }
        releases.sort(Comparator.comparing(Release::date).reversed());
        return releases;
    }

    private static Release known(List<Release> releases, LocalDate date) {
        return releases.stream().filter(release -> same(release.date(), date)).findFirst().orElse(null);
    }

    /** Whether two sources mean the same report by these days. */
    static boolean same(LocalDate one, LocalDate two) {
        return Math.abs(ChronoUnit.DAYS.between(one, two)) <= SAME_REPORT_DAYS;
    }

    private static MarketPhase phase(LocalTime time, MarketSession market) {
        return time.isBefore(market.open()) ? MarketPhase.BEFORE_OPEN : time.isBefore(market.close()) ? MarketPhase.DURING_SESSION : MarketPhase.AFTER_CLOSE;
    }

    /** Better or worse than expected, by profit per share; within 1 % counts as expected. */
    public static Surprise surprise(EventDetails details) {
        if (!(details instanceof EventDetails.Earnings earnings) || earnings.epsSurprise().isEmpty()) return Surprise.UNKNOWN;
        double difference = earnings.epsSurprise().get().doubleValue();
        double expected = Math.abs(earnings.epsEstimate().doubleValue());
        if (Math.abs(difference) <= expected * 0.01) return Surprise.AS_EXPECTED;
        return difference > 0 ? Surprise.BETTER : Surprise.WORSE;
    }

    /** @param bars daily bars of the home listing, oldest first */
    public static ReportReactions of(List<Release> releases, List<DailyBar> bars, int most) {
        List<Reaction> reactions = new ArrayList<>();
        for (Release release : releases) {
            if (reactions.size() >= most) break;
            react(release, bars).ifPresent(reactions::add);
        }
        return new ReportReactions(reactions);
    }

    private static Optional<Reaction> react(Release release, List<DailyBar> bars) {
        int next = 0;
        while (next < bars.size() && bars.get(next).session().isBefore(release.date())) next++;
        // The first session on or after the day of the report; a report on a weekend is answered by it as well.
        boolean onDay = next < bars.size() && bars.get(next).session().equals(release.date());
        int answer = onDay && release.phase() == MarketPhase.AFTER_CLOSE ? next + 1 : next;
        boolean twoDays = onDay && release.phase() == MarketPhase.UNKNOWN && next + 1 < bars.size();
        int base = answer - 1;
        if (twoDays) answer = next + 1;
        if (base < 0 || answer >= bars.size()) return Optional.empty();
        OptionalDouble percent = SessionMove.percent(bars.get(base).close(), bars.get(answer).close());
        if (percent.isEmpty()) return Optional.empty();
        return Optional.of(new Reaction(release, bars.get(answer).session(), percent.getAsDouble(), twoDays));
    }

    public boolean isEmpty() {
        return reactions.isEmpty();
    }

    /** The size of move to reckon with, whichever way: the median of the absolute moves. */
    public OptionalDouble usual() {
        if (reactions.size() < USUAL_MINIMUM) return OptionalDouble.empty();
        return OptionalDouble.of(SessionMove.median(reactions.stream().map(reaction -> Math.abs(reaction.percent())).toList()));
    }

    public long rises() {
        return reactions.stream().filter(reaction -> reaction.percent() > 0).count();
    }

    public long beats() {
        return reactions.stream().filter(reaction -> reaction.release().surprise() == Surprise.BETTER).count();
    }

    /** What to expect in words, e.g. "Üblich nach Zahlen: ±6 %, 5 von 8 Mal nach oben"; empty when too few are known. */
    public String text() {
        return usual().isEmpty() ? "" : "Üblich nach Zahlen: ±" + BriefingText.percent(usual().getAsDouble()) + ", " + rises() + " von "
                + reactions.size() + " Mal nach oben";
    }
}
