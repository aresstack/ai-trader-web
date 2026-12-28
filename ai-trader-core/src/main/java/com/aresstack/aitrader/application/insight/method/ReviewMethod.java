package com.aresstack.aitrader.application.insight.method;

import com.aresstack.aitrader.application.insight.AnalysisMethod;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Finding.Signal;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Hypothesis.Direction;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportSection;
import com.aresstack.aitrader.domain.insight.Threshold;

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
import java.util.List;
import java.util.Optional;

/**
 * The hypothesis measured against what happened: how each named security moved since the hypothesis was worded
 * (or since a chosen day), whether that is the direction it expected, how far the price ran against it on the
 * way, and on request how the securities did against a comparison security. It is a look back at observed
 * prices; it forecasts nothing and proves no cause.
 */
public final class ReviewMethod implements AnalysisMethod {
    public static final String ID = "hypothesis_review";
    private static final DateTimeFormatter GERMAN_DAY = DateTimeFormatter.ofPattern("d.M.yyyy");
    /** Below this many trading days a move says little about a hypothesis. */
    private static final int SHORT = 5;

    @Override public String id() { return ID; }
    @Override public String version() { return "1.1"; }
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

    /** One security between the start day and its newest bar. */
    private record Move(Hypothesis.Security security, Evidence.Bar start, Evidence.Bar end, int sessions, double change,
                        double lowest, double highest, boolean startedLate, List<Evidence.Bar> since) {
        /** The furthest the price stood on the wrong side of the start price, as a negative percentage; 0 when never. */
        double against(Direction direction) {
            return direction == Direction.RISING ? lowest : -highest;
        }
    }

    @Override public Report run(String reportId, Run run) {
        Hypothesis hypothesis = run.hypothesis();
        Instant now = run.clock().instant();
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        List<ReportSection> sections = new ArrayList<>();
        List<String> sources = new ArrayList<>();
        List<Finding> gaps = new ArrayList<>();

        LocalDate worded = LocalDate.ofInstant(run.worded() == null ? hypothesis.changedAt() : run.worded(), ZoneOffset.UTC);
        String wanted = run.parameters().getOrDefault("since", "").strip();
        LocalDate since = worded;
        if (!wanted.isEmpty()) {
            Optional<LocalDate> parsed = day(wanted);
            if (parsed.isPresent() && !parsed.get().isAfter(today)) {
                since = parsed.get();
            } else {
                gaps.add(Finding.gap("Der Starttag „" + wanted + "“ ist kein Tag in der Vergangenheit; gemessen wird ab der ersten Fassung."));
            }
        }
        Direction direction = hypothesis.direction();
        List<Finding> stated = new ArrayList<>();
        stated.add(Finding.assumption("Erwartet werden " + direction.label()
                + (hypothesis.horizon().isBlank() ? "" : " im Zeitraum " + hypothesis.horizon()) + ".", "Hypothese v" + hypothesis.version()));
        stated.add(Finding.fact("Gemessen wird ab dem " + Text.day(since) + (since.equals(worded)
                ? ", dem Tag der ersten Fassung." : "; die erste Fassung ist vom " + Text.day(worded) + "."), ""));
        if (since.isBefore(worded)) {
            stated.add(Finding.assumption("Der Starttag liegt vor der ersten Fassung. Was davor geschah, war beim Formulieren "
                    + "schon bekannt und prüft die Hypothese nicht.", ID));
        }
        sections.add(new ReportSection("Erwartung", stated));

        int sessions = (int) Math.max(30, ChronoUnit.DAYS.between(since, today) + 10);
        List<Move> moves = new ArrayList<>();
        List<Finding> course = new ArrayList<>();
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
            Optional<Move> measured = move(security, prices.bars(), since);
            if (measured.isEmpty()) {
                gaps.add(Finding.gap("Für " + security.name() + " gibt es seit dem " + Text.day(since) + " noch keinen Tageskurs."));
                continue;
            }
            Move move = measured.get();
            moves.add(move);
            Instant observed = move.end().day().atStartOfDay(ZoneOffset.UTC).toInstant();
            if (dataAsOf == null || observed.isAfter(dataAsOf)) dataAsOf = observed;
            derived.add(new Observation(ID, Observation.Layer.DERIVED, security.subject(), "return_since_" + since,
                    BigDecimal.valueOf(move.change()).setScale(4, RoundingMode.HALF_UP), "", "%", observed, null, now));
            String source = prices.sourceId() + (prices.venue().isBlank() ? "" : " · " + prices.venue());
            course.add(Finding.fact(security.name() + ": " + Text.number(move.start().close()) + " " + prices.currency() + " am "
                    + Text.day(move.start().day()) + ", " + Text.number(move.end().close()) + " " + prices.currency() + " am "
                    + Text.day(move.end().day()) + ".", source));
            course.add(Finding.metric(security.name() + ": " + Text.percent(move.change()) + " in " + move.sessions()
                    + " Handelstagen" + verdict(direction, move.change()) + ".", ID,
                    move.change() > 0 ? Signal.UP : move.change() < 0 ? Signal.DOWN : Signal.NONE));
            if (direction != Direction.OPEN && move.against(direction) < 0) {
                course.add(Finding.metric(security.name() + ": zwischenzeitlich bis zu " + Text.percent(-move.against(direction)
                        * (direction == Direction.RISING ? -1 : 1)) + (direction == Direction.RISING ? " unter" : " über")
                        + " dem Startkurs, also gegen die Erwartung.", ID));
            }
            if (move.startedLate()) {
                gaps.add(Finding.gap("Für " + security.name() + " beginnen die Tageskurse erst am " + Text.day(move.start().day())
                        + "; gemessen wird ab dort."));
            }
            if (move.sessions() < SHORT) {
                gaps.add(Finding.gap("Für " + security.name() + " liegen erst " + move.sessions()
                        + " Handelstage seit dem Starttag vor; das sagt über die Hypothese noch wenig."));
            }
            long age = ChronoUnit.DAYS.between(move.end().day(), today);
            if (age > 5) {
                gaps.add(Finding.gap("Der letzte Tageskurs von " + security.name() + " ist vom " + Text.day(move.end().day())
                        + " und damit " + age + " Tage alt."));
            }
        }
        if (hypothesis.instruments().isEmpty()) {
            gaps.add(Finding.gap("Die Hypothese nennt kein Wertpapier, an dem sie gemessen werden könnte."));
        }
        if (!course.isEmpty()) sections.add(new ReportSection("Verlauf seit dem Starttag", course));

        String summary;
        if (moves.isEmpty()) {
            summary = "Kein Rückblick möglich: es liegen keine Tageskurse seit dem " + Text.day(since) + " vor.";
        } else {
            double average = moves.stream().mapToDouble(Move::change).average().orElse(0);
            List<Finding> balance = new ArrayList<>();
            if (direction == Direction.OPEN) {
                balance.add(Finding.metric("Mittel der " + moves.size() + " Wertpapiere: " + Text.percent(average)
                        + ". Die Hypothese nennt keine Richtung, an der das zu messen wäre.", ID));
                summary = "Seit dem " + Text.day(since) + " im Mittel " + Text.percent(average) + " bei " + moves.size()
                        + " Wertpapieren; die Hypothese nennt keine Richtung.";
            } else {
                long asExpected = moves.stream().filter(move -> expected(direction, move.change())).count();
                balance.add(Finding.metric(asExpected + " von " + moves.size() + " Wertpapieren liefen in die erwartete Richtung; "
                        + "Mittel " + Text.percent(average) + ".", ID, average > 0 ? Signal.UP : average < 0 ? Signal.DOWN : Signal.NONE));
                summary = "Seit dem " + Text.day(since) + " liefen " + asExpected + " von " + moves.size()
                        + " Wertpapieren in die erwartete Richtung (" + direction.label() + "), im Mittel " + Text.percent(average) + ".";
            }
            String benchmark = run.parameters().getOrDefault("benchmark", "").strip();
            if (!benchmark.isEmpty()) balance.add(against(run, benchmark, since, sessions, average, sources));
            balance.add(Finding.assumption("Ein Kursverlauf in die erwartete Richtung belegt nicht, dass der genannte Grund ihn "
                    + "ausgelöst hat.", ID));
            sections.add(new ReportSection("Bilanz", balance));
        }
        if (!hypothesis.refutation().isEmpty()) {
            List<Finding> refutation = new ArrayList<>();
            int met = 0;
            int unchecked = 0;
            for (String criterion : hypothesis.refutation()) {
                Optional<Threshold> threshold = Threshold.parse(criterion, hypothesis.instruments());
                Optional<Move> move = threshold.flatMap(asked -> moves.stream()
                        .filter(candidate -> candidate.security().equals(asked.security())).findFirst());
                if (threshold.isEmpty()) {
                    refutation.add(Finding.assumption(criterion, "Hypothese v" + hypothesis.version()));
                    unchecked++;
                } else if (move.isEmpty()) {
                    refutation.add(Finding.gap("Nicht prüfbar, weil Tageskurse fehlen: " + criterion));
                } else {
                    Optional<Evidence.Bar> first = firstMet(threshold.get(), move.get());
                    if (first.isPresent()) met++;
                    refutation.add(Finding.metric((first.isPresent() ? "Erfüllt, erstmals am " + Text.day(first.get().day())
                            + " mit Schlusskurs " + Text.number(first.get().close()) : "Nicht erfüllt bis zum " + Text.day(move.get().end().day()))
                            + ": " + criterion, ID));
                }
            }
            if (unchecked > 0) {
                refutation.add(Finding.gap(unchecked == 1 ? "Ein Kriterium ist frei formuliert und wird nicht automatisch geprüft."
                        : unchecked + " Kriterien sind frei formuliert und werden nicht automatisch geprüft."));
            }
            sections.add(new ReportSection("Widerlegungskriterien", refutation));
            if (met > 0) {
                summary += met == 1 ? " Ein Widerlegungskriterium ist erfüllt." : " " + met + " Widerlegungskriterien sind erfüllt.";
            }
        }
        if (!gaps.isEmpty()) sections.add(new ReportSection("Datenlücken", gaps));
        run.record().accept(derived);
        LocalDate to = moves.stream().map(move -> move.end().day()).max(LocalDate::compareTo).orElse(null);
        return new Report(reportId, 0, kind(), hypothesis.subject(), hypothesis.id(), label() + " · " + hypothesis.title(), now,
                since, to, dataAsOf, id(), version(), run.parameters(), List.copyOf(sources), List.of(), summary, sections);
    }

    /**
     * The move from the last close on or before the start day to the newest close; when the bars begin later,
     * from their first day.
     */
    private static Optional<Move> move(Hypothesis.Security security, List<Evidence.Bar> bars, LocalDate since) {
        int start = -1;
        for (int index = 0; index < bars.size(); index++) {
            if (!bars.get(index).day().isAfter(since)) start = index;
        }
        boolean late = start < 0;
        if (late) start = 0;
        int end = bars.size() - 1;
        if (end <= start) return Optional.empty();
        double first = bars.get(start).close().doubleValue();
        if (first <= 0) return Optional.empty();
        double worstUp = 0;
        double worstDown = 0;
        for (int index = start + 1; index <= end; index++) {
            double change = (bars.get(index).close().doubleValue() / first - 1) * 100;
            worstDown = Math.min(worstDown, change);
            worstUp = Math.max(worstUp, change);
        }
        double change = (bars.get(end).close().doubleValue() / first - 1) * 100;
        return Optional.of(new Move(security, bars.get(start), bars.get(end), end - start, change, worstDown, worstUp, late,
                List.copyOf(bars.subList(start + 1, end + 1))));
    }

    /** The first close since the start day that meets the threshold. */
    private static Optional<Evidence.Bar> firstMet(Threshold threshold, Move move) {
        double start = move.start().close().doubleValue();
        for (Evidence.Bar bar : move.since()) {
            double close = bar.close().doubleValue();
            double measured = threshold.measure() == Threshold.Measure.PRICE ? close : (close / start - 1) * 100;
            if (threshold.metBy(measured)) return Optional.of(bar);
        }
        return Optional.empty();
    }

    private Finding against(Run run, String benchmark, LocalDate since, int sessions, double average, List<String> sources) {
        Hypothesis.Security other = new Hypothesis.Security(benchmark, "", benchmark);
        Optional<Evidence.Prices> found = run.evidence().prices(other, sessions);
        Optional<Move> base = found.flatMap(prices -> move(other, prices.bars(), since));
        if (base.isEmpty()) return Finding.gap("Für den Vergleichswert " + benchmark + " liegen seit dem Starttag keine Tageskurse vor.");
        if (!sources.contains(found.get().sourceId())) sources.add(found.get().sourceId());
        double lead = average - base.get().change();
        return Finding.metric("Vergleichswert " + benchmark + ": " + Text.percent(base.get().change()) + " im selben Zeitraum; "
                + (lead >= 0 ? "Vorsprung " : "Rückstand ") + Text.number(Math.abs(lead), 1) + " Prozentpunkte.", ID);
    }

    private static boolean expected(Direction direction, double change) {
        return direction == Direction.RISING ? change > 0 : change < 0;
    }

    private static String verdict(Direction direction, double change) {
        if (direction == Direction.OPEN || change == 0) return "";
        return expected(direction, change) ? ", in die erwartete Richtung" : ", gegen die erwartete Richtung";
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
