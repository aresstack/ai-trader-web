package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.domain.alerts.AlertField;

import java.util.List;

/**
 * The saved searches an alarm can wait for. Whoever runs them provides this service and hands new hits to
 * {@code AlertDesk.happened}, named {@code Happening.SCREENER} with the search in the detail {@code profile}.
 */
public interface AlertSearches {
    /** Every search with its market: the value names it for good, the label is what the user calls it. */
    List<AlertField.Choice> choices();

    /** Brings that search on screen. May be called on any thread. */
    void open(String profile);
}
