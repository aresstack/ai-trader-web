package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.domain.alerts.Alert;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** Deletes and changes alarms in a way the user can take back: a small card says what happened and offers it. */
final class AlertUndo {
    /** So many are named on the card of a deletion. */
    private static final int NAMED = 4;

    private final AlertDesk desk;
    private final AlertNotices.Mentions mentions;
    private final Clock clock;

    AlertUndo(AlertDesk desk, AlertNotices.Mentions mentions, Clock clock) {
        this.desk = desk;
        this.mentions = mentions;
        this.clock = clock;
    }

    /** @return the ones that were there and are gone now */
    List<Alert> remove(Collection<String> ids) {
        List<Alert> removed = ids.stream().map(desk::remove).flatMap(Optional::stream).toList();
        if (removed.isEmpty()) return removed;
        String text = removed.size() == 1 ? removed.getFirst().line() : removed.stream().map(alert -> alert.name().isEmpty() ? alert.text() : alert.name())
                .distinct().limit(NAMED).collect(Collectors.joining(", "));
        mentions.mention(new Notice("alerts-removed", Notice.Kind.INFO, removed.size() == 1 ? "Alarm gelöscht" : removed.size() + " Alarme gelöscht", text, null,
                clock.instant(), null).offering(Notice.Action.of("Rückgängig", () -> removed.forEach(desk::restore))), false);
        return removed;
    }

    /** Somebody has changed an alarm for the user, who may not be looking at the list. */
    void changed(Alert before, Alert after) {
        String title = before.on() == after.on() ? "Alarm geändert" : after.on() ? "Alarm eingeschaltet" : "Alarm ausgeschaltet";
        String text = before.text().equals(after.text()) ? after.line() : after.line() + "\nVorher: " + before.text();
        mentions.mention(new Notice("alert-changed-" + after.id(), Notice.Kind.INFO, title, text, after.instrument(), clock.instant(), null)
                .offering(Notice.Action.of("Rückgängig", () -> {
                    desk.remove(after.id());
                    desk.restore(before);
                })), false);
    }
}
