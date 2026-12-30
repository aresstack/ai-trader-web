package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.Happening;

import java.time.Duration;
import java.util.List;

/**
 * Reports things that happen once: headlines, insider reports, new ratings. It is asked only while an alarm
 * waits for it. A source that learns of things by itself, e.g. of an executed order, hands them to
 * {@link AlertDesk#happened} or {@link AlertDesk#answered} instead.
 */
public interface AlertSource {
    /** The name conditions ask for, e.g. {@link Happening#NEWS}. */
    String name();

    /** How often it is worth asking. */
    Duration every();

    /**
     * What there is for these alarms, also what was reported before. May block; called on a worker.
     *
     * @throws RuntimeException when it cannot answer now; it is asked again later
     */
    List<Happening> read(List<Alert> waiting);

    /**
     * Why the last reading was no answer for this alarm, in a few words for the list of alarms, e.g. "keine
     * Insidermeldungen für diesen Wert"; empty when it was one, be it that nothing has happened. Answers at once.
     */
    default String missing(Alert alert) {
        return "";
    }
}
