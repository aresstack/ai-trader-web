package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.events.EventDetails;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** What came out today: the figure that was published next to the one that was expected. */
final class Published {
    /** From this weight on it is worth saying that a figure is out although nobody knows it yet. */
    private static final int AWAITED = 9;
    private static final int LEAST = 6;

    private Published() {
    }

    /** Whether the calendar already holds the result. */
    static boolean known(CalendarEntry entry) {
        return entry.details() instanceof EventDetails.Economic economic && economic.actual() != null
                || entry.details() instanceof EventDetails.Earnings earnings && earnings.epsActual() != null;
    }

    /**
     * The results of today, the heaviest first.
     *
     * @param without ids of dates that are told elsewhere
     */
    static List<DailyFact> facts(DailyInputs in, HeadlinePlaces places, Map<String, List<String>> names, DailySection section, Set<String> without) {
        List<DailyFact> facts = new ArrayList<>();
        for (CalendarEntry entry : in.dates()) {
            if (!entry.timing().dated() || without.contains(entry.id())) continue;
            Optional<ZonedDateTime> exact = entry.timing().exactIn(in.zone());
            LocalDate day = exact.map(ZonedDateTime::toLocalDate).orElse(entry.timing().date());
            if (!day.equals(in.today()) || exact.isPresent() && exact.get().toInstant().isAfter(in.now())) continue;
            LocalTime time = exact.map(ZonedDateTime::toLocalTime).orElse(null);
            DatePart.weigh(in, entry, day, time, places).filter(due -> due.weight() >= LEAST).ifPresent(due -> {
                String statement = statement(in, due, names);
                if (statement.isEmpty()) return;
                String subject = DatePart.subject(due, names);
                facts.add(DailyFact.of(section, subject, statement, 100 + due.weight()).named(DatePart.called(due, names)).on(day, time)
                        .from(entry.source().name(), entry.source().observedAt(), "").shownIn(DailyPlace.of(DailyPlace.Window.CALENDAR)));
            });
        }
        facts.sort(Comparator.comparingInt(DailyFact::weight).reversed());
        return facts;
    }

    private static String statement(DailyInputs in, DatePart.Due due, Map<String, List<String>> names) {
        if (due.name() != null && due.entry().details() instanceof EventDetails.Economic economic) {
            String came = (due.time() == null ? "Heute" : "Um " + DailyText.time(due.time())) + (due.name().comes().equals("kommen") ? " kamen " : " kam ") + due.name().withArticle();
            if (economic.actual() == null) {
                return due.weight() >= AWAITED && in.kind() == DailyKind.BEFORE_NEW_YORK && due.time() != null ? came + ", das Ergebnis steht noch nicht im Kalender." : "";
            }
            return came + ": " + EconomicNames.value(economic.actual()) + against(economic.actual().value(), economic.consensus() == null ? null : economic.consensus().value(),
                    EconomicNames.value(economic.consensus()), EconomicNames.value(economic.previous()));
        }
        if (due.entry().details() instanceof EventDetails.Earnings earnings && earnings.epsActual() != null) {
            return DatePart.subject(due, names) + " hat heute Zahlen vorgelegt: " + DailyText.price(earnings.epsActual(), earnings.currency()) + " Gewinn je Aktie"
                    + against(earnings.epsActual(), earnings.epsEstimate(), DailyText.price(earnings.epsEstimate(), earnings.currency()), "");
        }
        return "";
    }

    private static String against(BigDecimal actual, BigDecimal expected, String wanted, String before) {
        if (expected == null) return before.isEmpty() ? "." : " nach " + before + " beim letzten Mal.";
        int side = actual.compareTo(expected);
        return side == 0 ? ", genau wie erwartet." : ", " + (side > 0 ? "mehr" : "weniger") + " als die erwarteten " + wanted + ".";
    }
}
