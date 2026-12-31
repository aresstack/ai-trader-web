package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.application.chart.template.ChartTemplate;
import com.aresstack.aitrader.application.chart.template.ChartTemplate.Part;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.ComparisonSpec;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import com.aresstack.aitrader.domain.ChartRange;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Says what a chart template holds: "6 Monate, 1 Tag · Kerzen · SMA 20, SMA 50, RSI 14, Volumen". */
final class TemplateText {
    private TemplateText() {
    }

    static String of(ChartTemplate template) {
        return of(template.settings(), template.parts());
    }

    static String of(ChartSettings chart, Set<Part> parts) {
        List<String> said = new ArrayList<>();
        if (parts.contains(Part.TIME)) said.add(chart.range() + ", " + ChartRange.periodLabel(chart.period()));
        if (parts.contains(Part.LOOK)) {
            said.add(chart.style().toString());
            if (!chart.comparisons().isEmpty()) {
                said.add("Vergleich mit " + String.join(", ", chart.comparisons().stream().map(ComparisonSpec::label).filter(label -> !label.isEmpty()).toList()));
            }
            if (chart.contributions()) said.add("Indexbeiträge");
            if (chart.patternsHidden() || chart.patterns() != null && chart.patterns().isEmpty()) said.add("ohne Muster");
        }
        if (parts.contains(Part.INDICATORS)) said.add(indicators(chart));
        return String.join(" · ", said);
    }

    private static String indicators(ChartSettings chart) {
        List<String> names = new ArrayList<>();
        for (OverlaySpec overlay : chart.overlays()) names.add(IndicatorSpec.fromOverlay(overlay).map(IndicatorSpec::label).orElse(overlay.type()));
        if (chart.showVolume()) names.add("Volumen");
        return names.isEmpty() ? "keine Indikatoren" : String.join(", ", names);
    }
}
