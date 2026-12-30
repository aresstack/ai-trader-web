package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.time.LocalDate;

/**
 * What the calendar offers other windows to show: the strip with what lies ahead for a security somebody is about to
 * buy, and the calendar itself, opened at one date. Used on the FX thread.
 */
public final class EventViews {
    /** Reminders and notices may be older than their date. */
    private static final int BACK = 30, AHEAD = 400;

    private final EventDesk desk;

    EventViews(EventDesk desk) {
        this.desk = desk;
    }

    /** A new strip for a window; whoever makes it closes it. A click on one of its lines opens the calendar there. */
    public DatesAhead ahead(FxWorkspace workspace) {
        return new DatesAhead(desk, date -> open(workspace, date));
    }

    /** Opens the calendar with this date chosen. The end of a product is no date of the calendar, so its week is all there is. */
    public void open(FxWorkspace workspace, UpcomingEvent date) {
        open(workspace, new EventDesk.Wanted(date.day(), date.entry().map(CalendarEntry::id).orElse("")));
    }

    /** The same by the {@link CalendarItem#key()} a reminder has kept; without the date any more the calendar opens as it is. */
    public void open(FxWorkspace workspace, String key) {
        desk.worker().execute(() -> {
            LocalDate today = desk.today();
            CalendarItem item = desk.between(today.minusDays(BACK), today.plusDays(AHEAD)).stream().filter(known -> known.key().equals(key)).findFirst().orElse(null);
            Platform.runLater(() -> open(workspace, item == null ? null : new EventDesk.Wanted(item.day(), item.entry().id())));
        });
    }

    private void open(FxWorkspace workspace, EventDesk.Wanted wanted) {
        // The window may only be built by the command, so it finds what is wanted when it is there.
        if (wanted != null) desk.want(wanted);
        if (workspace != null) workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.EVENT_CALENDAR));
    }
}
