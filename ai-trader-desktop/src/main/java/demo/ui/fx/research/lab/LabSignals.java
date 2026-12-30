package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.evidence.EvidenceTools;
import com.aresstack.aitrader.application.python.PythonData.Missing;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/** What the program measured about patterns and signals, for a script: the figures behind the card of a signal. */
final class LabSignals {
    /** The measurement keeps no more. */
    private static final int MOST_DAYS = 60;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private record Row(EvidenceReport report, Outcome outcome) {
    }

    private final ResearchServices services;
    private final LabNames names;

    LabSignals(ResearchServices services, LabNames names) {
        this.services = services;
        this.names = names;
    }

    /** One row for every signal and every number of trading days after it. */
    PythonFrame trackRecord(Map<String, Object> question) {
        Evidence evidence = measured();
        Situation situation = situation(question);
        List<Row> rows = new ArrayList<>();
        Map<String, String> rules = new LinkedHashMap<>();
        for (EvidenceSubject subject : evidence.subjects()) {
            evidence.report(subject.id(), situation).ifPresent(report -> {
                report.outcomes().forEach(outcome -> rows.add(new Row(report, outcome)));
                rules.put(subject.id(), subject.rule());
            });
        }
        if (rows.isEmpty()) throw new Missing("Für " + situation.text() + " ist nichts gemessen.");
        Map<String, List<?>> columns = new LinkedHashMap<>();
        BiFunction<String, Function<Row, ?>, List<?>> column = (name, value) -> columns.put(name, LabPrices.listed(rows.stream().map(value)));
        column.apply("signal", row -> row.report().subject().label());
        column.apply("id", row -> row.report().subject().id());
        column.apply("family", row -> row.report().subject().family().label());
        column.apply("expectation", row -> row.report().subject().expectation().label());
        column.apply("days", row -> row.outcome().days());
        column.apply("cases", row -> row.outcome().cases());
        column.apply("dates", row -> row.outcome().dates());
        column.apply("mean", row -> row.outcome().mean());
        column.apply("usual_mean", row -> row.outcome().usualMean());
        column.apply("advantage", row -> row.outcome().advantage());
        column.apply("low", row -> row.outcome().low());
        column.apply("high", row -> row.outcome().high());
        column.apply("median", row -> row.outcome().median());
        column.apply("higher", row -> row.outcome().higher());
        column.apply("usual_higher", row -> row.outcome().usualHigher());
        column.apply("any_day", row -> row.outcome().anyDay());
        column.apply("check_cases", row -> row.outcome().checkCases());
        column.apply("check_advantage", row -> row.outcome().checkAdvantage());
        column.apply("verdict", row -> row.outcome().verdict().label());
        EvidenceReport any = rows.get(0).report();
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("situation", situation.text());
        about.put("securities", any.securities());
        about.put("from", any.from().toString());
        about.put("check_from", any.checkFrom().toString());
        about.put("to", any.to().toString());
        about.put("costs", any.costs());
        about.put("rules", rules);
        return new PythonFrame(columns, about, "Gemessene Signale, " + situation.text() + ": " + any.securities() + " Aktien, "
                + DAY.format(any.from()) + " bis " + DAY.format(any.to()));
    }

    /** Which share gave which signal within the newest trading days. */
    PythonFrame given(Map<String, Object> question, int days) {
        Evidence evidence = measured();
        String where = String.valueOf(question.getOrDefault("where", "")).strip();
        int most = Math.max(1, Math.min(MOST_DAYS, days));
        List<SignalDay> found;
        String whose;
        Situation.Market market = market(where);
        if (market != null) {
            found = evidence.signals(market, most);
            whose = market.label();
        } else {
            LabNames.Found share = names.find(where);
            if (evidence.situation(share.isin()).equals(Situation.ANY)) {
                throw new Missing("Zu " + share.described() + " sind keine Signale gemessen. Gemessen werden die Aktien der großen Indizes.");
            }
            found = evidence.signals(share.isin(), most);
            whose = share.described();
        }
        Map<String, String> labels = new LinkedHashMap<>();
        evidence.subjects().forEach(subject -> labels.put(subject.id(), subject.label()));
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("day", found.stream().map(SignalDay::day).toList());
        columns.put("name", found.stream().map(SignalDay::name).toList());
        columns.put("isin", found.stream().map(SignalDay::isin).toList());
        columns.put("market", found.stream().map(signal -> signal.market().id()).toList());
        columns.put("signal", found.stream().map(signal -> labels.getOrDefault(signal.subject(), signal.subject())).toList());
        columns.put("id", found.stream().map(SignalDay::subject).toList());
        LocalDate newest = evidence.status().newestDay();
        return new PythonFrame(columns, Map.of(), "Signale, " + whose + ", letzte " + most + " Handelstage" + (newest == null ? "" : " bis " + DAY.format(newest)));
    }

    private Evidence measured() {
        Evidence evidence = services.find(Evidence.class).orElseThrow(() -> new Missing("Die Messung der Signale ist nicht eingerichtet."));
        EvidenceStatus status = evidence.status();
        if (status.hasResults()) return evidence;
        throw new Missing("Die Signale sind noch nicht gemessen: " + status.state().label() + (status.total() > 0 ? ", " + status.done() + " von " + status.total() + " Aktien" : "")
                + "." + (status.message().isEmpty() ? "" : " " + status.message()));
    }

    private static Situation situation(Map<String, Object> question) {
        try {
            return EvidenceTools.situation(question);
        } catch (IllegalArgumentException unknown) {
            throw new Missing(unknown.getMessage());
        }
    }

    /** The market with this short name; null for the name of a share. */
    private static Situation.Market market(String text) {
        try {
            return EvidenceTools.market(text);
        } catch (IllegalArgumentException share) {
            return null;
        }
    }
}
