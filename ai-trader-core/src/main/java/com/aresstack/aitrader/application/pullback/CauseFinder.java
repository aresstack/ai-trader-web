package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.FallDay;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackNature;
import com.aresstack.aitrader.domain.pullback.PullbackParts;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Orders what was reported about a company by how well it explains a fall. Only what fits the time
 * of the fall counts, and only what somebody published; without such a report the finding says that
 * there is none. Market and sector are reasons that follow from the prices themselves.
 */
public final class CauseFinder {
    /** A reason needs at least this strength to be called one. */
    static final double CONVINCING = 0.3;
    /** Of something that is true but explains only a small part. */
    private static final double LEAST = 0.2;
    /** Articles about the fall appear in the hours after the close. */
    private static final Duration HINDSIGHT = Duration.ofHours(16);
    /** News of the trading day before may take until the next opening to be understood. */
    private static final Duration RUN_UP = Duration.ofHours(8);
    private static final int REPORTS_PER_KIND = 5;
    private static final int OTHERS = 8;

    private record Rated(CauseCandidate candidate, CauseKind kind, double strength) { }

    /**
     * @param company name of the company, so that it is not taken for a part of the news
     * @param days days that carry the fall, the heaviest first
     * @param parts market, sector and company; null when unknown
     * @param adjustment dividend or split within the fall; null when there is none
     * @param zone time zone of the home market
     */
    public CauseFinding find(String company, PullbackDrop drop, List<FallDay> days, PullbackParts parts, PriceAdjustment adjustment,
                             Collection<CauseCandidate> candidates, List<String> silent, ZoneId zone, Instant now) {
        List<PullbackCause> causes = new ArrayList<>();
        List<Rated> others = new ArrayList<>();
        double own = parts == null ? 1 : Math.max(parts.share(parts.company()), 0);
        // News of a company that fell no more than its market explains little of the fall.
        double weight = 0.45 + 0.55 * Math.min(1, own / 0.6);
        Map<CauseKind, List<Rated>> byKind = new EnumMap<>(CauseKind.class);
        for (CauseCandidate candidate : candidates) {
            HeadlineRules.Reading reading = candidate.kind() != null ? new HeadlineRules.Reading(candidate.kind(), weight(candidate.kind()))
                    : HeadlineRules.read(candidate.report().headline(), company);
            // Found by the name alone it may be a namesake who is bankrupt.
            if (reading.kind().grave() && !candidate.report().certain()) reading = HeadlineRules.TROUBLE;
            if (reading.weight() <= 0) continue;
            double strength = reading.weight() * timing(candidate.report(), days, zone) * (candidate.report().certain() ? 1 : 0.7);
            if (reading.kind().reach() != CauseKind.Reach.PASSING && reading.kind() != CauseKind.DIVIDEND) strength *= weight;
            if (strength <= 0) continue;
            if (strength < CONVINCING) {
                others.add(new Rated(candidate, reading.kind(), strength));
                continue;
            }
            byKind.computeIfAbsent(reading.kind(), kind -> new ArrayList<>()).add(new Rated(candidate, reading.kind(), strength));
        }
        adjusted(drop, adjustment, byKind, others, causes);
        byKind.forEach((kind, rated) -> causes.add(cause(kind, rated)));
        around(parts, causes);
        // That everything may be lost matters more than whatever else was reported.
        causes.sort(Comparator.comparing((PullbackCause cause) -> cause.kind().grave()).thenComparingDouble(PullbackCause::strength).reversed());
        return CauseFinding.of(causes, reports(others, OTHERS), silent, now);
    }

    /**
     * The part that never was a loss comes first when it is most of the fall, and last when it is only a piece of it.
     * A dividend that cannot be seen in the price explains nothing.
     */
    private static void adjusted(PullbackDrop drop, PriceAdjustment adjustment, Map<CauseKind, List<Rated>> byKind, List<Rated> others, List<PullbackCause> causes) {
        CauseKind kind = adjustment == null ? null : adjustment.kind() == PriceAdjustment.Kind.SPLIT ? CauseKind.SPLIT : CauseKind.DIVIDEND;
        List<Rated> paid = byKind.remove(CauseKind.DIVIDEND);
        if (kind != CauseKind.DIVIDEND && paid != null) others.addAll(paid);
        List<Rated> stated = kind == CauseKind.DIVIDEND ? paid : kind == null ? null : byKind.remove(kind);
        if (kind == null || kind == CauseKind.DIVIDEND && stated == null) return;
        List<CauseReport> reports = stated == null ? List.of() : stated.stream().map(rated -> rated.candidate().report()).toList();
        boolean most = adjustment.explains(drop.percent());
        String sentence = kind == CauseKind.SPLIT ? "Aktiensplit " + adjustment.detail() + ": mehr Stücke zu kleinerem Kurs"
                : "Dividendenabschlag" + (adjustment.detail().isEmpty() ? "" : " " + adjustment.detail());
        if (!most) sentence += ", das ist nur ein Teil des Rückgangs";
        causes.add(new PullbackCause(kind, sentence, reports, most ? 1 : LEAST));
    }

    /** What the prices of the others say. */
    private static void around(PullbackParts parts, List<PullbackCause> causes) {
        if (parts == null) return;
        double market = parts.share(parts.market());
        double sector = parts.sector() == null ? 0 : parts.share(parts.sector());
        PullbackNature nature = parts.nature();
        if (nature == PullbackNature.WITH_MARKET || nature == PullbackNature.MIXED && market >= 0.35) {
            merge(causes, new PullbackCause(CauseKind.MARKET, "mit dem Gesamtmarkt gefallen (" + parts.marketName() + ")", List.of(), Math.min(0.9, 0.3 + market * 0.7)));
        }
        if (nature == PullbackNature.WITH_SECTOR || nature == PullbackNature.MIXED && sector >= 0.35) {
            merge(causes, new PullbackCause(CauseKind.SECTOR, "mit der Branche gefallen" + (parts.sectorName().isEmpty() ? "" : " (" + parts.sectorName() + ")"), List.of(),
                    Math.min(0.9, 0.3 + sector * 0.7)));
        }
    }

    /** A headline about the same thing becomes the evidence of what the prices say. */
    private static void merge(List<PullbackCause> causes, PullbackCause measured) {
        for (int i = 0; i < causes.size(); i++) {
            PullbackCause reported = causes.get(i);
            if (reported.kind() != measured.kind()) continue;
            causes.set(i, new PullbackCause(measured.kind(), measured.sentence(), reported.reports(), Math.max(measured.strength(), reported.strength())));
            return;
        }
        causes.add(measured);
    }

    private static PullbackCause cause(CauseKind kind, List<Rated> rated) {
        List<CauseReport> reports = reports(rated, REPORTS_PER_KIND);
        long sources = reports.stream().map(report -> report.source().toLowerCase(Locale.ROOT)).distinct().count();
        double strength = rated.getFirst().strength() + Math.min(0.12, (sources - 1) * 0.04);
        String sentence = rated.stream().map(each -> each.candidate().sentence()).filter(text -> !text.isEmpty()).findFirst().orElse("");
        return new PullbackCause(kind, sentence, reports, strength);
    }

    /** The best ones first; the same agency text appears at many places, once is enough. */
    private static List<CauseReport> reports(List<Rated> rated, int most) {
        rated.sort(Comparator.comparingDouble(Rated::strength).reversed());
        Set<String> titles = new HashSet<>();
        List<CauseReport> reports = new ArrayList<>();
        for (Rated each : rated) {
            CauseReport report = each.candidate().report();
            if (reports.size() < most && titles.add(report.headline().toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", ""))) reports.add(report);
        }
        return reports;
    }

    /** 1 when it was published between the close before and the close of a day of the fall, less just outside, 0 far from it. */
    static double timing(CauseReport report, List<FallDay> days, ZoneId zone) {
        double best = 0;
        double heaviest = days.stream().mapToDouble(day -> Math.abs(day.percent())).max().orElse(1);
        for (FallDay day : days) {
            double share = heaviest == 0 ? 1 : 0.6 + 0.4 * Math.abs(day.percent()) / heaviest;
            best = Math.max(best, share * fit(report, day, zone));
        }
        return best;
    }

    private static double fit(CauseReport report, FallDay day, ZoneId zone) {
        if (report.at() == null) {
            LocalDate before = day.from().atZone(zone).toLocalDate();
            boolean between = report.day().isAfter(before) && report.day().isBefore(day.day());
            // Between the two closes lie the evening before and, over a weekend, the days in between.
            if (report.day().equals(day.day())) return report.phase() == MarketPhase.AFTER_CLOSE ? 0 : 0.97;
            if (report.day().equals(before)) return report.phase() == MarketPhase.AFTER_CLOSE ? 1 : report.phase() == MarketPhase.UNKNOWN ? 0.85 : 0.3;
            return between ? 0.9 : 0;
        }
        Instant at = report.at();
        if (!at.isBefore(day.from()) && !at.isAfter(day.until())) return 1;
        if (at.isAfter(day.until()) && !at.isAfter(day.until().plus(HINDSIGHT))) return 0.6;
        if (at.isBefore(day.from()) && !at.isBefore(day.from().minus(RUN_UP))) return 0.5;
        return 0;
    }

    /** Of what a source names itself: figures from the calendar are certain, managers who sell are many. */
    private static double weight(CauseKind kind) {
        return switch (kind) {
            case EARNINGS -> 0.9;
            case INSIDER -> 0.42;
            case DIVIDEND, SPLIT -> 0.6;
            case REPORT -> 0.35;
            default -> HeadlineRules.weight(kind);
        };
    }
}
