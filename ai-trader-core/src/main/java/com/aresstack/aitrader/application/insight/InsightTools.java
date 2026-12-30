package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.insight.CountryLink;
import com.aresstack.aitrader.domain.insight.DataSource;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportSection;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The investment analysis as tools of the desk, so an advisor or an assistant outside the application reads the
 * same hypotheses, methods, reports and data catalogue as the window, runs the same methods and files its own
 * reports next to them. The tools read and write analysis results only; none of them touches an order.
 */
public final class InsightTools {
    private InsightTools() {
    }

    public static void register(DeskToolbox toolbox, Insights insights) {
        ZoneId zone = ZoneId.systemDefault();
        registerCountries(toolbox, insights);
        toolbox.topic(ToolTopic.of("insight", "investment hypotheses with analyses and stored reports, and the countries a company depends on "
                        + "(sites, sales, suppliers)", "",
                "hypothese", "these", "dossier", "=bericht", "gutachten", "szenario", "länderrisiko", "standort", "absatzmarkt", "zuliefer",
                "lieferant", "beliefer", "abhängig"));
        toolbox.register(DeskTool.of("insight_methods",
                "The catalogue of analysis methods: id, version, what each needs and its parameters.",
                arguments -> DeskToolResult.text(methods(insights))));
        toolbox.register(DeskTool.of("insight_sources",
                "The data source catalogue of the analysis data store: what each source delivers, under which terms, "
                        + "how many values are stored and when the last arrived.",
                arguments -> DeskToolResult.text(sources(insights, zone))));
        toolbox.register(DeskTool.of("insight_hypotheses",
                "The stored investment hypotheses with id, version, statement, countries, sectors, securities and "
                        + "refutation criteria.",
                arguments -> {
                    StringBuilder text = new StringBuilder();
                    for (Hypothesis hypothesis : insights.hypotheses()) text.append(ReportText.render(hypothesis));
                    return DeskToolResult.text(text.length() == 0 ? "keine Hypothesen" : text.toString().stripTrailing());
                }));
        toolbox.register(new DeskTool("insight_hypothesis",
                "One hypothesis as the window shows it: what its securities did since it was worded, what speaks for it and against it, "
                        + "whether something has refuted it, the last assessment by the advisors and what is missing. Reads what is stored and costs nothing.",
                List.of(text("hypothesis", "Id of the hypothesis, see insight_hypotheses.", true)),
                arguments -> DeskToolResult.text(ReportText.render(insights.page(hypothesis(insights, string(arguments, "hypothesis"))), insights.now()).stripTrailing())));
        toolbox.register(new DeskTool("insight_hypothesis_save",
                "Store a new investment hypothesis, or a new version of an existing one when its id is given. A "
                        + "hypothesis stored through this tool is marked as suggested by a machine.",
                List.of(text("id", "Id of the hypothesis to reword; leave out for a new one.", false),
                        text("title", "Short title.", true),
                        text("statement", "The development and its expected effect.", true),
                        text("direction", "rising, falling or open: what is expected of the named securities.", false),
                        text("countries", "ISO country codes, comma separated, e.g. US,CN.", false),
                        text("sectors", "Sectors or industries, comma separated.", false),
                        text("isins", "ISINs of the shares to check it against, comma separated; of a warrant or knock-out the one of its underlying.", false),
                        text("horizon", "Time frame as text.", false),
                        text("refutation", "What would refute it; several criteria separated by a semicolon. A criterion written as "
                                + "'Kurs von <name or ISIN> über|unter <price>' or '<name or ISIN> seit der Fassung über|unter <percent> %' "
                                + "is checked against prices by hypothesis_review; anything else is left to the user.", false)),
                arguments -> DeskToolResult.text(ReportText.render(saveHypothesis(insights, arguments)).stripTrailing())));
        toolbox.register(new DeskTool("insight_run",
                "Run one analysis method. Returns the stored report when it is still current, otherwise computes and "
                        + "stores a new version. Methods for one security need isin; the others need hypothesis. Free of charge, "
                        + "except where a parameter says that it asks a language model.",
                List.of(text("method", "Id of the method, see insight_methods.", true),
                        text("hypothesis", "Id of the hypothesis.", false),
                        text("isin", "ISIN of the security for a method that looks at one security.", false),
                        text("parameters", "Settings as name=value pairs separated by a semicolon.", false),
                        new DeskTool.Parameter("force", "Compute even when the stored report is current.", DeskTool.Kind.FLAG, false)),
                arguments -> {
                    Hypothesis hypothesis = string(arguments, "hypothesis").isEmpty() ? null : hypothesis(insights, string(arguments, "hypothesis"));
                    String isin = string(arguments, "isin");
                    Hypothesis.Security security = isin.isEmpty() ? null : security(hypothesis, isin);
                    Insights.Outcome outcome = insights.run(string(arguments, "method"), hypothesis, security,
                            pairs(string(arguments, "parameters")), flag(arguments, "force"));
                    return DeskToolResult.text(came(insights, outcome) + ":\n" + ReportText.render(outcome.report(), zone));
                }));
        toolbox.register(new DeskTool("insight_refresh",
                "Bring all reports of a hypothesis up to date: news, review, price picture and company figures per security, and the summary. "
                        + "Only what is outdated is computed, from data and free of charge. Only when the user explicitly wants an assessment "
                        + "worded by a language model set assessed, which costs credit. Returns one line per report.",
                List.of(text("hypothesis", "Id of the hypothesis.", true),
                        new DeskTool.Parameter("force", "Compute everything anew.", DeskTool.Kind.FLAG, false),
                        new DeskTool.Parameter("assessed", "Also have a language model assess the hypothesis; costs credit.", DeskTool.Kind.FLAG, false)),
                arguments -> {
                    Hypothesis hypothesis = hypothesis(insights, string(arguments, "hypothesis"));
                    StringBuilder text = new StringBuilder();
                    for (Insights.Outcome outcome : insights.refresh(hypothesis, flag(arguments, "force"))) {
                        text.append(came(insights, outcome)).append(": ").append(ReportText.line(outcome.report(), zone)).append('\n');
                    }
                    if (flag(arguments, "assessed")) text.append(COMPUTED).append(": ").append(ReportText.line(insights.assess(hypothesis), zone)).append('\n');
                    return DeskToolResult.text(text.toString().stripTrailing());
                }));
        toolbox.register(new DeskTool("insight_reports",
                "The newest version of every stored report, one line each: id, version, kind, title, time, summary, and "
                        + "whether it is outdated. With hypothesis only the reports that belong to it.",
                List.of(text("hypothesis", "Id of a hypothesis to narrow the list.", false)),
                arguments -> {
                    String id = string(arguments, "hypothesis");
                    List<Report> list = id.isEmpty() ? insights.reports() : insights.reports(hypothesis(insights, id));
                    StringBuilder text = new StringBuilder();
                    for (Report report : list) {
                        Insights.Freshness freshness = insights.freshness(report);
                        text.append(ReportText.line(report, zone)).append(freshness.current() ? "" : " | veraltet: " + freshness.reason()).append('\n');
                    }
                    return DeskToolResult.text(text.length() == 0 ? "keine Berichte" : text.toString().stripTrailing());
                }));
        toolbox.register(new DeskTool("insight_report",
                "One stored report in full: head with data state, sources, method and the reports it rests on, then "
                        + "its findings, each marked as fact, metric, assumption, model conclusion or data gap.",
                List.of(text("id", "Id of the report, see insight_reports.", true),
                        new DeskTool.Parameter("version", "Version to read; the newest when left out.", DeskTool.Kind.NUMBER, false)),
                arguments -> {
                    String id = string(arguments, "id");
                    Object version = arguments.get("version");
                    Report report = (version == null || version.toString().isBlank() ? insights.report(id)
                            : insights.report(id, (int) Double.parseDouble(version.toString())))
                            .orElseThrow(() -> new IllegalArgumentException("Kein Bericht „" + id + "“ in dieser Version."));
                    return DeskToolResult.text(ReportText.render(report, zone));
                }));
        toolbox.register(new DeskTool("insight_report_file",
                "File a report you wrote yourself, as the next version of the series named by id. Write one finding per "
                        + "line. A line may start with 'Fakt:', 'Kennzahl:', 'Annahme:' or 'Lücke:'; every other line is "
                        + "stored as a model's conclusion. A line starting with '#' begins a new section with that title. "
                        + "Append ' (Quelle: …)' to a line to name its source.",
                List.of(text("id", "Id of the series: lower-case letters, digits, '-', '_', e.g. lieferketten-halbleiter.", true),
                        text("title", "Title of the report.", true),
                        text("hypothesis", "Id of the hypothesis it belongs to; leave out for none.", false),
                        text("summary", "Two or three sentences.", true),
                        text("text", "The findings, one per line.", true),
                        text("sources", "Sources you used, comma separated.", false)),
                arguments -> {
                    Report stored = insights.file(note(insights, arguments));
                    return DeskToolResult.text("abgelegt als " + stored.ref());
                }));
    }

    private static final String COMPUTED = "Neu berechnet";

    /** What came of a run. An old report is never passed off as a current one. */
    private static String came(Insights insights, Insights.Outcome outcome) {
        if (outcome.report().version() == 0) return "Keine Daten, deshalb nicht gespeichert";
        if (!outcome.reused()) return COMPUTED;
        return insights.freshness(outcome.report()).current() ? "Gespeichert und noch aktuell" : "Gespeichert, neuere Daten gibt es gerade nicht";
    }

    private static void registerCountries(DeskToolbox toolbox, Insights insights) {
        toolbox.register(new DeskTool("insight_countries",
                "What is known about the countries a company is connected with: seat by ISIN, the provider's profile, and "
                        + "entered sites, sales markets and suppliers, each with share, source and who stated it.",
                List.of(text("isin", "ISIN of the security.", true)),
                arguments -> {
                    StringBuilder lines = new StringBuilder();
                    for (CountryLink link : insights.countries().of(new Hypothesis.Security(string(arguments, "isin"), "", ""))) {
                        lines.append(link.country()).append(" | ").append(link.kind().label()).append(" | ")
                                .append(link.sharePercent() == null ? "-" : link.sharePercent().toPlainString() + " %").append(" | ")
                                .append(link.note().isBlank() ? "-" : link.note()).append(" | ").append(link.source()).append(" | ")
                                .append(link.origin().label()).append('\n');
                    }
                    return DeskToolResult.text(lines.length() == 0 ? "keine Länderbezüge" : lines.toString().stripTrailing());
                }));
        toolbox.register(new DeskTool("insight_country_link",
                "Enter a connection between a company and a country that you found in a source, e.g. a sales share from an "
                        + "annual report. It is stored as your suggestion and shown as an assumption until the user confirms it. "
                        + "Never enter a connection without a source you actually read.",
                List.of(text("isin", "ISIN of the security.", true),
                        text("country", "ISO country code with two letters.", true),
                        text("kind", "site, sales, supply or other.", true),
                        new DeskTool.Parameter("share", "Share in percent, 0 to 100; leave out when unknown.", DeskTool.Kind.NUMBER, false),
                        text("note", "What exactly is there, e.g. a plant.", false),
                        text("source", "Where it is stated: document with year, or address.", true)),
                arguments -> {
                    Object share = arguments.get("share");
                    CountryLink link = new CountryLink(new Hypothesis.Security(string(arguments, "isin"), "", "").subject(),
                            string(arguments, "country"), linkKind(string(arguments, "kind")),
                            share == null || share.toString().isBlank() ? null : new java.math.BigDecimal(share.toString().strip()),
                            string(arguments, "note"), string(arguments, "source"), CountryLink.Origin.MACHINE_SUGGESTED, insights.now());
                    insights.enter(link);
                    return DeskToolResult.text("eingetragen: " + link.kind().label() + " " + link.country());
                }));
        toolbox.register(new DeskTool("insight_country_unlink",
                "Withdraw an entered connection between a company and a country.",
                List.of(text("isin", "ISIN of the security.", true), text("country", "ISO country code.", true),
                        text("kind", "site, sales, supply or other.", true)),
                arguments -> {
                    insights.withdraw(new Hypothesis.Security(string(arguments, "isin"), "", "").subject(),
                            string(arguments, "country").toUpperCase(java.util.Locale.ROOT), linkKind(string(arguments, "kind")));
                    return DeskToolResult.text("zurückgezogen");
                }));
    }

    private static CountryLink.Kind linkKind(String text) {
        return switch (text.toLowerCase(java.util.Locale.ROOT)) {
            case "site", "standort" -> CountryLink.Kind.SITE;
            case "sales", "absatzmarkt", "absatz" -> CountryLink.Kind.SALES;
            case "supply", "zulieferer", "supplier" -> CountryLink.Kind.SUPPLY;
            case "other", "sonstiger bezug", "sonstiges" -> CountryLink.Kind.OTHER;
            default -> throw new IllegalArgumentException("Art „" + text + "“ gibt es nicht. Es gibt: site, sales, supply, other.");
        };
    }

    private static String methods(Insights insights) {
        StringBuilder text = new StringBuilder();
        for (AnalysisMethod method : insights.catalog().methods()) {
            text.append(method.id()).append(' ').append(method.version()).append(" | ").append(method.label()).append(" | ")
                    .append(method.kind().label()).append(" | ")
                    .append(method.scope() == AnalysisMethod.Scope.SECURITY ? "je Wertpapier" : "je Hypothese")
                    .append(method.usesModel() ? " | fragt auf Wunsch ein Sprachmodell" : " | rechnet ohne Sprachmodell").append('\n')
                    .append("  ").append(method.description()).append('\n')
                    .append("  braucht: ").append(String.join("; ", method.needs())).append('\n');
            for (AnalysisMethod.Parameter parameter : method.parameters()) {
                text.append("  parameter ").append(parameter.name()).append(" (Vorgabe ")
                        .append(parameter.defaultValue().isEmpty() ? "leer" : parameter.defaultValue()).append("): ")
                        .append(parameter.description()).append('\n');
            }
        }
        return text.toString().stripTrailing();
    }

    private static String sources(Insights insights, ZoneId zone) {
        StringBuilder text = new StringBuilder();
        for (DataSource source : insights.sources()) {
            text.append(source.id()).append(" | ").append(source.label()).append(" | ").append(source.content()).append(" | ")
                    .append(source.observations()).append(" Werte | zuletzt ").append(ReportText.moment(source.lastImport(), zone))
                    .append(" | ").append(source.terms()).append('\n');
        }
        if (!insights.storageNote().isBlank()) text.append(insights.storageNote()).append('\n');
        return text.toString().stripTrailing();
    }

    private static Hypothesis saveHypothesis(Insights insights, Map<String, Object> arguments) {
        String id = string(arguments, "id");
        if (!id.isEmpty()) hypothesis(insights, id);
        Hypothesis.Direction direction = switch (string(arguments, "direction").toLowerCase(java.util.Locale.ROOT)) {
            case "rising", "steigend", "up" -> Hypothesis.Direction.RISING;
            case "falling", "fallend", "down" -> Hypothesis.Direction.FALLING;
            default -> Hypothesis.Direction.OPEN;
        };
        List<Hypothesis.Security> securities = new ArrayList<>();
        for (String isin : list(string(arguments, "isins"), ",")) securities.add(new Hypothesis.Security(isin, "", isin));
        return insights.save(new Hypothesis(id, 0, string(arguments, "title"), string(arguments, "statement"), direction,
                list(string(arguments, "countries"), ","), list(string(arguments, "sectors"), ","), securities,
                string(arguments, "horizon"), list(string(arguments, "refutation"), ";"), Hypothesis.State.OPEN,
                Hypothesis.Origin.MACHINE_SUGGESTED, insights.now()));
    }

    private static Report note(Insights insights, Map<String, Object> arguments) {
        String id = string(arguments, "id");
        if (!id.matches("[a-z0-9][a-z0-9_-]{1,60}")) {
            throw new IllegalArgumentException("Die Kennung darf nur Kleinbuchstaben, Ziffern, '-' und '_' enthalten.");
        }
        String hypothesisId = string(arguments, "hypothesis");
        if (!hypothesisId.isEmpty()) hypothesis(insights, hypothesisId);
        List<ReportSection> sections = new ArrayList<>();
        String title = "Befunde";
        List<Finding> findings = new ArrayList<>();
        for (String raw : string(arguments, "text").split("\\R")) {
            String line = raw.strip().replaceFirst("^[-*•]\\s*", "");
            if (line.isEmpty()) continue;
            if (line.startsWith("#")) {
                if (!findings.isEmpty()) sections.add(new ReportSection(title, findings));
                title = line.replaceFirst("^#+\\s*", "");
                findings = new ArrayList<>();
                continue;
            }
            String source = "Assistent";
            java.util.regex.Matcher named = java.util.regex.Pattern.compile("\\s*\\(Quelle:\\s*([^)]*)\\)\\s*$").matcher(line);
            if (named.find()) {
                source = named.group(1).strip();
                line = line.substring(0, named.start()).strip();
            }
            Finding.Kind kind = Finding.Kind.AI_CONCLUSION;
            for (Map.Entry<String, Finding.Kind> prefix : PREFIXES.entrySet()) {
                if (line.regionMatches(true, 0, prefix.getKey(), 0, prefix.getKey().length())) {
                    kind = prefix.getValue();
                    line = line.substring(prefix.getKey().length()).strip();
                    break;
                }
            }
            if (!line.isEmpty()) findings.add(new Finding(kind, Finding.Signal.NONE, line, source));
        }
        if (!findings.isEmpty()) sections.add(new ReportSection(title, findings));
        if (sections.isEmpty()) throw new IllegalArgumentException("Der Bericht enthält keinen Befund.");
        return new Report("note/" + id, 0, ReportKind.NOTE, hypothesisId.isEmpty() ? "" : "hypothesis:" + hypothesisId, hypothesisId,
                string(arguments, "title"), insights.now(), null, null, null, "assistant", "", Map.of(),
                list(string(arguments, "sources"), ","), List.of(), string(arguments, "summary"), sections);
    }

    private static final Map<String, Finding.Kind> PREFIXES = prefixes();

    private static Map<String, Finding.Kind> prefixes() {
        Map<String, Finding.Kind> map = new LinkedHashMap<>();
        map.put("Fakt:", Finding.Kind.FACT);
        map.put("Kennzahl:", Finding.Kind.METRIC);
        map.put("Annahme:", Finding.Kind.ASSUMPTION);
        map.put("Lücke:", Finding.Kind.GAP);
        map.put("Datenlücke:", Finding.Kind.GAP);
        return map;
    }

    private static Hypothesis hypothesis(Insights insights, String id) {
        return insights.hypothesis(id).orElseThrow(() -> new IllegalArgumentException("Keine Hypothese „" + id + "“. Es gibt: "
                + String.join(", ", insights.hypotheses().stream().map(Hypothesis::id).toList()) + "."));
    }

    /** The hypothesis' own entry for the ISIN when it has one, so the report carries the security's name. */
    private static Hypothesis.Security security(Hypothesis hypothesis, String isin) {
        if (hypothesis != null) {
            for (Hypothesis.Security security : hypothesis.instruments()) {
                if (security.isin().equalsIgnoreCase(isin.strip())) return security;
            }
        }
        return new Hypothesis.Security(isin, "", isin);
    }

    private static Map<String, String> pairs(String text) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String pair : list(text, ";")) {
            int equals = pair.indexOf('=');
            if (equals > 0) map.put(pair.substring(0, equals).strip(), pair.substring(equals + 1).strip());
        }
        return map;
    }

    private static List<String> list(String text, String separator) {
        return Arrays.stream(text.split(separator)).map(String::strip).filter(part -> !part.isEmpty()).toList();
    }

    private static String string(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString().strip();
    }

    private static boolean flag(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value instanceof Boolean flag ? flag : value != null && "true".equalsIgnoreCase(value.toString().strip());
    }

    private static DeskTool.Parameter text(String name, String description, boolean required) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.TEXT, required);
    }
}
