package demo.ui.fx.trading;

import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.Outcome;

/**
 * How often the signal of a strategy was right at all measured shares, not only at the one in focus.
 *
 * @param asSet false when the strategy has other settings here than those it was measured with
 */
record HitRate(EvidenceReport report, boolean asSet) {
    /** The whole statement and what it rests on, for a tooltip. */
    String more() {
        return (asSet ? "" : "Gemessen mit den üblichen Einstellungen, nicht mit Ihren.\n") + EvidenceText.sentence(report) + "\n" + EvidenceText.basisLine(report);
    }

    /** "Bei allen Aktien: Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle. Kein messbarer Vorteil." */
    String sentence() {
        Outcome outcome = report.headline();
        return "Bei allen Aktien" + (asSet ? "" : ", mit den üblichen Einstellungen") + ": " + EvidenceText.brief(report, outcome) + "."
                + (outcome.enough() ? " " + EvidenceText.verdict(report, outcome) : "");
    }
}
