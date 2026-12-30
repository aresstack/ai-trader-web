package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.Effect;
import com.aresstack.aitrader.application.impact.Source;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.Certainty;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** What happened in the world while the reader was away, from the events the program follows anyway. */
final class WorldReader {
    /** Only the most reported events are followed through to industries and shares. */
    private static final int LOOKED_AT = 6;
    private static final int TOLD = 3;
    private static final int HEADLINES = 4;
    private static final int EFFECTS = 5;
    /** So many reports a date of the day is worth: the morning told to watch it, so the evening comes back to it. */
    private static final int DUE = 6;

    private final DailyDesk desk;
    private final DailyKind kind;
    private final Instant now;

    WorldReader(DailyDesk desk, DailyKind kind, Instant now) {
        this.desk = desk;
        this.kind = kind;
        this.now = now;
    }

    /**
     * An event with what was reported about it in the period.
     *
     * @param occasion what the calendar had for it that day; null for nothing
     */
    private record Period(WorldCase worldCase, List<CaseReport> reports, DailyInputs.Occasion occasion) {
        /** How much it was in the news: a report many sources carried counts more than one of a single source. */
        int weight() {
            return reports.stream().mapToInt(report -> 1 + Math.min(3, report.carriers() - 1)).sum() + (occasion == null ? 0 : DUE);
        }
    }

    /** Null when the program does not follow the world or no source answered yet. */
    DailyInputs.World read() {
        WorldImpact impact = desk.services().find(WorldImpact.class).orElse(null);
        if (impact == null) return null;
        WorldCases.Board board = impact.cases().read();
        if (board.readAt() == null) return null;
        Instant from = WorldPart.start(kind, now, desk.zone());
        List<Period> reported = board.cases().stream().map(worldCase -> new Period(worldCase, worldCase.reports().stream().filter(report -> within(report, from)).toList(), null))
                .filter(period -> !period.reports().isEmpty()).sorted(Comparator.comparingInt(Period::weight).reversed()).toList();
        Map<String, DailyInputs.Occasion> occasions = kind == DailyKind.EVENING ? occasions(impact.dates(), reported) : Map.of();
        List<Period> periods = reported.stream().map(period -> new Period(period.worldCase(), period.reports(), occasions.get(period.worldCase().id())))
                .sorted(Comparator.comparingInt(Period::weight).reversed()).toList();
        long reports = Stream.concat(periods.stream().flatMap(period -> period.reports().stream()), board.others().stream().filter(report -> within(report, from)))
                .map(CaseReport::id).distinct().count();
        // One report alone is no event yet, unless it reaches something the user owns or was waited for.
        List<DailyInputs.Affair> affairs = periods.stream().limit(LOOKED_AT).map(period -> affair(impact, period))
                .filter(affair -> affair.reports() > 1 || !affair.own().isEmpty() || affair.occasion() != null)
                .sorted(Comparator.comparingInt(WorldReader::matters).reversed()).limit(TOLD).toList();
        return new DailyInputs.World((int) reports, affairs);
    }

    /**
     * The dates of today for which the calendar knows no figure, by the event they belong to: a summit, an election, a release
     * whose source names the day alone. A hearing about the tariffs of fourteen countries belongs to many events; it is
     * told once, with the one most in the news.
     */
    private Map<String, DailyInputs.Occasion> occasions(CaseDates calendar, List<Period> reported) {
        LocalDateTime moment = LocalDateTime.ofInstant(now, GermanMoment.ZONE);
        Map<String, List<CaseDates.Ahead>> dates = calendar.of(reported.stream().map(Period::worldCase).toList());
        Map<String, DailyInputs.Occasion> occasions = new HashMap<>();
        Set<String> told = new HashSet<>();
        for (Period period : reported) {
            String id = period.worldCase().id();
            for (CaseDates.Ahead date : dates.getOrDefault(id, List.of())) {
                boolean come = date.dayKnown() && date.first().equals(moment.toLocalDate()) && (!date.moment().exact() || !date.moment().time().isAfter(moment.toLocalTime()));
                if (come && date.note().isEmpty() && told.add(date.title())) occasions.putIfAbsent(id, new DailyInputs.Occasion(date.title(), date.publisher(), date.url()));
            }
        }
        return occasions;
    }

    private boolean within(CaseReport report, Instant from) {
        return report.time() != null && !report.time().isBefore(from) && !report.time().isAfter(now);
    }

    /** How much an event is in the news, and more when it reaches the user's own securities or was due that day. */
    private static int matters(DailyInputs.Affair affair) {
        return affair.reports() + (affair.own().isEmpty() ? 0 : 4) + (affair.reported() ? 1 : 0) + (affair.occasion() == null ? 0 : DUE);
    }

    private DailyInputs.Affair affair(WorldImpact world, Period period) {
        WorldCase worldCase = period.worldCase();
        CaseImpact impact = world.impact(worldCase, null);
        List<DailyInputs.Effect> industries = impact.industries().stream().filter(step -> clear(step.effect()) && !step.reasons().isEmpty())
                .limit(EFFECTS).map(step -> effect(step.title(), "", step.effect(), step.certainty(), step.reasons().getFirst())).toList();
        List<DailyInputs.Effect> own = impact.own().stream().filter(step -> clear(step.effect()) && !step.reasons().isEmpty())
                .limit(EFFECTS).map(step -> effect(step.company().name(), step.company().isin(), step.effect(), step.certainty(), step.reasons().getFirst())).toList();
        List<DailyInputs.Headline> headlines = period.reports().stream().sorted(Comparator.comparingInt(CaseReport::carriers).reversed().thenComparing(CaseReport::time, Comparator.reverseOrder()))
                .limit(HEADLINES).map(this::headline).toList();
        return new DailyInputs.Affair(worldCase.id(), worldCase.title(), period.reports().size(), period.occasion(), worldCase.words(impact.assumed()), impact.reported(), headlines, industries, own);
    }

    private static boolean clear(Effect effect) {
        return effect == Effect.HELPS || effect == Effect.HURTS;
    }

    private static DailyInputs.Effect effect(String who, String isin, Effect effect, Certainty certainty, CaseImpact.Reason reason) {
        Source source = reason.sources().isEmpty() ? null : reason.sources().getFirst();
        return new DailyInputs.Effect(who, isin, effect == Effect.HELPS, certainty == Certainty.GUESS, reason.text(), source == null ? "" : source.describe(), source == null ? "" : source.url());
    }

    /** In German as far as somebody had it translated already; asking for a translation would cost money nobody agreed to. */
    private DailyInputs.Headline headline(CaseReport report) {
        String text = desk.services().find(NewsInGerman.class).flatMap(known -> known.headline(report.headline())).orElse(report.headline());
        return new DailyInputs.Headline(report.id(), report.time(), text, NewsRanking.german(text), report.origin(), report.url());
    }
}
