package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.events.EventAssessment;
import com.aresstack.aitrader.application.events.EventNotice;
import com.aresstack.aitrader.application.events.EventWatch;
import com.aresstack.aitrader.application.events.ReportForecast;
import com.aresstack.aitrader.domain.events.EventExposure;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.HoldingPeriod;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sets the planned holding time of each watched plan against the event calendar. The result is
 * hints only: whether a report date falls into the holding time, and one hint per change of a
 * date. Nothing here is ever blocking, so no hint can stand in the way of a sale.
 */
final class PlanEvents implements AutoCloseable {
    /** A report date lies, or may lie, inside the planned holding time. */
    static final String REPORT_IN_HOLDING = "PLAN_REPORT_IN_HOLDING";
    /** The calendar knows no report date ahead, or the company cannot be matched; the risk is unknown, not absent. */
    static final String REPORT_UNKNOWN = "PLAN_REPORT_UNKNOWN";
    /** A date of the plan's company changed or became known since the plan was set against the calendar. */
    static final String EVENT_CHANGED = "PLAN_EVENT_CHANGED";

    private static final String PREFIX = "plan:";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private record Watched(EventSubject subject, HoldingPeriod holding) {
    }

    private final EventWatch watch;
    private final Map<String, Watched> watched = new HashMap<>();
    private final Map<String, List<EventNotice>> notices = new HashMap<>();
    private final AutoCloseable subscription;

    /** @param changed called after a notice for one of the watched plans arrived */
    PlanEvents(EventWatch watch, Runnable changed) {
        this.watch = watch;
        this.subscription = watch.onNotice(notice -> {
            synchronized (this) {
                if (!notice.watchId().startsWith(PREFIX) || !watched.containsKey(notice.watchId())) return;
                notices.computeIfAbsent(notice.watchId(), id -> new ArrayList<>()).add(notice);
            }
            changed.run();
        });
    }

    /**
     * The hints for one plan. The first call starts watching the plan's holding time; a revised
     * thesis with another deadline or holding time starts a new watch, earlier hints stay.
     */
    List<Finding> findings(TradePlan plan, Instant entry, TradingCalendar calendar, ZoneId zone) {
        EventSubject subject = PlanHolding.subject(plan);
        if (!subject.company()) {
            return List.of(Finding.info(REPORT_UNKNOWN, "Für den Basiswert ist keine ISIN bekannt; Berichtstermine im Haltezeitraum können nicht geprüft werden."));
        }
        HoldingPeriod holding = PlanHolding.of(plan, entry, calendar);
        String id = PREFIX + plan.id().value();
        List<EventNotice> heard;
        synchronized (this) {
            Watched now = new Watched(subject, holding);
            if (!now.equals(watched.get(id))) {
                watched.put(id, now);
                watch.watch(id, subject, holding);
            }
            heard = List.copyOf(notices.getOrDefault(id, List.of()));
        }
        List<Finding> findings = new ArrayList<>();
        EventAssessment current = watch.current(id).orElseGet(() -> watch.assess(subject, holding));
        switch (current.reportExposure()) {
            case INSIDE -> findings.add(Finding.warning(REPORT_IN_HOLDING, "Ein Berichtstermin liegt im geplanten Haltezeitraum" + reportDays(current, EventExposure.INSIDE) + "."));
            case POSSIBLY -> findings.add(Finding.warning(REPORT_IN_HOLDING, "Ein Berichtstermin liegt möglicherweise im geplanten Haltezeitraum" + reportDays(current, EventExposure.POSSIBLY) + "."));
            case UNKNOWN -> findings.add(Finding.info(REPORT_UNKNOWN, "Der Kalender kennt keinen eindeutigen Berichtstermin; das Berichtsrisiko im Haltezeitraum ist unbekannt, nicht ausgeschlossen."));
            case OUTSIDE -> { }
        }
        for (EventNotice notice : heard) {
            findings.add(Finding.warning(EVENT_CHANGED, notice.text() + " Bekannt seit " + DAY.format(notice.change().knownAt().atZone(zone))
                    + " (" + notice.change().source() + "). Der Hinweis sperrt keinen Verkauf."));
        }
        return findings;
    }

    private static String reportDays(EventAssessment assessment, EventExposure exposure) {
        List<String> days = assessment.events().stream()
                .filter(item -> item.kind() == EventKind.EARNINGS_RELEASE && item.exposure() == exposure && item.timing().dated())
                .map(PlanEvents::day).toList();
        return days.isEmpty() ? "" : " (" + String.join(", ", days) + ")";
    }

    private static String day(EventAssessment.Item item) {
        String day = DAY.format(item.timing().date()), source = item.source().name();
        if (item.status() != EventStatus.ESTIMATED) return day + " laut " + source;
        return "voraussichtlich um den " + day + (source.equals(ReportForecast.SOURCE) ? ", nach den Berichten der letzten Jahre geschätzt" : ", geschätzt von " + source);
    }

    /** The plan's position is closed or the plan is gone: nothing left to hint at. */
    synchronized void forget(String planId) {
        String id = PREFIX + planId;
        if (watched.remove(id) != null) watch.unwatch(id);
        notices.remove(id);
    }

    @Override public void close() {
        try {
            subscription.close();
        } catch (Exception ignored) {
            // Removing a listener cannot fail in a way that matters here.
        }
        synchronized (this) {
            watched.keySet().forEach(watch::unwatch);
            watched.clear();
            notices.clear();
        }
    }
}
