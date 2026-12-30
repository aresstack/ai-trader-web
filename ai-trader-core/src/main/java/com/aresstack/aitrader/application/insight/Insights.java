package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.insight.method.SynthesisMethod;
import com.aresstack.aitrader.domain.insight.DataSource;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportRef;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The investment analysis as one service: hypotheses, the catalogue of analysis methods, the stored reports and
 * the data stock behind them. The window, a schedule and the assistant all go through here, so each gets the same
 * results and none computes what is already there.
 *
 * <p>A run first looks for a stored result. It is reused while it is younger than the method allows, found data, knows the
 * newest close of each security, was made by the same method version with the same parameters and, for a condensing report, still
 * rests on the newest versions of its partial reports. Otherwise the method runs and its result is stored as a new
 * version; earlier versions stay. Nothing in here can place, change or cancel an order.
 *
 * <p>Blocking; call from a worker thread.
 */
public final class Insights {
    /**
     * What a run returned.
     *
     * @param report has version 0 when it is only an answer and not stored: its sources had nothing, and what is stored knows more
     * @param reused true when the stored report was still current and nothing was computed, or nothing newer was to be had
     */
    public record Outcome(Report report, boolean reused) {
    }

    /** Why a stored report no longer counts as current; empty text when it does. */
    public record Freshness(boolean current, String reason) {
        static final Freshness CURRENT = new Freshness(true, "");
    }

    /** By as much two times that were the same may differ once they have been stored. */
    private static final Duration ROUNDED = Duration.ofMillis(1);
    /** How the subject of a report about a single security begins. */
    private static final String ISIN = "isin:";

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
            new DataSource("broker-daily", "Tageskurse", "Tageskurse mit Umsatz je Wertpapier",
                    "Aus der eigenen Kundensitzung; nur zur eigenen Auswertung gespeichert."),
            new DataSource("news", "Nachrichten", "Schlagzeilen des Brokers und der gewählten Zusatzquellen",
                    "Gespeichert wird nur die Zahl der Meldungen je Land und Tag, nicht der Text."),
            new DataSource("fundamentals", "Unternehmenskennzahlen", "Kennzahlen und Schätzungen, wie der Anbieter sie zeigt",
                    "Aus dem Fenster „Unternehmen“ übernommen, mit dem Zeitpunkt, zu dem sie geholt wurden."),
            new DataSource("technical_picture", "Berechnet: Kursbild", "Renditen, Abstände zu Durchschnitten, Schwankung",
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

    /** The newest closes of a security, for a user who is to name a price of it. Blocking; empty when nobody has them. */
    public Optional<Evidence.Prices> lately(Hypothesis.Security security) {
        return evidence.prices(security, 2).filter(prices -> !prices.bars().isEmpty());
    }

    public List<DataSource> sources() {
        return observations.sources();
    }

    public ObservationStore observations() {
        return observations;
    }

    /** The closes of a security in the data stock from a day on, oldest first. */
    List<Observation> closes(Hypothesis.Security security, LocalDate from) {
        return observations.read(security.subject(), Evidence.CLOSE, from.atStartOfDay().toInstant(ZoneOffset.UTC), null);
    }

    /** The name of a source for the reader. Older reports hold internal ids, those of a method with its version behind. */
    public String sourceName(String source) {
        String id = source.replaceFirst(" v[0-9.]+$", "");
        if (catalog.find(id).isPresent()) return "eigene Berechnung";
        return SOURCES.stream().filter(known -> known.id().equals(id)).map(DataSource::label).findFirst().orElse(id);
    }

    /** The newest version of every report, newest first. */
    public List<Report> reports() {
        return reports.latest();
    }

    /** The newest reports that belong to a hypothesis: its own and those about its securities. */
    public List<Report> reports(Hypothesis hypothesis) {
        return about(hypothesis, reports.latest());
    }

    static List<Report> about(Hypothesis hypothesis, List<Report> reports) {
        List<String> subjects = hypothesis.instruments().stream().map(Hypothesis.Security::subject).toList();
        return reports.stream().filter(report -> report.hypothesisId().equals(hypothesis.id()) || subjects.contains(report.subject())).toList();
    }

    /**
     * Everything the window shows.
     *
     * @param pages  the hypotheses: the open ones first, of each the newest wording first
     * @param others the reports that belong to none of them, the newest first
     */
    public record Overview(List<HypothesisPage> pages, List<HypothesisPage.Sheet> others) {
    }

    /** One hypothesis as it stands, from what is stored; computes nothing and costs nothing. */
    public HypothesisPage page(Hypothesis hypothesis) {
        return HypothesisPage.of(this, hypothesis, reports.latest());
    }

    /** All hypotheses as they stand, from what is stored; computes nothing and costs nothing. */
    public Overview overview() {
        List<Report> newest = reports.latest();
        List<Hypothesis> all = hypotheses.all().stream().sorted(Comparator.comparing((Hypothesis hypothesis) -> hypothesis.state() != Hypothesis.State.OPEN)
                .thenComparing(Hypothesis::changedAt, Comparator.reverseOrder())).toList();
        List<HypothesisPage> pages = all.stream().map(hypothesis -> HypothesisPage.of(this, hypothesis, newest)).toList();
        Set<String> taken = all.stream().flatMap(hypothesis -> about(hypothesis, newest).stream()).map(Report::id).collect(Collectors.toSet());
        return new Overview(pages, newest.stream().filter(report -> !taken.contains(report.id())).map(report -> new HypothesisPage.Sheet(report, about(report), freshness(report))).toList());
    }

    /** The company behind a report that belongs to no hypothesis; its title ends with the name. */
    private static String about(Report report) {
        int name = report.title().indexOf(" · ");
        return report.kind() == ReportKind.NOTE || name < 0 ? "" : report.title().substring(name + 3);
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
        // One with an assessment by the language model holds everything one without it would say.
        if (!force && stored.isPresent() && (stored.get().parameters().equals(settings) || stored.get().count(Finding.Kind.AI_CONCLUSION) > 0 && !settings.equals(SynthesisMethod.ASSESSED))
                && freshness(stored.get(), hypothesis).current()
                && (method.kind() != ReportKind.SYNTHESIS || refs(partials).equals(stored.get().basedOn()))) {
            return new Outcome(stored.get(), true);
        }
        Report draft = method.run(reportId, new AnalysisMethod.Run(hypothesis,
                method.scope() == AnalysisMethod.Scope.SECURITY ? security : null, settings, evidence, partials, model, clock,
                countries, observations::record, hypothesis == null ? null : worded(hypothesis)));
        // Without a connection a method finds nothing. What it found before stays the newest, however old it is; to a question
        // with other settings it is no answer, though.
        if (stored.isPresent() && nothing(draft) && !nothing(stored.get())) return settings.equals(stored.get().parameters()) ? new Outcome(stored.get(), true) : new Outcome(draft, false);
        // Asked again too early: a close that has not arrived yet, or still no data. That is no new version.
        if (!force && stored.isPresent() && !expired(stored.get(), method) && says(stored.get()).equals(says(draft))) return new Outcome(stored.get(), true);
        Report saved = reports.save(draft);
        changed();
        return new Outcome(saved, false);
    }

    /** Whether no source had anything for it. */
    private static boolean nothing(Report report) {
        return report.dataAsOf() == null && report.kind() != ReportKind.SYNTHESIS;
    }

    private static List<Object> says(Report report) {
        return List.of(report.title(), report.parameters(), report.basedOn(), report.summary(), report.sections());
    }

    /** When a hypothesis was worded first; everything that is measured about it begins there. */
    public Instant worded(Hypothesis hypothesis) {
        return worded(hypothesis, hypotheses.wordings(hypothesis.id()));
    }

    static Instant worded(Hypothesis hypothesis, List<Hypothesis> wordings) {
        return wordings.stream().map(Hypothesis::changedAt).min(Comparator.naturalOrder()).orElse(hypothesis.changedAt());
    }

    /**
     * Brings everything about a hypothesis up to date that costs nothing: the news, the review, the reports of every security
     * and the summary above them, without a language model. Only what is no longer current is computed.
     *
     * @return one outcome per report, the summary last
     */
    public List<Outcome> refresh(Hypothesis hypothesis, boolean force) {
        List<Outcome> outcomes = new ArrayList<>(update(hypothesis, force));
        for (AnalysisMethod method : catalog.methods()) if (method.usesModel()) outcomes.add(run(method.id(), hypothesis, null, null, force));
        return outcomes;
    }

    /** The partial reports of a hypothesis, computed where they are no longer current; no language model is asked for any of them. */
    public List<Outcome> update(Hypothesis hypothesis, boolean force) {
        List<Outcome> outcomes = new ArrayList<>();
        for (AnalysisMethod method : catalog.methods()) {
            if (method.usesModel()) continue;
            if (method.scope() == AnalysisMethod.Scope.HYPOTHESIS) {
                outcomes.add(run(method.id(), hypothesis, null, null, force));
            } else {
                for (Hypothesis.Security security : hypothesis.instruments()) outcomes.add(run(method.id(), hypothesis, security, null, force));
            }
        }
        return outcomes;
    }

    /**
     * The unattended round: brings the partial reports of every open hypothesis up to date and leaves everything that asks a
     * language model alone, so nothing is sent to a model, and nothing is paid for, without the user starting it.
     *
     * @return the reports that were computed anew; empty when everything was current
     */
    public List<Report> upkeep() {
        return hypotheses.all().stream().filter(hypothesis -> hypothesis.state() == Hypothesis.State.OPEN).flatMap(hypothesis -> update(hypothesis, false).stream())
                .filter(outcome -> !outcome.reused()).map(Outcome::report).filter(report -> report.version() > 0).toList();
    }

    /** What an assessment by the language model would cost now, or why there would be none. Asks nobody; may look up prices. */
    public InsightModel.Price price(Hypothesis hypothesis) {
        return model.price(SynthesisMethod.brief(), SynthesisMethod.material(hypothesis, partials(hypothesis)));
    }

    /**
     * Has the hypothesis assessed by the language model, on reports that are up to date. This costs money, so it happens only
     * when the user asks for it.
     *
     * @throws IllegalStateException when there is no answer; the message says why, for the user
     */
    public Report assess(Hypothesis hypothesis) {
        if (!model.available()) throw new IllegalStateException("Es ist kein Sprachmodell eingerichtet.");
        update(hypothesis, false);
        Report report = run(SynthesisMethod.ID, hypothesis, null, SynthesisMethod.ASSESSED, true).report();
        if (report.count(Finding.Kind.AI_CONCLUSION) == 0) throw new IllegalStateException(report.sections().stream().filter(section -> section.title().equals("Einschätzung"))
                .flatMap(section -> section.findings().stream()).map(Finding::text).findFirst().orElse("Es kam keine Einschätzung."));
        return report;
    }

    /** The newest partial reports a summary of the hypothesis builds on. */
    public List<Report> partials(Hypothesis hypothesis) {
        return reports(hypothesis).stream().filter(report -> report.kind() != ReportKind.SYNTHESIS && report.kind() != ReportKind.NOTE)
                .sorted(Comparator.comparing(Report::id)).toList();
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
            return new Freshness(false, "Die Auswertung wurde seither verbessert.");
        }
        if (expired(report, method.get())) return new Freshness(false, "Älter als " + span(method.get().validFor()) + ".");
        // A source that had nothing to say may answer the next time.
        if (nothing(report)) return new Freshness(false, "Beim letzten Mal waren keine Daten da.");
        if (report.to() != null && measured(report, hypothesis).anyMatch(security -> evidence.closed(security).filter(day -> day.isAfter(known(report, security))).isPresent())) {
            return new Freshness(false, "Seither gibt es einen neuen Schlusskurs.");
        }
        for (ReportRef ref : report.basedOn()) {
            Optional<Report> newest = reports.latest(ref.reportId());
            if (newest.isPresent() && newest.get().version() > ref.version()) {
                return new Freshness(false, "Es gibt neuere Daten: " + newest.get().title() + ".");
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

    private boolean expired(Report report, AnalysisMethod method) {
        return Duration.between(report.createdAt(), clock.instant()).compareTo(method.validFor()) > 0;
    }

    /** The securities whose closes a report rests on. */
    private static Stream<Hypothesis.Security> measured(Report report, Hypothesis hypothesis) {
        if (report.kind() == ReportKind.TECHNICAL && report.subject().startsWith(ISIN)) return Stream.of(new Hypothesis.Security(report.subject().substring(ISIN.length()), "", ""));
        return report.kind() == ReportKind.REVIEW && hypothesis != null ? hypothesis.instruments().stream() : Stream.empty();
    }

    /**
     * The day of the last close of a security a report was made with. A review has several, and not all of them end on the
     * same day: when Frankfurt has closed, New York still trades.
     */
    private LocalDate known(Report report, Hypothesis.Security security) {
        if (report.kind() != ReportKind.REVIEW) return report.to();
        // Whatever a review reads goes into the data stock at its own time.
        return closes(security, report.to().minusDays(PriceCourse.BEFORE)).stream().filter(close -> !close.importedAt().isAfter(report.createdAt().plus(ROUNDED)))
                .map(close -> LocalDate.ofInstant(close.observedAt(), ZoneOffset.UTC)).max(Comparator.naturalOrder()).orElse(LocalDate.MIN);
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
