package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.world.CaseReport;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the chosen line of the list means for the map: which countries are coloured, how strongly, and what that says. */
final class CaseMarks {
    /** Countries where something else is running stay faintly visible, so one sees where a click finds something. */
    private static final double FAINT = 0.3;
    /** Countries an event is about because of a rule rather than because the reports name them. */
    private static final double BY_RULE = 0.35;

    private CaseMarks() {
    }

    /** @param counts how many of the events that pass the filters run in each country */
    static GlobePane.Marks of(Map<String, Integer> counts, CaseRow chosen, WorldSubject subject) {
        int most = counts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        Map<String, Double> strength = new HashMap<>();
        counts.forEach((code, count) -> strength.put(code, FAINT * WorldText.heat(count, most)));
        String about = switch (chosen) {
            case CaseRow.Event event -> {
                event(event.entry().impact(), strength);
                yield "Länder des Vorgangs „" + event.title() + "“";
            }
            case CaseRow.Loose loose -> {
                reports(loose.reports(), strength);
                yield "Länder, um die es in den einzelnen Meldungen geht";
            }
            case CaseRow.Share share -> {
                places(subject.exposures(), strength);
                yield subject.exposures().isEmpty() ? "" : "Umsatz- und Lieferländer von " + share.title();
            }
            case null -> "";
        };
        return new GlobePane.Marks(counts, Map.copyOf(strength), about);
    }

    private static void event(CaseImpact impact, Map<String, Double> strength) {
        int most = impact.countries().stream().mapToInt(CaseImpact.CountryStep::named).max().orElse(0);
        for (CaseImpact.CountryStep step : impact.countries()) {
            double wanted = step.acting() ? 1 : step.named() > 0 ? 0.4 + 0.4 * WorldText.heat(step.named(), most) : BY_RULE;
            put(strength, step.code(), wanted);
        }
    }

    private static void reports(List<CaseReport> reports, Map<String, Double> strength) {
        Map<String, Integer> named = new HashMap<>();
        for (CaseReport report : reports) for (String code : report.countries()) named.merge(code, 1, Integer::sum);
        int most = named.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        named.forEach((code, count) -> put(strength, code, WorldText.heat(count, most)));
    }

    private static void places(List<Exposure> exposures, Map<String, Double> strength) {
        double most = exposures.stream().filter(exposure -> exposure.percent() != null).mapToDouble(Exposure::percent).max().orElse(0);
        for (Exposure exposure : exposures) {
            double wanted = exposure.percent() == null || most <= 0 ? 0.45 : 0.35 + 0.65 * Math.sqrt(Math.min(1, exposure.percent() / most));
            put(strength, exposure.country(), wanted);
        }
    }

    /** The euro area stands for its members; of two reasons to colour a country the stronger one counts. */
    private static void put(Map<String, Double> strength, String code, double wanted) {
        for (String member : HeadlinePlaces.spread(List.of(code))) strength.merge(member, wanted, Math::max);
    }
}
