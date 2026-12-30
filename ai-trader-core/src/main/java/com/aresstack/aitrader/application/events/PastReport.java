package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * One former report of a company and what the price made of it.
 *
 * @param day      day of the report in the market's zone
 * @param phase    part of the day; {@link MarketPhase#UNKNOWN} when no source states it
 * @param period   reporting period as the source writes it; empty when unknown
 * @param figures  expected and reported figures; null when no source states them
 * @param surprise result against expectation
 * @param reaction move of the price in percent; empty while no price is known or the exchange has not answered yet
 * @param session  the trading day that answered; null without a reaction
 * @param twoDays  the time of the report is unknown, the move covers two trading days
 * @param link     the original document; empty when unknown
 */
public record PastReport(LocalDate day, MarketPhase phase, String period, EventDetails.Earnings figures, ReportReactions.Surprise surprise,
                         OptionalDouble reaction, LocalDate session, boolean twoDays, String link) {
    public PastReport {
        phase = phase == null ? MarketPhase.UNKNOWN : phase;
        period = period == null ? "" : period;
        surprise = surprise == null ? ReportReactions.Surprise.UNKNOWN : surprise;
        reaction = reaction == null ? OptionalDouble.empty() : reaction;
        link = link == null ? "" : link;
    }

    /**
     * A publication with its figures and with what the price made of it.
     *
     * @param figures  null when no source states them
     * @param reaction null while no price is known; then the move counts that the source of the figures names itself
     */
    public static PastReport of(ReportReactions.Release release, EventDetails.Earnings figures, ReportReactions.Reaction reaction) {
        ReportReactions.Surprise surprise = ReportReactions.surprise(figures);
        return new PastReport(release.date(), release.phase(), release.period(), figures, surprise == ReportReactions.Surprise.UNKNOWN ? release.surprise() : surprise,
                reaction == null ? told(figures) : OptionalDouble.of(reaction.percent()), reaction == null ? null : reaction.session(),
                reaction != null && reaction.twoDays(), release.link());
    }

    /** The publication itself, without its figures and without the price. */
    public ReportReactions.Release release() {
        return new ReportReactions.Release(day, phase, period, surprise, link);
    }

    /** The move with the publication it answers; empty while no price is known. */
    public Optional<ReportReactions.Reaction> answer() {
        return reaction.isEmpty() ? Optional.empty() : Optional.of(new ReportReactions.Reaction(release(), session, reaction.getAsDouble(), twoDays));
    }

    /** Whether its results are known. */
    public boolean published() {
        return figures != null && figures.published();
    }

    /** What the calendar itself knows of a report that is out; empty before that. */
    static Optional<PastReport> of(CalendarItem item) {
        EventDetails.Earnings figures = CalendarText.earnings(item);
        if (figures == null || figures.epsActual() == null && figures.revenueActual() == null && figures.reaction() == null) return Optional.empty();
        CalendarEntry entry = item.entry();
        return Optional.of(new PastReport(entry.timing().date(), entry.timing().phase(), "", figures, ReportReactions.surprise(figures), told(figures), null, false, ""));
    }

    /** The move a source of report dates names itself; empty for most of them. */
    static OptionalDouble told(EventDetails.Earnings figures) {
        return figures == null || figures.reaction() == null ? OptionalDouble.empty() : OptionalDouble.of(figures.reaction().doubleValue());
    }

    /** "besser als erwartet", "schlechter als erwartet", "wie erwartet"; empty when nobody can say. */
    public String verdict() {
        return verdict(surprise);
    }

    static String verdict(ReportReactions.Surprise surprise) {
        return switch (surprise) {
            case BETTER -> "besser als erwartet";
            case WORSE -> "schlechter als erwartet";
            case AS_EXPECTED -> "wie erwartet";
            case UNKNOWN -> "";
        };
    }

    /** How far the profit per share missed or beat the expectation, in percent of the expectation; empty when it makes no sense. */
    public OptionalDouble surprisePercent() {
        return surprisePercent(figures);
    }

    static OptionalDouble surprisePercent(EventDetails.Earnings figures) {
        if (figures == null || figures.epsSurprise().isEmpty() || figures.epsEstimate().signum() == 0) return OptionalDouble.empty();
        double percent = figures.epsSurprise().get().doubleValue() / Math.abs(figures.epsEstimate().doubleValue()) * 100;
        // Around zero every cent is hundreds of percent; that says nothing.
        return Math.abs(percent) > 300 ? OptionalDouble.empty() : OptionalDouble.of(percent);
    }

    /**
     * What happened, in one or two sentences: "Der Gewinn je Aktie lag mit 5,10 $ über den erwarteten 4,85 $,
     * der Umsatz mit 68,1 Mrd. $ über den erwarteten 65 Mrd. $. Der Kurs fiel danach um 3,1 %."
     */
    public String sentence() {
        String result = figures == null ? "" : result(figures);
        String move = reaction.isEmpty() ? "" : move(reaction.getAsDouble(), surprise, twoDays);
        return result.isEmpty() ? move : move.isEmpty() ? result : result + " " + move;
    }

    static String result(EventDetails.Earnings figures) {
        String profit = against("Der Gewinn je Aktie lag", figures.epsActual(), figures.epsEstimate(), figures.currency(), true);
        String revenue = against(profit.isEmpty() ? "Der Umsatz lag" : "der Umsatz", figures.revenueActual(), figures.revenueEstimate(), figures.currency(), false);
        String text = profit.isEmpty() ? revenue : revenue.isEmpty() ? profit : profit + ", " + revenue;
        return text.isEmpty() ? "" : text + ".";
    }

    private static String against(String start, BigDecimal actual, BigDecimal estimate, String currency, boolean share) {
        if (actual == null) return "";
        String result = share ? BriefingText.price(actual, currency) : BriefingText.money(actual, currency);
        if (estimate == null) return start + " bei " + result;
        String expected = share ? BriefingText.price(estimate, currency) : BriefingText.money(estimate, currency);
        if (result.equals(expected)) return start + " mit " + result + " genau auf der Erwartung";
        return start + " mit " + result + (actual.compareTo(estimate) > 0 ? " über den erwarteten " : " unter den erwarteten ") + expected;
    }

    private static String move(double percent, ReportReactions.Surprise surprise, boolean twoDays) {
        String size = BriefingText.percent(Math.abs(percent));
        String when = twoDays ? " in den zwei Handelstagen danach" : " danach";
        if (Math.abs(percent) < 0.05) return "Der Kurs bewegte sich" + when + " kaum.";
        String text = "Der Kurs " + (percent > 0 ? "stieg" : "fiel") + when + " um " + size;
        // The case beginners do not expect: good figures and a falling price, or the other way round.
        if (percent <= -1 && surprise == ReportReactions.Surprise.BETTER) return text + ", obwohl das Ergebnis besser war als erwartet.";
        if (percent >= 1 && surprise == ReportReactions.Surprise.WORSE) return text + ", obwohl das Ergebnis schlechter war als erwartet.";
        return text + ".";
    }
}
