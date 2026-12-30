package demo.ui.fx.research.insight;

import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportSection;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Findings as sentences, one below the other. A small line says what they rest on, so that nobody takes an assumption or a
 * conclusion for a fact; it stands once below all that rest on the same.
 */
final class Statements extends VBox {
    /** @param names the reader's name of a source */
    Statements(List<Finding> findings, UnaryOperator<String> names) {
        super(3);
        getStyleClass().add("statements");
        setMinWidth(0);
        for (int at = 0; at < findings.size(); at++) {
            Finding finding = findings.get(at);
            getChildren().add(text(finding.text(), finding.kind() == Finding.Kind.GAP ? "statement-missing" : "statement"));
            String source = source(finding, names);
            boolean last = at == findings.size() - 1 || !source(findings.get(at + 1), names).equals(source);
            if (last && !source.isEmpty()) getChildren().add(text(source, "statement-source"));
        }
    }

    /** Everything a report says, with the headings of its sections. */
    static VBox of(Report report, UnaryOperator<String> names) {
        VBox box = new VBox(4);
        box.setMinWidth(0);
        for (ReportSection section : report.sections()) box.getChildren().addAll(text(section.title(), "statement-heading"), new Statements(section.findings(), names));
        return box;
    }

    static Label text(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    /** What a finding rests on; empty for what is only missing. */
    static String source(Finding finding, UnaryOperator<String> names) {
        String name = finding.source().isBlank() ? "" : names.apply(finding.source());
        return switch (finding.kind()) {
            case FACT -> name.isEmpty() ? "" : "Quelle: " + name;
            case METRIC -> name.isEmpty() ? "Eigene Berechnung" : Character.toUpperCase(name.charAt(0)) + name.substring(1);
            case ASSUMPTION -> name.isEmpty() ? "Annahme" : "Annahme: " + name;
            case AI_CONCLUSION -> "Einschätzung eines Sprachmodells";
            case GAP -> "";
        };
    }
}
