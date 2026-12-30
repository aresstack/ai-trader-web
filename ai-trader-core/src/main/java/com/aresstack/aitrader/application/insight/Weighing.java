package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Finding.Signal;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;

import java.util.ArrayList;
import java.util.List;

/**
 * What speaks for a hypothesis and what against it: the findings of its partial reports, sorted by the direction it expects.
 * Fixed arithmetic; no model is asked. When it expects none, rising counts as "for" and falling as "against". The review
 * measures the hypothesis itself, so its prices count for neither side; they would be weighed twice.
 *
 * @param directed whether the hypothesis expects a direction
 * @param missing  the data gaps the partial reports state
 */
public record Weighing(boolean directed, List<Argument> supporting, List<Argument> contradicting, List<Argument> missing) {
    /** One finding and the partial report it stands in. */
    public record Argument(Report report, Finding finding) {
    }

    public Weighing {
        supporting = List.copyOf(supporting);
        contradicting = List.copyOf(contradicting);
        missing = List.copyOf(missing);
    }

    public static Weighing of(Hypothesis hypothesis, List<Report> partials) {
        Signal wanted = hypothesis.direction() == Hypothesis.Direction.FALLING ? Signal.DOWN : Signal.UP;
        List<Argument> supporting = new ArrayList<>(), contradicting = new ArrayList<>(), missing = new ArrayList<>();
        for (Report partial : partials) {
            for (Finding finding : partial.findings()) {
                Argument argument = new Argument(partial, finding);
                if (finding.kind() == Finding.Kind.GAP) missing.add(argument);
                else if (finding.signal() != Signal.NONE && partial.kind() != ReportKind.REVIEW) (finding.signal() == wanted ? supporting : contradicting).add(argument);
            }
        }
        return new Weighing(hypothesis.direction() != Hypothesis.Direction.OPEN, supporting, contradicting, missing);
    }
}
