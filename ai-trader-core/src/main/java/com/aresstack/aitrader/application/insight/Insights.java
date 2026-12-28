package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.DataSource;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportRef;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The investment analysis as one service: hypotheses, the catalogue of analysis methods, the stored reports and
 * the data stock behind them. The window, a schedule and the assistant all go through here, so each gets the same
 * results and none computes what is already there.
 *
 * <p>A run first looks for a stored result. It is reused while it is younger than the method allows, was made
 * by the same method version with the same parameters and, for a condensing report, still rests on the newest
 * versions of its partial reports. Otherwise the method runs and its result is stored as a new version; earlier
 * versions stay. Nothing in here can place, change or cancel an order.
 *
 * <p>Blocking; call from a worker thread.
 */
public final class Insights {
    /**
     * What a run returned.
     *
     * @param reused true when the stored report was still current and nothing was computed
     */
    public record Outcome(Report report, boolean reused) {
    }

    /** Why a stored report no longer counts as current; empty text when it does. */
    public record Freshness(boolean current, String reason) {
        static final Freshness CURRENT = new Freshness(true, "");
    }

    private final AnalysisCatalog catalog;
    private final HypothesisStore hypotheses;
    private final ReportStore reports;
    private final ObservationStore observations;
    private final Evidence evidence;
    private final InsightModel model;
    private final Clock clock;
    private final CompanyCountries countries;
    private final String storageNote;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /**
     * @param storageNote what the user should know about where the results are kept, e.g. that the database
     *                    could not be opened and nothing survives a restart; empty when all is well
     */
    public Insights(AnalysisCatalog catalog, HypothesisStore hypotheses, ReportStore reports, ObservationStore observations,
                    CountryLinkStore links, Evidence evidence, InsightModel model, Clock clock, String storageNote) {
        this.catalog = catalog;
        this.hypotheses = hypotheses;
        this.reports = reports;
        this.observations = observations;
        this.evidence = evidence == null ? Evidence.none() : evidence;
        this.model = model == null ? InsightModel.none() : model;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.storageNote = storageNote == null ? "" : storageNote;
        this.countries = new CompanyCountries(links, this.evidence, this.clock);
        for (DataSource source : SOURCES) observations.register(source);
    }

    /** The sources the fixed methods read or write, entered in the catalogue at start. */
    private static final List<DataSource> SOURCES = List.of(
            new DataSource("broker-daily", "Tageskurse des Brokers", "Tageskurse mit Umsatz je Wertpapier",
                    "Aus der eigenen Kundensitzung; nur zur eigenen Auswertung gespeichert."),
            new DataSource("news", "Nachrichten", "Schlagzeilen des Brokers und der gewählten Zusatzquellen",
                    "Gespeichert wird nur die Zahl der Meldungen je Land und Tag, nicht der Text."),
            new DataSource("fundamentals", "Unternehmenskennzahlen", "Kennzahlen und Schätzungen, wie der Anbieter sie zeigt",
                    "Aus dem Fenster Unternehmen übernommen, mit Sammelzeitpunkt."),
            new DataSource("technical_picture", "Berechnet: technisches Bild", "Renditen, Abstände zu Durchschnitten, Schwankung",
                    "Eigene Berechnung aus den Tageskursen."),
            new DataSource("geopolitical_dossier", "Berechnet: Meldungen je Land", "Zahl der zugeordneten Meldungen je Land",
                    "Eigene Zählung aus den gelesenen Schlagzeilen."));

    /** The connections between companies and countries, entered and derived. */
    public CompanyCountries countries() {
        return countries;
    }

    /** Enters a connection between a company and a country; reports that rest on it become outdated. */
    public void enter(com.aresstack.aitrader.domain.insight.CountryLink link) {
        countries.enter(link);
        changed();
    }

    public void withdraw(String subject, String country, com.aresstack.aitrader.domain.insight.CountryLink.Kind kind) {
        countries.withdraw(subject, country, kind);
        changed();
    }

    public AnalysisCatalog catalog() {
        return catalog;
    }

    public boolean modelAvailable() {
        return model.available();
    }

    public String storageNote() {
        return storageNote;
    }

    public List<Hypothesis> hypotheses() {
        return hypotheses.all();
    }

    public Optional<Hypothesis> hypothesis(String id) {
        return hypotheses.find(id);
    }

    public List<Hypothesis> hypothesisVersions(String id) {
        return hypotheses.wordings(id);
    }

    /** Stores a new hypothesis or a new wording of an existing one. */
    public Hypothesis save(Hypothesis draft) {
        Hypothesis stored = hypotheses.save(draft);
        changed();
        return stored;
    }

    public List<DataSource> sources() {
        return observations.sources();
    }

    public ObservationStore observations() {
        return observations;
    }

    /** The newest version of every report, newest first. */
    public List<Report> reports() {
        return reports.latest();
    }

    /** The newest reports that belong to a hypothesis: its own and those about its securities. */
    public List<Report> reports(Hypothesis hypothesis) {
        List<String> subjects = hypothesis.instruments().stream().map(Hypothesis.Security::subject).toList();
        return reports.latest().stream().filter(report -> report.hypothesisId().equals(hypothesis.id())
                || subjects.contains(report.subject())).toList();
    }

    public Optional<Report> report(String id) {
        return reports.latest(id);
    }

    public Optional<Report> report(String id, int version) {
        return reports.version(id, version);
    }

    public List<Report> versions(String id) {
        return reports.history(id);
    }

    /** Stores a report written outside the catalogue, e.g. by the assistant, as the next version of its series. */
    public Report file(Report draft) {
        Report stored = reports.save(draft);
        changed();
        return stored;
    }

    public static String reportId(AnalysisMethod method, Hypothesis hypothesis, Hypothesis.Security security) {
        return method.kind().id() + "/" + (method.scope() == AnalysisMethod.Scope.SECURITY ? security.subject() : hypothesis.subject());
    }

    /**
     * Runs one method, or returns its stored result when that is still current.
     *
     * @param hypothesis the hypothesis; may be null for a method that looks at one security only
     * @param security   the security for such a method; ignored otherwise
     * @param parameters settings that differ from the method's defaults; may be null
     * @param force      compute even when the stored result is current
     */
    public Outcome run(String methodId, Hypothesis hypothesis, Hypothesis.Security security, Map<String, String> parameters,
                       boolean force) {
        AnalysisMethod method = catalog.find(methodId).orElseThrow(() -> new IllegalArgumentException(
                "Kein Analyseverfahren heißt „" + methodId + "“. Es gibt: "
                        + String.join(", ", catalog.methods().stream().map(AnalysisMethod::id).toList()) + "."));
        if (method.scope() == AnalysisMethod.Scope.SECURITY && security == null) {
            throw new IllegalArgumentException(method.label() + " braucht ein Wertpapier.");
        }
        if (method.scope() == AnalysisMethod.Scope.HYPOTHESIS && hypothesis == null) {
            throw new IllegalArgumentException(method.label() + " braucht eine Hypothese.");
        }
        Map<String, String> settings = new LinkedHashMap<>();
        for (AnalysisMethod.Parameter parameter : method.parameters()) settings.put(parameter.name(), parameter.defaultValue());
        if (parameters != null) {
            parameters.forEach((name, value) -> {
                if (settings.containsKey(name) && value != null && !value.isBlank()) settings.put(name, value.strip());
            });
        }
        String reportId = reportId(method, hypothesis, security);
        List<Report> partials = method.kind() == ReportKind.SYNTHESIS ? partials(hypothesis) : List.of();
        Optional<Report> stored = reports.latest(reportId);
        if (!force && stored.isPresent() && stored.get().parameters().equals(settings)
                && freshness(stored.get(), hypothesis).current()
                && (method.kind() != ReportKind.SYNTHESIS || refs(partials).equals(stored.get().basedOn()))) {
            return new Outcome(stored.get(), true);
        }
        Report draft = method.run(reportId, new AnalysisMethod.Run(hypothesis,
                method.scope() == AnalysisMethod.Scope.SECURITY ? security : null, settings, evidence, partials, model, clock,
                countries, observations::record, hypothesis == null ? null : hypotheses.wordings(hypothesis.id()).stream()
                .map(Hypothesis::changedAt).min(java.util.Comparator.naturalOrder()).orElse(hypothesis.changedAt())));
        Report saved = reports.save(draft);
        changed();
        return new Outcome(saved, false);
    }

    /**
     * Brings everything about a hypothesis up to date: the dossier, the partial reports of every security and
     * the synthesis above them. Only what is no longer current is computed.
     *
     * @return one outcome per report, the synthesis last
     */
    public List<Outcome> refresh(Hypothesis hypothesis, boolean force) {
        List<Outcome> outcomes = new ArrayList<>();
        List<AnalysisMethod> condensing = new ArrayList<>();
        for (AnalysisMethod method : catalog.methods()) {
            if (method.kind() == ReportKind.SYNTHESIS) {
                condensing.add(method);
            } else if (method.scope() == AnalysisMethod.Scope.HYPOTHESIS) {
                outcomes.add(run(method.id(), hypothesis, null, null, force));
            } else {
                for (Hypothesis.Security security : hypothesis.instruments()) {
                    outcomes.add(run(method.id(), hypothesis, security, null, force));
                }
            }
        }
        for (AnalysisMethod method : condensing) outcomes.add(run(method.id(), hypothesis, null, null, force));
        return outcomes;
    }

    /**
     * The unattended round: brings the partial reports of every open hypothesis up to date and leaves everything
     * that asks a language model alone, so nothing is sent to a model, and nothing is paid for, without the user
     * starting it. A synthesis whose partial reports changed shows as outdated until the user renews it.
     *
     * @return the reports that were computed anew; empty when everything was current
     */
    public List<Report> upkeep() {
        List<Report> renewed = new ArrayList<>();
        for (Hypothesis hypothesis : hypotheses.all()) {
            if (hypothesis.state() != Hypothesis.State.OPEN) continue;
            for (AnalysisMethod method : catalog.methods()) {
                if (method.usesModel()) continue;
                List<Hypothesis.Security> targets = method.scope() == AnalysisMethod.Scope.SECURITY
                        ? hypothesis.instruments() : java.util.Collections.singletonList(null);
                for (Hypothesis.Security security : targets) {
                    Outcome outcome = run(method.id(), hypothesis, security, null, false);
                    if (!outcome.reused()) renewed.add(outcome.report());
                }
            }
        }
        return renewed;
    }

    /** The newest partial reports a synthesis of the hypothesis builds on. */
    public List<Report> partials(Hypothesis hypothesis) {
        return reports(hypothesis).stream().filter(report -> report.kind() != ReportKind.SYNTHESIS && report.kind() != ReportKind.NOTE
                        // The review measures the hypothesis itself; weighing it again would count the price twice.
                        && report.kind() != ReportKind.REVIEW)
                .sorted(java.util.Comparator.comparing(Report::id)).toList();
    }

    private static List<ReportRef> refs(List<Report> partials) {
        return partials.stream().map(Report::ref).toList();
    }

    /** Whether a stored report still counts as current, and if not, why. */
    public Freshness freshness(Report report) {
        return freshness(report, report.hypothesisId().isEmpty() ? null : hypotheses.find(report.hypothesisId()).orElse(null));
    }

    private Freshness freshness(Report report, Hypothesis hypothesis) {
        Optional<AnalysisMethod> method = catalog.find(report.methodId());
        if (method.isEmpty()) return Freshness.CURRENT; // filed from outside the catalogue: nothing recomputes it
        if (!method.get().version().equals(report.methodVersion())) {
            return new Freshness(false, "Das Verfahren liegt inzwischen in Version " + method.get().version() + " vor.");
        }
        Duration age = Duration.between(report.createdAt(), clock.instant());
        if (age.compareTo(method.get().validFor()) > 0) {
            return new Freshness(false, "Älter als " + span(method.get().validFor()) + ".");
        }
        for (ReportRef ref : report.basedOn()) {
            Optional<Report> newest = reports.latest(ref.reportId());
            if (newest.isPresent() && newest.get().version() > ref.version()) {
                return new Freshness(false, "Der Teilbericht „" + newest.get().title() + "“ hat eine neuere Version.");
            }
        }
        if (method.get().scope() == AnalysisMethod.Scope.HYPOTHESIS && hypothesis != null
                && hypothesis.changedAt().isAfter(report.createdAt())) {
            return new Freshness(false, "Die Hypothese wurde seither geändert.");
        }
        if (method.get().scope() == AnalysisMethod.Scope.HYPOTHESIS && hypothesis != null && report.basedOn().isEmpty()) {
            for (Hypothesis.Security security : hypothesis.instruments()) {
                java.time.Instant linked = countries.changed(security);
                if (linked != null && linked.isAfter(report.createdAt())) {
                    return new Freshness(false, "Die Länderbezüge von " + security.name() + " wurden seither geändert.");
                }
            }
        }
        return Freshness.CURRENT;
    }

    private static String span(Duration duration) {
        return duration.toHours() >= 48 ? duration.toDays() + " Tage" : duration.toHours() + " Stunden";
    }

    /** Called after every stored change, on the thread that made it; returns a handle that ends the notifications. */
    public Runnable listen(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }

    public Instant now() {
        return clock.instant();
    }
}
