package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventExposure;

/**
 * One hint for one watched holding period about one change of an event. Informational only; it
 * blocks nothing, in particular no sale.
 *
 * @param before exposure with the timing before the change; null for a newly known event
 */
public record EventNotice(String watchId, EventChange change, EventExposure before, EventExposure after) {
    private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy");

    public String text() {
        String subject = change.subject().display();
        String what = change.kind().label();
        String date = DAY.format(change.after().date()) + (change.after().phase().known() ? " " + change.after().phase().label() : "");
        return switch (change.type()) {
            case ADDED -> subject + ": " + what + " neu bekannt am " + date + ", zum Haltezeitraum " + after.label() + ".";
            case RESCHEDULED -> subject + ": " + what + " verschoben von " + DAY.format(change.before().date()) + " auf " + date
                    + ", zum Haltezeitraum jetzt " + after.label() + (before == null ? "" : " (zuvor " + before.label() + ")") + ".";
            case CORRECTED -> subject + ": " + what + " am " + date + ", bisher war der Tag nur geschätzt, zum Haltezeitraum jetzt "
                    + after.label() + (before == null ? "" : " (zuvor " + before.label() + ")") + ".";
            case REFINED -> subject + ": " + what + " am " + date + " genauer bekannt, zum Haltezeitraum jetzt " + after.label()
                    + (before == null ? "" : " (zuvor " + before.label() + ")") + ".";
        };
    }
}
