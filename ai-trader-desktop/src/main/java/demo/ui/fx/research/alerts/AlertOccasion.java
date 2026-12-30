package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.conditions.AnalystCondition;
import com.aresstack.aitrader.domain.alerts.conditions.InsiderCondition;

import java.util.Optional;

/** What some window is all about and an alarm can wait for, so that it takes one click there and no settings. */
public enum AlertOccasion {
    INSIDER_PURCHASE("Alarm bei Insiderkauf", new InsiderCondition(InsiderCondition.Trade.BUY)),
    ANALYST_RATING("Alarm bei neuer Analystenbewertung", new AnalystCondition());

    private final String label;
    private final AlertCondition condition;

    AlertOccasion(String label, AlertCondition condition) {
        this.label = label;
        this.condition = condition;
    }

    String label() {
        return label;
    }

    AlertCondition condition() {
        return condition;
    }

    /** What a window of this kind is about; empty for most of them, and for null. */
    static Optional<AlertOccasion> of(PanelKind window) {
        return switch (window) {
            case INSIDER_TRADES -> Optional.of(INSIDER_PURCHASE);
            case ANALYSTS -> Optional.of(ANALYST_RATING);
            case null, default -> Optional.empty();
        };
    }
}
