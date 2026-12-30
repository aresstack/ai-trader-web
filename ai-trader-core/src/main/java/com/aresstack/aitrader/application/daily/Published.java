package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.events.EventDetails;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What came out today: the figure that was published, next to the expected one, and what that means. */
final class Published {
    /** From this weight on it is worth saying that a figure is out although nobody knows it yet. */
    private static final int AWAITED = 9;
    private static final int LEAST = 6;
    /** Results stand before whatever else a part has to say. */
    private static final int BEFORE = 100;

    private Published() {
    }

    /**
     * The results of today, the heaviest first.
     *
     * @param without keys of dates that are told elsewhere
     */
    static List<DailyFact> facts(DailyInputs in, Map<String, List<String>> names, DailySection section, Set<String> without) {
        List<DailyFact> facts = new ArrayList<>();
        for (DailyInputs.Appointment appointment : in.dates()) {
            CalendarItem item = appointment.item();
            if (!item.day().equals(in.today()) || without.contains(item.key()) || !CalendarText.published(item) && !DatePart.over(in, item)) continue;
            DatePart.Due due = DatePart.weigh(in, appointment);
            String statement = due.weight() < LEAST ? "" : statement(in, due, names);
            if (!statement.isEmpty()) facts.add(DatePart.fact(due, names, section, statement, BEFORE + due.weight()));
        }
        facts.sort(Comparator.comparingInt(DailyFact::weight).reversed());
        return facts;
    }

    /** How much a reader would miss a result: what everybody waited for stays, a lesser figure goes when time is short. */
    static int rank(DailyFact result) {
        return result.weight() >= BEFORE + AWAITED ? 8 : 6;
    }

    private static String statement(DailyInputs in, DatePart.Due due, Map<String, List<String>> names) {
        CalendarItem item = due.item();
        String subject = DatePart.subject(due, names);
        EventDetails.Economic figure = CalendarText.keyFigure(item);
        if (figure != null) {
            String time = due.time() == null ? "" : "um " + DailyText.time(due.time());
            if (figure.actual() == null) {
                return due.weight() >= AWAITED && in.kind() == DailyKind.BEFORE_NEW_YORK && !time.isEmpty() ? subject + " kam " + time + ", das Ergebnis steht noch nicht im Kalender." : "";
            }
            return DailyText.ended(subject + (time.isEmpty() ? ": " : ", veröffentlicht " + time + ": ") + DatePart.value(figure.actual())
                    + against(figure.actual().value(), figure.consensus() == null ? null : figure.consensus().value(), DatePart.value(figure.consensus()), DatePart.value(figure.previous())))
                    + meaning(item);
        }
        EventDetails.Earnings earnings = CalendarText.earnings(item);
        if (earnings == null || earnings.epsActual() == null) return "";
        return DailyText.ended(subject + " hat heute Zahlen vorgelegt: " + DailyText.price(earnings.epsActual(), earnings.currency()) + " Gewinn je Aktie"
                + against(earnings.epsActual(), earnings.epsEstimate(), DailyText.price(earnings.epsEstimate(), earnings.currency()), ""));
    }

    /** What a figure off the expectation means, as the calendar explains it; empty when it came as expected. */
    static String meaning(CalendarItem item) {
        EventDetails.Economic figure = CalendarText.keyFigure(item);
        if (figure == null || figure.actual() == null || figure.consensus() == null || figure.actual().value().compareTo(figure.consensus().value()) == 0) return "";
        String meaning = CalendarText.meaning(item);
        return meaning.isEmpty() ? "" : " " + meaning;
    }

    private static String against(BigDecimal actual, BigDecimal expected, String wanted, String before) {
        if (expected == null) return before.isEmpty() ? "" : " nach " + before + " beim letzten Mal";
        int side = actual.compareTo(expected);
        return side == 0 ? ", genau wie erwartet" : ", " + (side > 0 ? "mehr" : "weniger") + " als die erwarteten " + wanted;
    }
}
