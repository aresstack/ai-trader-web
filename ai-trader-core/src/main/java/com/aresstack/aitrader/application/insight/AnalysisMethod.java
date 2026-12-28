package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One analysis procedure of the catalogue. A method is found by its id, states its version, its parameters and
 * the data it needs, and returns a report; it knows neither the user interface nor who called it, so the user,
 * a schedule and the assistant run the same thing. Fixed methods compute without a model; a method that asks a
 * model says so in {@link #usesModel()}.
 */
public interface AnalysisMethod {
    /** What a method is run on. */
    enum Scope {
        /** One security; the report is shared by every hypothesis naming it. */
        SECURITY,
        /** One hypothesis as a whole. */
        HYPOTHESIS
    }

    /** A named setting with its default. */
    record Parameter(String name, String description, String defaultValue) {
    }

    /**
     * Everything a run gets.
     *
     * @param hypothesis the hypothesis; null for a security analysed on its own
     * @param security   the security of a {@link Scope#SECURITY} run; null otherwise
     * @param parameters the method's parameters, defaults filled in
     * @param partials   for a condensing method: the newest partial reports it may build on
     * @param countries  what is known about the countries a company is connected with
     * @param record     takes values worth keeping in the data store
     * @param worded     when the hypothesis was worded first; null without a hypothesis
     */
    record Run(Hypothesis hypothesis, Hypothesis.Security security, Map<String, String> parameters, Evidence evidence,
               List<Report> partials, InsightModel model, Clock clock, CompanyCountries countries,
               Consumer<List<Observation>> record, java.time.Instant worded) {
        public int number(String name, int fallback) {
            try {
                return Integer.parseInt(parameters.getOrDefault(name, "").strip());
            } catch (NumberFormatException notANumber) {
                return fallback;
            }
        }
    }

    String id();

    /** Changes whenever the same data would give a different report. */
    String version();

    String label();

    String description();

    ReportKind kind();

    Scope scope();

    default List<Parameter> parameters() {
        return List.of();
    }

    /** The data the method reads, for the catalogue. */
    List<String> needs();

    default boolean usesModel() {
        return false;
    }

    /** How long a stored result counts as current when nothing it rests on has changed. */
    Duration validFor();

    /**
     * Computes the report as a draft (version 0). Missing data is no failure: the report states the gap.
     *
     * @param reportId the id of the series the result belongs to
     */
    Report run(String reportId, Run run);
}
