package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Distance;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Alarms that went off and nobody has looked at yet, and those that are about to. */
public final class AlarmHints implements WatchHints.Source {
    /** From this distance on an alarm is about to go off, in percent. */
    private static final double NEAR = 1.5;

    /** A list of forty values asks forty times in a row; the distances may be this old. */
    private static final Duration KEPT = Duration.ofSeconds(3);

    private record Known(List<AlertView> views, long readAt) {
    }

    private final AlertDesk desk;
    private volatile Known known;

    public AlarmHints(AlertDesk desk) {
        this.desk = desk;
        desk.onChange(() -> known = null);
    }

    private List<AlertView> views() {
        Known current = known;
        if (current == null || System.nanoTime() - current.readAt() > KEPT.toNanos()) {
            current = new Known(desk.views(), System.nanoTime());
            known = current;
        }
        return current.views();
    }

    @Override public List<WatchHint> hints(Watched value) {
        return views().stream().filter(view -> about(view.alert().instrument(), value)).flatMap(view -> hint(view, value).stream()).toList();
    }

    private static boolean about(Instrument instrument, Watched value) {
        if (instrument == null) return false;
        if (instrument.id().equals(value.entry().listing().instrumentId())) return true;
        return !instrument.isin().isBlank() && instrument.isin().equalsIgnoreCase(value.entry().isin());
    }

    private static Optional<WatchHint> hint(AlertView view, Watched value) {
        WorkspaceCommand open = WorkspaceCommand.OpenPanel.of(PanelKind.ALERTS);
        String note = view.alert().note().isEmpty() ? "" : " " + view.alert().note();
        if (view.state() == AlertView.State.FRESH) {
            return Optional.of(new WatchHint(WatchHint.ACT + 9, WatchHint.Symbol.ALARM, "Alarm ausgelöst",
                    "Dein Alarm „" + view.alert().text() + "“ hat ausgelöst." + note, open));
        }
        if (view.state() != AlertView.State.ARMED || WishAlarms.is(view.alert())) return Optional.empty();
        // The price of this row is newer than the one the alarm was last checked with, as long as it is the same venue's.
        boolean same = view.follows() != null && view.follows().id().equals(value.entry().listing().id());
        Distance distance = same && view.mark() != null && value.last().isPresent()
                ? Distance.of(value.last().get(), view.mark()).orElse(view.distance()) : view.distance();
        if (distance == null || view.mark() == null || distance.percent() > NEAR) return Optional.empty();
        String way = BriefingText.percent(distance.percent());
        return Optional.of(new WatchHint(WatchHint.TODAY + 12, WatchHint.Symbol.ALARM, "Alarm nah, " + way,
                "Dein Alarm „" + view.alert().text() + "“ löst aus, wenn der Kurs noch " + way + " läuft." + note, open));
    }

    @Override public Subscription onChange(Runnable changed) {
        return desk.onChange(changed);
    }
}
