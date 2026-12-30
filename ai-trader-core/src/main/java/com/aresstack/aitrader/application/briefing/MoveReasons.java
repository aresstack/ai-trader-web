package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Looks for what made a price move in one trading session: figures, the dividend, analysts, news. Everything
 * that became public between the close before and the end of the session counts, nothing older and nothing
 * later. When nothing is found that is the answer; no reason is ever made up.
 */
public final class MoveReasons {
    public enum Kind {
        REPORT, DIVIDEND, ANALYST, NEWS,
        /** What pulls an index: its own members. */
        MEMBERS
    }

    /**
     * One thing that happened in the session.
     *
     * @param text     what happened, in a short sentence
     * @param at       when it became public; null when only the day is known
     * @param newsId   id of the headline behind it; empty for everything else
     * @param url      address of the original; empty when there is none
     * @param strength how likely it is the reason, larger is likelier
     */
    public record Reason(Kind kind, String text, Instant at, String newsId, String url, int strength) {
        public Reason {
            text = text == null ? "" : text;
            newsId = newsId == null ? "" : newsId;
            url = url == null ? "" : url;
        }
    }

    /** The span of time whose events belong to a session. */
    public record Window(LocalDate previous, LocalDate session, Instant from, Instant to) {
        /** From the close of the session before to the end of this one, or to now while it is running. */
        public static Window of(SessionMove move, MarketSession market, Instant now) {
            Instant from = ZonedDateTime.of(move.previous(), market.close(), market.zone()).toInstant();
            Instant close = ZonedDateTime.of(move.session(), market.close(), market.zone()).toInstant();
            return new Window(move.previous(), move.session(), from, close.isBefore(now) ? close : now);
        }

        boolean covers(Instant time) {
            return time != null && !time.isBefore(from) && !time.isAfter(to);
        }

        /** Whether this session was the first that could answer a report of that day. */
        boolean answers(LocalDate date, MarketPhase phase) {
            return date.equals(previous) && phase == MarketPhase.AFTER_CLOSE || date.equals(session) && phase != MarketPhase.AFTER_CLOSE
                    || date.isAfter(previous) && date.isBefore(session);
        }
    }

    private static final int NEWS_MINIMUM = 5;
    private static final int NEWS_MOST = 2;

    private MoveReasons() {
    }

    /**
     * @param own     the move in percent
     * @param entries calendar entries of the company around the session
     * @param reports publications of results, newest first
     * @param close   close before the session; weighs the dividend, null when unknown
     * @return the likeliest reason first; empty when nothing was found
     */
    public static List<Reason> find(double own, Window window, MarketSession market, Collection<CalendarEntry> entries, List<ReportReactions.Release> reports,
                                    Collection<AnalystRating> ratings, List<NewsRanking.Ranked> news, BigDecimal close) {
        List<Reason> reasons = new ArrayList<>();
        report(window, entries, reports).ifPresent(reasons::add);
        for (CalendarEntry entry : entries) {
            if (entry.kind() == EventKind.EX_DIVIDEND && window.session().equals(entry.timing().date())) reasons.add(dividend(own, entry.details(), close));
        }
        for (AnalystRating rating : ratings) analyst(own, window, rating, reasons);
        headlines(window, news, reasons);
        return sorted(reasons);
    }

    /**
     * An index publishes nothing itself: the industries that went furthest its way pull it, and what its members
     * reported that day may be behind it.
     *
     * @param pulse the moves of the members; null while they are unknown
     */
    public static List<Reason> ofIndex(double own, Window window, Collection<CalendarEntry> entries, IndexPulse pulse, List<NewsRanking.Ranked> news) {
        List<Reason> reasons = new ArrayList<>();
        String leaders = pulse == null || !window.session().equals(pulse.session()) ? "" : pulse.leaders(own);
        if (!leaders.isEmpty()) reasons.add(new Reason(Kind.MEMBERS, leaders, null, "", "", 50));
        List<String> reported = entries.stream().filter(entry -> entry.kind() == EventKind.EARNINGS_RELEASE && entry.timing().dated()
                        && window.answers(entry.timing().date(), entry.timing().phase()))
                .sorted(Comparator.comparing((CalendarEntry entry) -> entry.subject().marketCap(), Comparator.nullsFirst(Comparator.naturalOrder())).reversed())
                .map(entry -> entry.subject().name().isBlank() ? entry.subject().display() : entry.subject().name()).distinct().toList();
        if (!reported.isEmpty()) reasons.add(new Reason(Kind.REPORT, "Zahlen von " + named(reported), null, "", "", 30));
        headlines(window, news, reasons);
        return sorted(reasons);
    }

    private static String named(List<String> names) {
        return switch (names.size()) {
            case 1 -> names.getFirst();
            case 2 -> names.getFirst() + " und " + names.getLast();
            default -> names.size() + " Unternehmen, darunter " + names.get(0) + " und " + names.get(1);
        };
    }

    private static void headlines(Window window, List<NewsRanking.Ranked> news, List<Reason> reasons) {
        news.stream().filter(item -> window.covers(item.time()) && item.weight() >= NEWS_MINIMUM)
                .sorted(Comparator.comparingInt(NewsRanking.Ranked::weight).reversed()).limit(NEWS_MOST)
                .forEach(item -> reasons.add(new Reason(Kind.NEWS, item.headline(), item.time(), item.id(), item.url(), 40 + item.weight() * 3)));
    }

    private static List<Reason> sorted(List<Reason> reasons) {
        reasons.sort(Comparator.comparingInt(Reason::strength).reversed());
        return List.copyOf(reasons);
    }

    private static java.util.Optional<Reason> report(Window window, Collection<CalendarEntry> entries, List<ReportReactions.Release> reports) {
        for (ReportReactions.Release release : reports) {
            if (!window.answers(release.date(), release.phase())) continue;
            String text = "Neue Quartalszahlen" + switch (release.surprise()) {
                case BETTER -> ", besser als erwartet";
                case WORSE -> ", schlechter als erwartet";
                case AS_EXPECTED -> ", wie erwartet";
                case UNKNOWN -> "";
            };
            String numbers = entries.stream().filter(entry -> entry.kind() == EventKind.EARNINGS_RELEASE && release.date().equals(entry.timing().date()))
                    .map(entry -> numbers(entry.details())).filter(value -> !value.isEmpty()).findFirst().orElse("");
            return java.util.Optional.of(new Reason(Kind.REPORT, text + numbers, null, "", release.link(), 100));
        }
        return java.util.Optional.empty();
    }

    private static String numbers(EventDetails details) {
        if (!(details instanceof EventDetails.Earnings earnings) || earnings.epsActual() == null || earnings.epsEstimate() == null) return "";
        return ": Gewinn je Aktie " + BriefingText.price(earnings.epsActual(), earnings.currency())
                + (ReportReactions.surprise(details) == ReportReactions.Surprise.AS_EXPECTED ? "" : " statt " + BriefingText.price(earnings.epsEstimate(), earnings.currency()));
    }

    /** On the ex day a share is worth its dividend less; that alone can be the whole fall. */
    private static Reason dividend(double own, EventDetails details, BigDecimal close) {
        BigDecimal amount = details instanceof EventDetails.Dividend dividend ? dividend.amount() : null;
        String currency = details instanceof EventDetails.Dividend dividend ? dividend.currency() : "";
        String text = "Erster Tag ohne die Dividende" + (amount == null ? "" : " von " + BriefingText.price(amount, currency));
        double share = amount == null || close == null || close.signum() <= 0 || own >= 0 ? 0 : amount.doubleValue() / close.doubleValue() * 100 / Math.abs(own);
        return new Reason(Kind.DIVIDEND, text, null, "", "", share >= 0.5 ? 95 : 35);
    }

    private static void analyst(double own, Window window, AnalystRating rating, List<Reason> reasons) {
        LocalDate day = rating.date();
        // Banks publish in the evening or before the open; a call dated on the day before still belongs to this session.
        if (day == null || day.isBefore(window.previous()) || day.isAfter(window.session())) return;
        OpinionSummary.Call call = OpinionSummary.call(rating);
        boolean fits = call.change() != 0 && call.change() == (int) Math.signum(own);
        int strength = fits ? 75 : call.change() != 0 ? 30 : 25;
        reasons.add(new Reason(Kind.ANALYST, call.text(), null, "", "", strength));
    }

    /** What was searched, for the tooltip of "Kein Anlass gefunden". */
    public static String searched(int headlines, boolean calendar, boolean analysts) {
        List<String> parts = new ArrayList<>();
        if (calendar) parts.add("Quartalszahlen und Dividende");
        if (analysts) parts.add("Analysten");
        parts.add(headlines == 0 ? "Nachrichten (keine zu diesem Wert)" : headlines == 1 ? "eine Nachricht" : headlines + " Nachrichten");
        return "Geprüft: " + String.join(", ", parts) + ".";
    }
}
