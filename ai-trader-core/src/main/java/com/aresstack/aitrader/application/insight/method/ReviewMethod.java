package com.aresstack.aitrader.application.insight.method;

import com.aresstack.aitrader.application.insight.AnalysisMethod;
import com.aresstack.aitrader.application.insight.Criterion;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.insight.HypothesisWords;
import com.aresstack.aitrader.application.insight.PriceCourse;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Finding.Signal;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Hypothesis.Direction;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportSection;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The hypothesis measured against what happened: how each named security moved since the hypothesis was worded (or since a
 * chosen day), whether that is the direction it expected, how far the price ran against it on the way, whether a measurable
 * refutation criterion has been met, and on request how the securities did against a comparison security. It is a look back
 * at observed prices; it forecasts nothing and proves no cause.
 */
public final class ReviewMethod implements AnalysisMethod {
    public static final String ID = "hypothesis_review";
    private static final DateTimeFormatter GERMAN_DAY = DateTimeFormatter.ofPattern("d.M.yyyy");
    /** Below this many trading days a move says little about a hypothesis. */
    private static final int SHORT = 5;

    @Override public String id() { return ID; }
    @Override public String version() { return "1.2"; }
    @Override public String label() { return "Rückblick"; }
    @Override public ReportKind kind() { return ReportKind.REVIEW; }
    @Override public Scope scope() { return Scope.HYPOTHESIS; }
    @Override public Duration validFor() { return Duration.ofHours(24); }

    @Override public String description() {
        return "Kursverlauf der genannten Wertpapiere seit der ersten Fassung der Hypothese oder seit einem gewählten Tag, "
                + "gemessen an der erwarteten Richtung; größter Lauf gegen die Erwartung; auf Wunsch gegenüber einem Vergleichswert.";
    }

    @Override public List<Parameter> parameters() {
        return List.of(new Parameter("since", "Tag, ab dem gemessen wird (JJJJ-MM-TT oder TT.MM.JJJJ); leer für den Tag der ersten Fassung.", ""),
                new Parameter("benchmark", "ISIN eines Vergleichswerts, z. B. eines Index-ETF; leer für keinen.", ""));
    }

    @Override public List<String> needs() {
        return List.of("Tageskurse der genannten Wertpapiere ab dem Starttag", "Tageskurse des Vergleichswerts (nur mit benchmark)");
    }

    @Override public Report run(String reportId, Run run) {
        Hypothesis hypothesis = run.hypothesis();
        Instant now = run.clock().instant();
        LocalDate today = Text.today(now);
        List<ReportSection> sections = new ArrayList<>();
        List<String> sources = new ArrayList<>();
        List<Finding> gaps = new ArrayList<>();

        LocalDate worded = Text.today(run.worded() == null ? hypothesis.changedAt() : run.worded());
        String wanted = run.parameters().getOrDefault("since", "").strip();
        LocalDate since = worded;
        if (!wanted.isEmpty()) {
            Optional<LocalDate> parsed = day(wanted);
            if (parsed.isPresent() && !parsed.get().isAfter(today)) since = parsed.get();
            else gaps.add(Finding.gap("Der Starttag „" + wanted + "“ ist kein Tag in der Vergangenheit; gemessen wird ab dem Tag der ersten Fassung."));
        }
        Direction direction = hypothesis.direction();
        String start = Text.day(since, now);
        List<Finding> stated = new ArrayList<>();
        stated.add(Finding.assumption(direction == Direction.OPEN ? "Eine Richtung ist nicht festgelegt." : "Erwartet werden " + direction.label()
                + (hypothesis.horizon().isBlank() ? "." : " (Zeitraum: " + hypothesis.horizon() + ")."), "Hypothese"));
        stated.add(Finding.fact("Gemessen wird ab dem " + start + (since.equals(worded) ? ", dem Tag der ersten Fassung." : "; die erste Fassung ist vom " + Text.day(worded, now) + "."), ""));
        if (since.isBefore(worded)) {
            stated.add(Finding.assumption("Was vor der ersten Fassung geschah, war beim Formulieren schon bekannt und prüft die Hypothese nicht.", Text.OWN));
        }
        sections.add(new ReportSection("Erwartung", stated));

        int sessions = (int) Math.max(30, ChronoUnit.DAYS.between(since, today) + 10);
        Map<Hypothesis.Security, PriceCourse> courses = new LinkedHashMap<>();
        Map<Hypothesis.Security, String> currencies = new HashMap<>();
        List<Finding> moves = new ArrayList<>();
        List<Observation> derived = new ArrayList<>();
        Instant dataAsOf = null;
        for (Hypothesis.Security security : hypothesis.instruments()) {
            Optional<Evidence.Prices> found = run.evidence().prices(security, sessions);
            if (found.isEmpty() || found.get().bars().size() < 2) {
                gaps.add(Finding.gap("Für " + security.name() + " liegen keine Tageskurse vor."));
                continue;
            }
            Evidence.Prices prices = found.get();
            if (!sources.contains(prices.sourceId())) sources.add(prices.sourceId());
            currencies.put(security, prices.currency());
            // The page shows the course from the data stock, and a hypothesis may be older than all the price picture has read into it.
            derived.addAll(prices.closes(security, since.minusDays(PriceCourse.BEFORE), now));
            Optional<PriceCourse> measured = course(security, prices, since);
            if (measured.isEmpty()) {
                gaps.add(Finding.gap("Für " + security.name() + " gibt es seit dem " + start + " noch keinen Tageskurs."));
                continue;
            }
            PriceCourse course = measured.get();
            courses.put(security, course);
            double change = course.change();
            Instant observed = course.end().day().atStartOfDay(ZoneOffset.UTC).toInstant();
            if (dataAsOf == null || observed.isAfter(dataAsOf)) dataAsOf = observed;
            derived.add(new Observation(ID, Observation.Layer.DERIVED, security.subject(), "return_since_" + since,
                    BigDecimal.valueOf(change).setScale(4, RoundingMode.HALF_UP), "", "%", observed, null, now));
            moves.add(Finding.fact(security.name() + ": " + Text.price(course.start().close(), prices.currency()) + " am " + Text.day(course.start().day(), now) + ", "
                    + Text.price(course.end().close(), prices.currency()) + " am " + Text.day(course.end().day(), now) + ".", Text.source(prices)));
            moves.add(Finding.metric(security.name() + ": " + Text.percent(change) + " in " + Text.sessions(course.sessions())
                    + course.asExpected(direction).map(expected -> expected ? ", wie erwartet." : ", anders als erwartet.").orElse("."), Text.OWN,
                    change > 0 ? Signal.UP : change < 0 ? Signal.DOWN : Signal.NONE));
            if (course.against(direction) > 0) {
                moves.add(Finding.metric(security.name() + ": zwischendurch bis zu " + Text.size(course.against(direction))
                        + (direction == Direction.RISING ? " unter" : " über") + " dem Kurs vom Anfang, also gegen die Erwartung.", Text.OWN));
            }
            if (course.late()) gaps.add(Finding.gap("Für " + security.name() + " beginnen die Tageskurse erst am " + Text.day(course.start().day(), now) + "; gemessen wird ab dort."));
            if (course.sessions() < SHORT) {
                gaps.add(Finding.gap("Für " + security.name() + " gibt es erst Kurse aus " + Text.sessions(course.sessions()) + " seit dem Anfang; das sagt über die Hypothese noch wenig."));
            }
            long age = ChronoUnit.DAYS.between(course.end().day(), today);
            if (age > 5) gaps.add(Finding.gap("Der letzte Tageskurs von " + security.name() + " ist vom " + Text.day(course.end().day(), now) + " und damit " + age + " Tage alt."));
        }
        if (hypothesis.instruments().isEmpty()) gaps.add(Finding.gap("Die Hypothese nennt kein Wertpapier, an dem sie sich messen ließe."));
        if (!moves.isEmpty()) sections.add(new ReportSection("Verlauf", moves));

        String summary = courses.isEmpty() ? "Noch nichts zu messen: seit dem " + start + " liegen keine Tageskurse vor." : balance(run, hypothesis, List.copyOf(courses.values()), since, start, sessions, sources, sections);
        if (!hypothesis.refutation().isEmpty()) {
            List<Criterion> criteria = hypothesis.refutation().stream().map(wording -> Criterion.check(wording, hypothesis.instruments(), courses::get, currencies::get)).toList();
            sections.add(new ReportSection("Widerlegt, wenn", criteria.stream().map(criterion -> stated(criterion, now)).toList()));
            long met = criteria.stream().filter(criterion -> criterion.state() == Criterion.State.MET).count();
            if (met > 0) summary += met == 1 ? " Ein Kriterium, das sie widerlegt, ist eingetreten." : " " + met + " Kriterien, die sie widerlegen, sind eingetreten.";
        }
        if (!gaps.isEmpty()) sections.add(new ReportSection("Datenlücken", gaps));
        run.record().accept(derived);
        LocalDate to = courses.values().stream().map(course -> course.end().day()).max(LocalDate::compareTo).orElse(null);
        return new Report(reportId, 0, kind(), hypothesis.subject(), hypothesis.id(), label() + " · " + hypothesis.title(), now,
                since, to, dataAsOf, id(), version(), run.parameters(), List.copyOf(sources), List.of(), summary, sections);
    }

    /** @return the summary of the report */
    private static String balance(Run run, Hypothesis hypothesis, List<PriceCourse> courses, LocalDate since, String start, int sessions, List<String> sources, List<ReportSection> sections) {
        Direction direction = hypothesis.direction();
        double average = courses.stream().mapToDouble(PriceCourse::change).average().orElse(0);
        String mean = courses.size() == 1 ? Text.percent(average) : "im Mittel " + Text.percent(average);
        List<Finding> balance = new ArrayList<>();
        String summary;
        if (direction == Direction.OPEN) {
            summary = "Seit dem " + start + " " + mean + "; eine Richtung ist nicht festgelegt.";
            balance.add(Finding.metric("Seit dem " + start + " " + mean + ".", Text.OWN));
        } else {
            long expected = courses.stream().filter(course -> course.asExpected(direction).orElse(false)).count();
            String count = expected + " von " + courses.size() + (courses.size() == 1 ? " Wertpapier wie erwartet, " : " Wertpapieren wie erwartet, ") + mean + ".";
            summary = "Seit dem " + start + " " + count;
            balance.add(Finding.metric(count, Text.OWN, average > 0 ? Signal.UP : average < 0 ? Signal.DOWN : Signal.NONE));
        }
        String benchmark = run.parameters().getOrDefault("benchmark", "").strip();
        if (!benchmark.isEmpty()) balance.add(against(run, benchmark, since, sessions, average, sources));
        balance.add(Finding.assumption("Ein Kursverlauf in die erwartete Richtung belegt nicht, dass der genannte Grund ihn ausgelöst hat.", Text.OWN));
        sections.add(new ReportSection("Bilanz", balance));
        return summary;
    }

    private static Finding stated(Criterion criterion, Instant now) {
        String text = HypothesisWords.wording(criterion) + ": " + HypothesisWords.state(criterion, Text.today(now)) + ".";
        return switch (criterion.state()) {
            case MET, NOT_MET -> Finding.metric(text, Text.OWN);
            case UNMEASURED -> Finding.gap(text);
            case YOURS -> Finding.assumption(text, "Hypothese");
        };
    }

    private static Optional<PriceCourse> course(Hypothesis.Security security, Evidence.Prices prices, LocalDate since) {
        return PriceCourse.since(since, security, prices.currency(), prices.bars().stream().map(bar -> new PriceCourse.Point(bar.day(), bar.close())).toList());
    }

    private static Finding against(Run run, String benchmark, LocalDate since, int sessions, double average, List<String> sources) {
        Optional<Evidence.Prices> found = run.evidence().prices(new Hypothesis.Security(benchmark, "", benchmark), sessions);
        Optional<PriceCourse> base = found.flatMap(prices -> course(new Hypothesis.Security(benchmark, "", benchmark), prices, since));
        if (base.isEmpty()) return Finding.gap("Für den Vergleichswert " + benchmark + " liegen seit dem Anfang keine Tageskurse vor.");
        if (!sources.contains(found.get().sourceId())) sources.add(found.get().sourceId());
        double lead = average - base.get().change();
        return Finding.metric("Vergleichswert " + benchmark + ": " + Text.percent(base.get().change()) + " in derselben Zeit; "
                + (lead >= 0 ? "Vorsprung " : "Rückstand ") + Text.number(Math.abs(lead), 1) + " Prozentpunkte.", Text.OWN);
    }

    private static Optional<LocalDate> day(String text) {
        try {
            return Optional.of(LocalDate.parse(text));
        } catch (DateTimeParseException notIso) {
            try {
                return Optional.of(LocalDate.parse(text, GERMAN_DAY));
            } catch (DateTimeParseException neither) {
                return Optional.empty();
            }
        }
    }
}
