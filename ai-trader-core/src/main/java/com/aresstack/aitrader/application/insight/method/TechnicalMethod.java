package com.aresstack.aitrader.application.insight.method;

import com.aresstack.aitrader.application.insight.AnalysisMethod;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Finding.Signal;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportSection;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The price picture of one security from its daily bars: returns over several horizons, the position to its
 * moving averages and to the range of the year, fluctuation, volume, and on request the lead or lag against a
 * comparison security. It describes what the market did; why it did so is the other reports' question.
 */
public final class TechnicalMethod implements AnalysisMethod {
    public static final String ID = "technical_picture";
    private static final int[] HORIZONS = {5, 21, 63, 126, 252};
    private static final String[] HORIZON_LABELS = {"1 Woche", "1 Monat", "3 Monate", "6 Monate", "12 Monate"};
    private static final String[] HORIZON_METRICS = {"return_1w", "return_1m", "return_3m", "return_6m", "return_12m"};

    @Override public String id() { return ID; }
    @Override public String version() { return "1.0"; }
    @Override public String label() { return "Technisches Bild"; }
    @Override public ReportKind kind() { return ReportKind.TECHNICAL; }
    @Override public Scope scope() { return Scope.SECURITY; }
    @Override public Duration validFor() { return Duration.ofHours(12); }

    @Override public String description() {
        return "Rendite über 1 Woche bis 12 Monate, Lage zu den Durchschnitten der letzten 50 und 200 Tage und zur "
                + "Jahresspanne, Schwankung, Umsatz; auf Wunsch der Vorsprung gegenüber einem Vergleichswert.";
    }

    @Override public List<Parameter> parameters() {
        return List.of(new Parameter("sessions", "Wie viele Handelstage zurück gelesen werden.", "260"),
                new Parameter("benchmark", "ISIN eines Vergleichswerts, z. B. eines Index-ETF; leer für keinen.", ""));
    }

    @Override public List<String> needs() {
        return List.of("Tageskurse mit Umsatz des Wertpapiers", "Tageskurse des Vergleichswerts (nur mit benchmark)");
    }

    @Override public Report run(String reportId, Run run) {
        Hypothesis.Security security = run.security();
        Instant now = run.clock().instant();
        int sessions = Math.max(30, run.number("sessions", 260));
        List<ReportSection> sections = new ArrayList<>();
        List<String> sources = new ArrayList<>();
        Optional<Evidence.Prices> found = run.evidence().prices(security, sessions);
        if (found.isEmpty() || found.get().bars().size() < 2) {
            sections.add(new ReportSection("Datenlücken", List.of(Finding.gap("Für " + security.name()
                    + " liegen keine Tageskurse vor. Ohne Anmeldung beim Broker werden nur bereits gespeicherte Kurse gelesen."))));
            return report(reportId, run, now, null, null, null, sources, "Keine Tageskurse für " + security.name() + ".", sections);
        }
        Evidence.Prices prices = found.get();
        List<Evidence.Bar> bars = prices.bars();
        sources.add(prices.sourceId());
        String source = prices.sourceId() + (prices.venue().isBlank() ? "" : " · " + prices.venue());
        Evidence.Bar last = bars.get(bars.size() - 1);
        double close = last.close().doubleValue();
        List<Observation> derived = new ArrayList<>();
        Instant observed = last.day().atStartOfDay(ZoneOffset.UTC).toInstant();
        // The bars themselves go into the data stock, so a later analysis of the past finds what was known when.
        for (Evidence.Bar bar : bars) {
            derived.add(new Observation(prices.sourceId(), Observation.Layer.SOURCE, security.subject(), "close", bar.close(), "",
                    prices.currency(), bar.day().atStartOfDay(ZoneOffset.UTC).toInstant(), null, now));
        }

        List<Finding> course = new ArrayList<>();
        course.add(Finding.fact("Schlusskurs " + Text.number(last.close()) + " " + prices.currency() + " am "
                + Text.day(last.day()) + ", " + bars.size() + " Handelstage gelesen ab " + Text.day(bars.get(0).day()) + ".", source));
        Map<String, Double> returns = new LinkedHashMap<>();
        for (int index = 0; index < HORIZONS.length; index++) {
            if (bars.size() <= HORIZONS[index]) continue;
            double before = bars.get(bars.size() - 1 - HORIZONS[index]).close().doubleValue();
            if (before <= 0) continue;
            double change = (close / before - 1) * 100;
            returns.put(HORIZON_LABELS[index], change);
            derived.add(derived(security, HORIZON_METRICS[index], change, "%", observed, now));
        }
        if (!returns.isEmpty()) {
            StringBuilder text = new StringBuilder("Kursveränderung: ");
            returns.forEach((label, change) -> text.append(label).append(' ').append(Text.percent(change)).append(", "));
            Double quarter = returns.get("3 Monate");
            course.add(Finding.metric(text.substring(0, text.length() - 2) + ".", ID,
                    quarter == null ? Signal.NONE : quarter > 0 ? Signal.UP : quarter < 0 ? Signal.DOWN : Signal.NONE));
        }
        sections.add(new ReportSection("Kursverlauf", course));

        List<Finding> trend = new ArrayList<>();
        Double average50 = average(bars, 50);
        Double average200 = average(bars, 200);
        if (average200 != null) {
            double distance = (close / average200 - 1) * 100;
            derived.add(derived(security, "distance_sma200", distance, "%", observed, now));
            trend.add(Finding.metric("Der Kurs liegt " + Text.percent(distance) + " " + (distance >= 0 ? "über" : "unter")
                    + " dem Durchschnitt der letzten 200 Handelstage (" + Text.number(average200, 2) + ").", ID,
                    distance >= 0 ? Signal.UP : Signal.DOWN));
        } else {
            trend.add(Finding.gap("Für den Durchschnitt der letzten 200 Handelstage reichen " + bars.size() + " Tageskurse nicht."));
        }
        if (average50 != null) {
            double distance = (close / average50 - 1) * 100;
            trend.add(Finding.metric("Der Kurs liegt " + Text.percent(distance) + " " + (distance >= 0 ? "über" : "unter")
                    + " dem Durchschnitt der letzten 50 Handelstage (" + Text.number(average50, 2) + ").", ID));
            if (average200 != null) {
                boolean above = average50 >= average200;
                trend.add(Finding.metric("Der 50-Tage-Durchschnitt liegt " + (above ? "über" : "unter") + " dem 200-Tage-Durchschnitt.",
                        ID, above ? Signal.UP : Signal.DOWN));
            }
        }
        List<Evidence.Bar> year = bars.subList(Math.max(0, bars.size() - 252), bars.size());
        double high = year.stream().mapToDouble(bar -> bar.close().doubleValue()).max().orElse(close);
        double low = year.stream().mapToDouble(bar -> bar.close().doubleValue()).min().orElse(close);
        if (high > low) {
            double position = (close - low) / (high - low) * 100;
            derived.add(derived(security, "range_position", position, "%", observed, now));
            trend.add(Finding.metric("Spanne der Schlusskurse der letzten " + year.size() + " Handelstage: "
                    + Text.number(low, 2) + " bis " + Text.number(high, 2) + "; der Kurs steht bei "
                    + Text.number(position, 0) + " % dieser Spanne, " + Text.percent((close / high - 1) * 100) + " zum Hoch.", ID));
        }
        sections.add(new ReportSection("Trend", trend));

        List<Finding> risk = new ArrayList<>();
        Double volatility = volatility(bars, 21);
        if (volatility != null) {
            derived.add(derived(security, "volatility_21d", volatility, "%", observed, now));
            risk.add(Finding.metric("Schwankung der letzten 21 Handelstage, aufs Jahr gerechnet: "
                    + Text.number(volatility, 1) + " %.", ID));
        }
        Double drawdown = drawdown(year);
        if (drawdown != null) {
            risk.add(Finding.metric("Größter Rückgang von einem Hoch innerhalb der letzten " + year.size()
                    + " Handelstage: " + Text.percent(drawdown) + ".", ID));
        }
        List<Evidence.Bar> withVolume = bars.subList(Math.max(0, bars.size() - 21), bars.size() - 1).stream()
                .filter(bar -> bar.volume() != null && bar.volume().signum() > 0).toList();
        if (last.volume() != null && last.volume().signum() > 0 && withVolume.size() >= 10) {
            double usual = withVolume.stream().mapToDouble(bar -> bar.volume().doubleValue()).average().orElse(0);
            double ratio = last.volume().doubleValue() / usual;
            risk.add(Finding.metric("Umsatz am letzten Handelstag: das " + Text.number(ratio, 1)
                    + "-fache des Durchschnitts der " + withVolume.size() + " Tage davor.", ID));
        } else {
            risk.add(Finding.gap("Die Kursquelle nennt für " + security.name() + " keinen verwertbaren Umsatz."));
        }
        sections.add(new ReportSection("Schwankung und Umsatz", risk));

        String benchmark = run.parameters().getOrDefault("benchmark", "").strip();
        if (!benchmark.isEmpty()) sections.add(relative(run, benchmark, bars, sessions, sources));

        List<Finding> gaps = new ArrayList<>();
        long age = ChronoUnit.DAYS.between(last.day(), LocalDate.ofInstant(now, ZoneOffset.UTC));
        if (age > 5) {
            gaps.add(Finding.gap("Der letzte Tageskurs ist vom " + Text.day(last.day()) + " und damit " + age
                    + " Tage alt. Neuere Kurse kommen erst mit einer Verbindung zum Broker."));
        }
        if (!gaps.isEmpty()) sections.add(new ReportSection("Datenlücken", gaps));
        run.record().accept(derived);

        StringBuilder summary = new StringBuilder(security.name()).append(": Schlusskurs ").append(Text.number(last.close()))
                .append(' ').append(prices.currency()).append(" am ").append(Text.day(last.day()));
        if (returns.containsKey("3 Monate")) summary.append(", 3 Monate ").append(Text.percent(returns.get("3 Monate")));
        if (average200 != null) summary.append(", ").append(close >= average200 ? "über" : "unter").append(" dem 200-Tage-Durchschnitt");
        summary.append('.');
        return report(reportId, run, now, bars.get(0).day(), last.day(), observed, sources, summary.toString(), sections);
    }

    private ReportSection relative(Run run, String benchmark, List<Evidence.Bar> bars, int sessions, List<String> sources) {
        Hypothesis.Security other = new Hypothesis.Security(benchmark, "", benchmark);
        Optional<Evidence.Prices> found = run.evidence().prices(other, sessions);
        if (found.isEmpty() || found.get().bars().size() < 22) {
            return new ReportSection("Vergleich", List.of(Finding.gap("Für den Vergleichswert " + benchmark + " liegen keine Tageskurse vor.")));
        }
        if (!sources.contains(found.get().sourceId())) sources.add(found.get().sourceId());
        List<Evidence.Bar> base = found.get().bars();
        List<Finding> findings = new ArrayList<>();
        for (int index = 1; index <= 3; index++) {
            int days = HORIZONS[index];
            if (bars.size() <= days || base.size() <= days) continue;
            double own = change(bars, days);
            double theirs = change(base, days);
            double lead = own - theirs;
            findings.add(Finding.metric("Über " + HORIZON_LABELS[index] + " " + Text.percent(own) + " gegenüber "
                    + Text.percent(theirs) + " beim Vergleichswert " + benchmark + ": "
                    + (lead >= 0 ? "Vorsprung " : "Rückstand ") + Text.number(Math.abs(lead), 1) + " Prozentpunkte.", ID,
                    index == 2 ? (lead >= 0 ? Signal.UP : Signal.DOWN) : Signal.NONE));
        }
        if (findings.isEmpty()) findings.add(Finding.gap("Für einen Vergleich mit " + benchmark + " reichen die Tageskurse nicht."));
        return new ReportSection("Vergleich", findings);
    }

    private static double change(List<Evidence.Bar> bars, int days) {
        double before = bars.get(bars.size() - 1 - days).close().doubleValue();
        return (bars.get(bars.size() - 1).close().doubleValue() / before - 1) * 100;
    }

    private static Double average(List<Evidence.Bar> bars, int days) {
        if (bars.size() < days) return null;
        return bars.subList(bars.size() - days, bars.size()).stream().mapToDouble(bar -> bar.close().doubleValue()).average().orElseThrow();
    }

    /** Standard deviation of the daily log returns, scaled to a year of 252 trading days, in percent. */
    private static Double volatility(List<Evidence.Bar> bars, int days) {
        if (bars.size() <= days) return null;
        double[] changes = new double[days];
        for (int index = 0; index < days; index++) {
            double today = bars.get(bars.size() - days + index).close().doubleValue();
            double before = bars.get(bars.size() - days + index - 1).close().doubleValue();
            if (today <= 0 || before <= 0) return null;
            changes[index] = Math.log(today / before);
        }
        double mean = java.util.Arrays.stream(changes).average().orElse(0);
        double variance = java.util.Arrays.stream(changes).map(change -> (change - mean) * (change - mean)).sum() / (days - 1);
        return Math.sqrt(variance) * Math.sqrt(252) * 100;
    }

    private static Double drawdown(List<Evidence.Bar> bars) {
        if (bars.size() < 2) return null;
        double peak = 0;
        double worst = 0;
        for (Evidence.Bar bar : bars) {
            double close = bar.close().doubleValue();
            peak = Math.max(peak, close);
            if (peak > 0) worst = Math.min(worst, (close / peak - 1) * 100);
        }
        return worst;
    }

    private static Observation derived(Hypothesis.Security security, String metric, double value, String unit,
                                       Instant observed, Instant now) {
        return new Observation(ID, Observation.Layer.DERIVED, security.subject(), metric,
                BigDecimal.valueOf(value).setScale(4, java.math.RoundingMode.HALF_UP), "", unit, observed, null, now);
    }

    private Report report(String reportId, Run run, Instant now, LocalDate from, LocalDate to, Instant dataAsOf,
                          List<String> sources, String summary, List<ReportSection> sections) {
        return new Report(reportId, 0, kind(), run.security().subject(), "", label() + " · " + run.security().name(), now,
                from, to, dataAsOf, id(), version(), run.parameters(), sources, List.of(), summary, sections);
    }
}
