package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Hypothesis.Direction;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Everything there is to read about one hypothesis, put together from what is stored: what its securities did since it was
 * worded, what speaks for it and what against it, whether something has refuted it, what a language model made of it, and the
 * reports all this is taken from. Reading it computes nothing new, asks nobody and costs nothing.
 *
 * @param worded        the day of its first wording; the prices are measured from there
 * @param courses       one for each security whose prices are known
 * @param directed      whether it expects a direction; else the two sides are rising and falling prices
 * @param assessment    null when no language model was ever asked
 * @param sheets        the reports behind it: the news, then what there is on each security, then notes
 * @param missing       the data that would be needed and is not there
 */
public record HypothesisPage(Hypothesis hypothesis, LocalDate worded, List<PriceCourse> courses, List<Criterion> criteria, boolean directed,
                             List<Side> supporting, List<Side> contradicting, Assessment assessment, List<Sheet> sheets, List<String> missing) {
    /** The reader lives here, whatever zone the computer is set to. */
    public static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** The stock holds the closes of some days before the first wording, so that a weekend does not hide the start. */
    private static final int BEFORE = 12;
    private static final List<ReportKind> RANK = List.of(ReportKind.GEOPOLITICAL, ReportKind.TECHNICAL, ReportKind.FUNDAMENTAL, ReportKind.NOTE);

    /**
     * What one security contributes to one side.
     *
     * @param security null for what is about the hypothesis as a whole
     */
    public record Side(Hypothesis.Security security, List<Finding> findings) {
        public Side {
            findings = List.copyOf(findings);
        }
    }

    /**
     * One report to open.
     *
     * @param subject the company it is about; empty when it is about the hypothesis, or a note
     */
    public record Sheet(Report report, String subject, Insights.Freshness freshness) {
        /** What it is, e.g. "Kursbild"; a note has a title of its own. */
        public String title() {
            return report.kind() == ReportKind.NOTE ? report.title() : report.kind().label();
        }
    }

    public HypothesisPage {
        Objects.requireNonNull(hypothesis, "hypothesis");
        Objects.requireNonNull(worded, "worded");
        courses = List.copyOf(courses);
        criteria = List.copyOf(criteria);
        supporting = List.copyOf(supporting);
        contradicting = List.copyOf(contradicting);
        sheets = List.copyOf(sheets);
        missing = List.copyOf(missing);
    }

    /** The day the time frame ends that was given with it, counted from the day it was worded; empty when it names no single span or day. */
    public Optional<LocalDate> until() {
        if (hypothesis.horizon().isBlank()) return Optional.empty();
        try {
            return Optional.of(worded.plusDays(OpinionText.days(hypothesis.horizon(), worded)));
        } catch (IllegalArgumentException somethingElse) {
            return Optional.empty();
        }
    }

    /** Whether its time is up although nobody has said yet what became of it. */
    public boolean over(LocalDate today) {
        return hypothesis.state() == Hypothesis.State.OPEN && until().filter(end -> end.isBefore(today)).isPresent();
    }

    /** @param newest the newest version of every stored report */
    static HypothesisPage of(Insights insights, Hypothesis hypothesis, List<Report> newest) {
        LocalDate worded = LocalDate.ofInstant(insights.worded(hypothesis), ZONE);
        Map<Hypothesis.Security, PriceCourse> courses = new LinkedHashMap<>();
        Map<Hypothesis.Security, String> currencies = new HashMap<>();
        for (Hypothesis.Security security : hypothesis.instruments()) {
            List<Observation> closes = insights.observations().read(security.subject(), "close", worded.minusDays(BEFORE).atStartOfDay().toInstant(ZoneOffset.UTC), null);
            if (closes.isEmpty()) continue;
            // Prices of another venue in another currency may lie beside them; the newest currency counts.
            String currency = closes.getLast().unit();
            currencies.put(security, currency);
            PriceCourse.since(worded, security, currency, closes.stream().filter(close -> close.unit().equals(currency)).map(close -> new PriceCourse.Point(LocalDate.ofInstant(close.observedAt(), ZoneOffset.UTC), close.number())).toList())
                    .ifPresent(course -> courses.put(security, course));
        }
        List<Report> mine = Insights.about(hypothesis, newest);
        List<Report> partials = mine.stream().filter(report -> RANK.contains(report.kind()) && report.kind() != ReportKind.NOTE)
                .sorted(Comparator.comparingInt((Report report) -> place(hypothesis, report)).thenComparingInt(report -> RANK.indexOf(report.kind()))).toList();
        Weighing weighing = Weighing.of(hypothesis, partials);
        List<Report> sheets = new ArrayList<>(partials);
        mine.stream().filter(report -> report.kind() == ReportKind.NOTE).forEach(sheets::add);
        Map<String, Report> byId = newest.stream().collect(Collectors.toMap(Report::id, report -> report, (first, second) -> first));
        Set<String> missing = new LinkedHashSet<>();
        mine.stream().filter(report -> report.kind() == ReportKind.REVIEW).forEach(review -> gaps(review, missing));
        partials.forEach(partial -> gaps(partial, missing));
        return new HypothesisPage(hypothesis, worded, List.copyOf(courses.values()),
                hypothesis.refutation().stream().map(wording -> Criterion.check(wording, hypothesis.instruments(), courses::get, currencies::get)).toList(),
                weighing.directed(), sides(hypothesis, weighing.supporting()), sides(hypothesis, weighing.contradicting()),
                Assessment.of(insights.versions(ReportKind.SYNTHESIS.id() + "/" + hypothesis.subject()), byId::get),
                sheets.stream().map(report -> new Sheet(report, subject(hypothesis, report), insights.freshness(report))).toList(), List.copyOf(missing));
    }

    /** First what is about the hypothesis as a whole, then the securities in the order it names them. */
    private static int place(Hypothesis hypothesis, Report report) {
        for (int index = 0; index < hypothesis.instruments().size(); index++) if (hypothesis.instruments().get(index).subject().equals(report.subject())) return index;
        return -1;
    }

    private static String subject(Hypothesis hypothesis, Report report) {
        int place = place(hypothesis, report);
        return place < 0 ? "" : hypothesis.instruments().get(place).name();
    }

    private static List<Side> sides(Hypothesis hypothesis, List<Weighing.Argument> arguments) {
        Map<Integer, List<Finding>> bySecurity = new LinkedHashMap<>();
        for (Weighing.Argument argument : arguments) bySecurity.computeIfAbsent(place(hypothesis, argument.report()), place -> new ArrayList<>()).add(argument.finding());
        return bySecurity.entrySet().stream().map(entry -> new Side(entry.getKey() < 0 ? null : hypothesis.instruments().get(entry.getKey()), entry.getValue())).toList();
    }

    private static void gaps(Report report, Set<String> missing) {
        report.findings().stream().filter(finding -> finding.kind() == Finding.Kind.GAP).map(Finding::text).forEach(missing::add);
    }

    /** When the newest of its reports was computed; null when there is none. */
    public Instant asOf() {
        return sheets.stream().map(Sheet::report).filter(report -> report.kind() != ReportKind.NOTE).map(Report::createdAt).max(Comparator.naturalOrder()).orElse(null);
    }

    /** Whether something has happened that refutes it by its own measure. */
    public boolean refuted() {
        return criteria.stream().anyMatch(criterion -> criterion.state() == Criterion.State.MET);
    }

    /** Whether there is a price since for everything it is measured by. */
    public boolean measured() {
        return courses.size() == hypothesis.instruments().size() && criteria.stream().noneMatch(criterion -> criterion.state() == Criterion.State.UNMEASURED);
    }

    /** How many findings there are on one side. */
    public static int count(List<Side> sides) {
        return sides.stream().mapToInt(side -> side.findings().size()).sum();
    }

    public int asExpected() {
        return (int) courses.stream().filter(course -> course.asExpected(hypothesis.direction()).orElse(false)).count();
    }

    /** How the prices went against what was expected, for a list; empty while nothing is measured. */
    public String balance() {
        if (courses.isEmpty()) return "";
        if (hypothesis.direction() == Direction.OPEN) return courses.size() == 1 ? "1 Kurs gemessen" : courses.size() + " Kurse gemessen";
        if (courses.size() == 1) return HypothesisWords.verdict(courses.getFirst(), hypothesis.direction());
        return asExpected() + " von " + courses.size() + " wie erwartet";
    }
}
