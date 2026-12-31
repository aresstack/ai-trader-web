package demo.ui.fx.world;

import com.aresstack.aitrader.domain.Instrument;

/** The way from a share into the window "Weltlage": which events reach it, and where in the world it does business. To be found among the research services. */
public interface WorldOfShare {
    /** Whether the window has an answer for this security: it is a share, or a product on one. Answers at once. */
    boolean knows(Instrument security);

    /**
     * Opens the window with the events that reach the share, or the one behind a product; call on the interface thread.
     *
     * @param event id of the event to begin with; null for the share itself with its countries
     */
    void show(Instrument security, String event);
}
