package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import com.aresstack.aitrader.domain.briefing.daily.WatchPoint;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The report of the advisors on the page "Heute". One click reads the report of this time of day aloud; below stand the
 * points it says to keep an eye on, and in the evening and at the weekend first what became of them.
 *
 * <p>The card writes nothing by itself. While nobody has written the report of the moment, the click does, from data and free of
 * charge, and the points an earlier report named for today keep their place.
 */
public final class ReportCard implements TodayCard {
    public static final String KEY = "report";
    /** The line that starts the reading. */
    public static final String LISTEN = "listen";
    /** With the line that starts the reading it is the five a card of the page has room for. */
    private static final int MOST = 4;

    /** What the card knows about the program around it. */
    public interface Room {
        /** The reports; may wait for their archive to open. */
        DailyReports reports();

        /** Whether the report of the moment could be written now: the exchanges trade that day, and the broker answers. */
        boolean possible();

        /** Whether one is being written right now. */
        boolean writing();

        /** How long a report takes to be read aloud. */
        int minutes(DailyReport report);
    }

    private final Room room;

    public ReportCard(Room room) {
        this.room = room;
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Tagesbericht"; }
    @Override public String meaning() { return "Was zu dieser Tageszeit zählt, von deinen Beratern, zum Lesen und zum Anhören."; }
    @Override public TodayTarget target() { return TodayTarget.in(PanelKind.INSIGHT, ReportWish.NOW.reference()); }
    @Override public Duration every(DayPhase phase) { return Duration.ofSeconds(5); }

    @Override public int rank(DayPhase phase) {
        return switch (phase) {
            // Listened to at breakfast, and at the weekend in peace.
            case MORNING, WEEKEND -> 5;
            // While the exchanges trade, prices and dates come first.
            case TRADING -> 32;
            case EVENING -> 22;
        };
    }

    @Override public TodayContent load(TodayMoment moment) {
        DailyReports reports = room.reports();
        DailyReport now = reports.current().orElse(null);
        if (now == null && !room.possible()) return TodayContent.NOTHING;
        List<TodayLine> lines = now != null ? lines(now, moment) : reports.newest().map(earlier -> points(earlier, moment)).orElse(List.of());
        return TodayContent.of(lines.stream().limit(MOST).toList()).titled(reports.fitting().noun()).head(listen(now, moment)).pending(room.writing());
    }

    private TodayLine listen(DailyReport report, TodayMoment moment) {
        TodayLine line = TodayLine.of(LISTEN, "▶ Vorlesen").to(TodayTarget.in(PanelKind.INSIGHT, ReportWish.LISTEN.reference()));
        if (report == null) return line.note("mit den Daten von jetzt").detail("Den Bericht für diese Tageszeit gibt es noch nicht. Der Klick schreibt ihn, kostenlos, und liest ihn gleich vor.");
        int minutes = room.minutes(report);
        return line.note("Stand " + TodayText.moment(report.createdAt(), moment.today())).change(minutes == 1 ? "1 Minute" : minutes + " Minuten", TodayLine.Trend.NONE)
                .detail(report.parts().stream().map(part -> part.section().title(report.kind())).collect(Collectors.joining("\n")));
    }

    private static List<TodayLine> lines(DailyReport report, TodayMoment moment) {
        List<TodayLine> ahead = points(report, moment);
        List<TodayLine> lines = new ArrayList<>(switch (report.kind()) {
            case MORNING, BEFORE_NEW_YORK -> List.of();
            // Both stand side by side: how it went, and what comes next.
            case EVENING -> outcomes(report, Math.max(MOST / 2, MOST - ahead.size()));
            case WEEK -> week(report);
        });
        lines.addAll(ahead);
        return lines.isEmpty() ? nothing(report) : lines;
    }

    // ── What to keep an eye on ──────────────────────────────────

    /** The points of a report that are still to come: at night nobody wants to read what the morning expected of the day. */
    private static List<TodayLine> points(DailyReport report, TodayMoment moment) {
        LocalDate today = moment.today();
        List<WatchPoint> ahead = report.watch().stream().filter(point -> point.ahead(moment.now().atZone(TodayMoment.ZONE).toLocalDateTime())).toList();
        boolean later = ahead.stream().anyMatch(point -> point.day().isAfter(today));
        return ahead.stream().map(point -> {
            DailyFact fact = report.facts(DailySection.WATCH).stream().filter(each -> each.statement().equals(point.text())).findFirst().orElse(null);
            String time = fact == null || fact.time() == null ? "" : DailyText.time(fact.time()) + " · ";
            return TodayLine.of("watch-" + point.kind() + "-" + point.key(), name(point)).lead(later ? day(point.day(), today) : "").note(time + reason(point))
                    .detail(DailyText.plain(point.text())).own(mine(point)).to(to(report, fact));
        }).toList();
    }

    /** What a report says that has no point to name: "Heute drängt sich nichts auf: kein großer Termin, …". */
    private static List<TodayLine> nothing(DailyReport report) {
        return report.facts(DailySection.WATCH).stream().filter(fact -> fact.subject().isEmpty() && fact.statement().contains(": ")).limit(1)
                .map(fact -> TodayLine.of("nothing", "Nichts drängt sich auf").note(DailyText.upper(fact.statement().substring(fact.statement().indexOf(": ") + 2))).to(to(report, fact))).toList();
    }

    /** What the sentence of the report says about the point, behind its name. */
    private static String reason(WatchPoint point) {
        int colon = point.text().indexOf(": ", Math.max(0, point.text().indexOf(point.subject())) + point.subject().length());
        return colon < 0 ? point.text() : point.text().substring(colon + 2);
    }

    private static String name(WatchPoint point) {
        return point.kind() == WatchPoint.Kind.RESULTS ? "Zahlen von " + point.subject() : point.subject();
    }

    /** Whether it concerns something the user holds or watches; markets and economic figures concern everybody. */
    private static boolean mine(WatchPoint point) {
        return switch (point.kind()) {
            case RESULTS, HOLDS_ABOVE, RECOVERS -> true;
            case RELEASE, MARKET_UP, MARKET_DOWN -> false;
        };
    }

    private static String day(LocalDate day, LocalDate today) {
        return day.equals(today) ? "Heute" : day.equals(today.plusDays(1)) ? "Morgen" : TodayText.shortWeekday(day);
    }

    // ── What became of it ───────────────────────────────────────

    private static List<TodayLine> outcomes(DailyReport report, int most) {
        return report.outcomes().stream().sorted(Comparator.comparingInt(ReviewPart::order)).limit(most).map(outcome -> TodayLine.of("outcome-" + outcome.point().kind() + "-" + outcome.point().key(), name(outcome.point())).lead("Heute").note(outcome.text())
                .value(outcome.state().label()).detail(DailyText.plain(outcome.text())).own(mine(outcome.point()))
                .to(to(report, report.facts(DailySection.REVIEW).stream().filter(fact -> fact.statement().equals(outcome.text())).findFirst().orElse(null)))).toList();
    }

    /** All points of the week in one line. */
    private static List<TodayLine> week(DailyReport report) {
        List<DailyFact> facts = report.facts(DailySection.REVIEW);
        long came = count(facts, WatchOutcome.State.CAME_TRUE), other = count(facts, WatchOutcome.State.CAME_DIFFERENTLY), open = count(facts, WatchOutcome.State.OPEN);
        long all = came + other + open;
        if (all == 0) return List.of();
        String text = all == 1 ? came == 1 ? "Eingetreten" : other == 1 ? "Anders gekommen" : "Noch offen" : came + " von " + all + " eingetreten";
        List<String> rest = new ArrayList<>();
        if (all > 1 && other > 0) rest.add(other + (other == 1 ? " kam anders" : " kamen anders"));
        if (all > 1 && open > 0) rest.add(open + (open == 1 ? " ist noch offen" : " sind noch offen"));
        return List.of(TodayLine.of("week", text).lead("Woche").note(String.join(", ", rest)).detail("Worauf die Berichte dieser Woche geachtet haben, und was daraus geworden ist.")
                .to(to(report, facts.getFirst())));
    }

    private static long count(List<DailyFact> facts, WatchOutcome.State state) {
        return facts.stream().filter(fact -> fact.level().equals(state.label())).count();
    }

    private static TodayTarget to(DailyReport report, DailyFact fact) {
        return TodayTarget.in(PanelKind.INSIGHT, new ReportWish(report.id(), false, fact == null ? "" : fact.id()).reference());
    }
}
