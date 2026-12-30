package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.EarningsHistory;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.TradeIdea;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

/** The dates behind and ahead, and what became of the program's own trade ideas. */
final class DateReader {
    private static final int DAYS_BACK = 7;
    private static final int DAYS_AHEAD = 10;
    private static final int IDEAS = 6;

    private final DailyDesk desk;
    private final DailyKind kind;
    private final LocalDate today;

    DateReader(DailyDesk desk, DailyKind kind, Instant now) {
        this.desk = desk;
        this.kind = kind;
        today = now.atZone(desk.zone()).toLocalDate();
    }

    /** Asks the calendar's sources once more, because a figure published an hour ago is what an evening is about. */
    List<DailyInputs.Appointment> dates() {
        CalendarReader calendar = desk.services().find(CalendarReader.class).orElse(null);
        if (calendar == null) return List.of();
        desk.services().find(EventCalendar.class).ifPresent(source -> source.refresh(EventQuery.between(today.minusDays(1), DatePart.span(kind, today)[1])));
        EarningsHistory history = desk.services().find(EarningsHistory.class).orElse(null);
        return calendar.between(today.minusDays(DAYS_BACK), today.plusDays(DAYS_AHEAD)).stream().map(item -> new DailyInputs.Appointment(item, usual(history, item))).toList();
    }

    /** How far the price usually jumps after the results of an own company; what is not known yet is there for the next report. */
    private Double usual(EarningsHistory history, CalendarItem item) {
        if (history == null || item.group() != CalendarItem.Group.REPORT || !item.mine() || item.day().isBefore(today)) return null;
        OptionalDouble known = history.usual(item.entry().subject());
        if (known.isEmpty()) history.request(item.entry().subject());
        return known.isPresent() ? known.getAsDouble() : null;
    }

    /** Ideas that ended or came up since the last report of this kind. */
    List<DailyInputs.Idea> ideas() {
        TradeIdeas ideas = desk.services().find(TradeIdeas.class).orElse(null);
        if (ideas == null) return List.of();
        LocalDate since = kind == DailyKind.WEEK ? today.minusDays(6) : kind == DailyKind.MORNING ? today.minusDays(1) : today;
        List<DailyInputs.Idea> told = new ArrayList<>();
        for (IdeaEntry entry : ideas.book().entries()) {
            if (entry.hidden() || told.size() == IDEAS) continue;
            LocalDate day = entry.open() ? entry.idea().createdAt().atZone(desk.zone()).toLocalDate() : entry.outcome().day();
            if (!day.isBefore(since)) told.add(idea(entry));
        }
        return told;
    }

    private static DailyInputs.Idea idea(IdeaEntry entry) {
        TradeIdea idea = entry.idea();
        String name = DailyNames.brief(idea.security().name());
        String currency = idea.security().currency();
        IdeaOutcome outcome = entry.outcome();
        String result = Math.abs(outcome.percent()) < DailyText.STILL ? "ohne Gewinn und Verlust" : "mit " + DailyText.percent(outcome.percent()) + (outcome.percent() > 0 ? " Gewinn" : " Verlust");
        return switch (outcome.state()) {
            case OPEN -> new DailyInputs.Idea(name, DailyInputs.Idea.State.NEW, "Neu bei den Ideen: " + name + " mit einem Ziel bei " + DailyText.at(idea.levels().target(), currency)
                    + " und einem Stopp bei " + DailyText.at(idea.levels().stop(), currency) + ".");
            case TARGET -> new DailyInputs.Idea(name, DailyInputs.Idea.State.TARGET, "Die Idee zu " + name + " hat ihr Ziel bei " + DailyText.at(outcome.price(), currency) + " erreicht, " + result + ".");
            case STOP -> new DailyInputs.Idea(name, DailyInputs.Idea.State.STOP, "Die Idee zu " + name + " endete am Stopp bei " + DailyText.at(outcome.price(), currency) + ", " + result + ".");
            case EXPIRED -> new DailyInputs.Idea(name, DailyInputs.Idea.State.EXPIRED, "Die Idee zu " + name + " ist abgelaufen, " + result + ".");
        };
    }
}
