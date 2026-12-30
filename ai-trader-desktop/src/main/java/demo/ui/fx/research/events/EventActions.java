package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.events.CalendarFile;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.events.ReminderTime;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.events.EventSubject;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/** What can be done with a date, the same from a tile, a row and the details: open the chart, be reminded, save it, trade. */
final class EventActions {
    private static final String REMINDERS_MISSING = "Erinnerungen gibt es, sobald die Kursalarme laufen.";

    private final EventDesk desk;
    private final FxWorkspace workspace;
    private final Consumer<String> tell;
    private File lastFolder;

    /** @param tell shows a short message in the window; an empty one takes it away */
    EventActions(EventDesk desk, FxWorkspace workspace, Consumer<String> tell) {
        this.desk = desk;
        this.workspace = workspace;
        this.tell = tell;
    }

    // --- The security behind a date ------------------------------------------------------------

    /** The security a date is about as far as it is at hand: an own product itself, else the share of the company. */
    private Optional<Instrument> known(CalendarItem item) {
        return item.group() == CalendarItem.Group.PRODUCT_END ? Optional.of(item.own().instrument()) : desk.companies().known(item.entry().subject());
    }

    /** The same, after a search in the background when it is not at hand. */
    private void find(CalendarItem item, Consumer<Optional<Instrument>> then) {
        EventSubject subject = item.entry().subject();
        Optional<Instrument> known = known(item);
        if (known.isPresent()) {
            then.accept(known);
            return;
        }
        desk.worker().execute(() -> {
            Optional<Instrument> found;
            try {
                found = desk.companies().find(subject);
            } catch (RuntimeException unavailable) {
                found = Optional.empty();
            }
            Optional<Instrument> answer = found;
            Platform.runLater(() -> then.accept(answer));
        });
    }

    /** Why the chart of a security cannot be opened right now; empty when it can. */
    String chartGap(CalendarItem item) {
        if (!desk.connected()) return "Für Kurse und Charts bitte zuerst anmelden.";
        if (item.group() == CalendarItem.Group.PRODUCT_END) return "";
        if (item.entry().subject().named()) return "Einen Chart gibt es, sobald die Aktie gehandelt wird.";
        return desk.companies().missing(item.entry().subject()) ? item.title() + " gibt es bei comdirect nicht, oder der Name ist nicht eindeutig." : "";
    }

    /** The security of a date for the windows that go by the calendar, as far as it is at hand; null for an economic date. */
    InstrumentTransfer transfer(CalendarItem item) {
        return item.group().security() ? known(item).map(InstrumentTransfer::of).orElse(null) : null;
    }

    /** Passes the security of a date on to the linked windows; an economic date has none. */
    void pick(CalendarItem item, Chart chart) {
        with(item, security -> workspace.pick(security, null, chart));
    }

    /** Opens another chart, for this security alone. */
    void openChart(CalendarItem item) {
        with(item, security -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, security, null)));
    }

    private void with(CalendarItem item, Consumer<Instrument> then) {
        if (!item.group().security() || workspace == null) return;
        String gap = chartGap(item);
        if (!gap.isEmpty()) {
            tell.accept(gap);
            return;
        }
        find(item, found -> {
            tell.accept(found.isEmpty() ? chartGap(item) : "");
            found.ifPresent(then);
        });
    }

    // --- The menu ------------------------------------------------------------------------------

    /** The right-click menu: what the calendar offers, then what every window offers for the security. */
    void menu(CalendarItem item, Node owner, double screenX, double screenY) {
        ContextMenu menu = new ContextMenu();
        boolean security = item.group().security();
        if (security) {
            String gap = chartGap(item);
            MenuItem chart = gap.isEmpty() ? new MenuItem("Im neuen Chart zeigen", Icons.of(Icons.CANDLES, Ui.ICON_SIZE)) : greyed("Im neuen Chart zeigen", gap);
            if (gap.isEmpty()) chart.setOnAction(event -> openChart(item));
            menu.getItems().add(chart);
        }
        Menu remind = new Menu("Erinnere mich", Icons.of(Icons.BELL, Ui.ICON_SIZE));
        remind.getItems().addAll(reminders(item));
        menu.getItems().add(remind);
        MenuItem save = new MenuItem("Als Kalenderdatei speichern …", Icons.of(Icons.CALENDAR, Ui.ICON_SIZE));
        save.setOnAction(event -> export(List.of(item), item.title(), owner.getScene().getWindow()));
        menu.getItems().add(save);
        if (security) {
            // Trading, watchlists and the advisors need the security itself, which may still have to be looked up.
            Optional<Instrument> known = known(item);
            known.ifPresent(instrument -> InstrumentActions.attach(desk.context().research(), menu,
                    () -> Optional.of(new InstrumentActions.Target(instrument, null, null, PanelKind.EVENT_CALENDAR, owner))));
            if (known.isEmpty() && chartGap(item).isEmpty()) {
                find(item, found -> {
                    if (found.isPresent() && menu.isShowing()) {
                        menu.hide();
                        menu(item, owner, screenX, screenY);
                    }
                });
            }
        }
        menu.setAutoHide(true);
        menu.show(owner, screenX, screenY);
    }

    // --- Reminders -----------------------------------------------------------------------------

    private Optional<AlertDesk> alerts() {
        return desk.context().research().find(AlertDesk.class);
    }

    private static String key(CalendarItem item) {
        return "event:" + item.key();
    }

    boolean reminded(CalendarItem item) {
        return alerts().flatMap(alerts -> alerts.find(key(item))).filter(Alert::on).isPresent();
    }

    /** Why there is no reminder for this date; empty when there can be one. */
    String reminderGap(CalendarItem item) {
        if (alerts().isEmpty()) return REMINDERS_MISSING;
        if (CalendarText.guessed(item)) return "Der Tag ist nur geschätzt. Erinnern lassen kannst du dich, sobald die Firma ihn ankündigt.";
        return end(item).isBefore(desk.calendar().clock().instant()) ? "Der Termin ist vorbei." : "";
    }

    /** The choices for the menu of the bell: three moments, those gone by greyed out, and the way back. */
    List<MenuItem> reminders(CalendarItem item) {
        String gap = reminderGap(item);
        if (!gap.isEmpty()) return List.of(greyed("Nicht möglich", gap));
        Instant now = desk.calendar().clock().instant();
        List<MenuItem> items = new ArrayList<>();
        for (ReminderTime time : ReminderTime.values()) {
            Optional<Instant> moment = time.at(item);
            if (moment.isEmpty()) continue;
            String text = time.label() + ": " + time.when(item, desk.today());
            if (!moment.get().isAfter(now)) {
                items.add(greyed(text, "Dieser Zeitpunkt ist schon vorbei."));
                continue;
            }
            MenuItem entry = new MenuItem(text);
            entry.setOnAction(event -> remind(item, time, moment.get()));
            items.add(entry);
        }
        if (reminded(item)) {
            MenuItem forget = new MenuItem("Nicht mehr erinnern");
            forget.setOnAction(event -> alerts().ifPresent(alerts -> alerts.remove(key(item))));
            items.add(new SeparatorMenuItem());
            items.add(forget);
        }
        return items;
    }

    private void remind(CalendarItem item, ReminderTime time, Instant when) {
        AlertRequest request = AlertRequest.at(when).title(time.title(item)).note(note(item)).by("Ereigniskalender").key(key(item)).until(end(item));
        Instrument own = item.mine() ? item.own().instrument() : null;
        AlertRequest about = own == null ? request : request.about(own, null);
        alerts().ifPresent(alerts -> alerts.add(about));
        tell.accept("Erinnerung gestellt: " + time.when(item, desk.today()) + ".");
    }

    private String note(CalendarItem item) {
        String usual = desk.history().known(item.entry().subject()).map(EarningsRecord::shortText).orElse("");
        String own = !item.mine() ? "" : item.own().relation() == OwnValue.Relation.WATCHED ? "" : item.title() + " ist " + item.own().text() + ".";
        String move = usual.isEmpty() ? "" : "Kursbewegung nach Zahlen: " + usual + ".";
        return (own + " " + move).strip();
    }

    private static Instant end(CalendarItem item) {
        LocalTime time = item.moment().exact() ? item.moment().time() : item.moment().until() != null ? item.moment().until() : LocalTime.of(23, 59);
        return ZonedDateTime.of(item.day(), time, GermanMoment.ZONE).toInstant();
    }

    /** Called when reminders came or went; null while there are none in the program. */
    Subscription onReminders(Runnable listener) {
        return alerts().map(alerts -> alerts.onChange(listener)).orElse(null);
    }

    /** An entry that cannot be chosen and says why when the mouse rests on it. */
    static MenuItem greyed(String text, String reason) {
        Label label = new Label(text);
        label.getStyleClass().add("faint");
        label.setTooltip(new Tooltip(reason));
        CustomMenuItem item = new CustomMenuItem(label, false);
        item.getStyleClass().add("greyed-entry");
        return item;
    }

    // --- Calendar file -------------------------------------------------------------------------

    /** Saves dates for Outlook, Google or the phone. */
    void export(Collection<CalendarItem> items, String name, Window owner) {
        if (items.isEmpty()) {
            tell.accept("Es gibt hier keinen Termin zum Speichern.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(items.size() == 1 ? "Termin für den Kalender speichern" : items.size() + " Termine für den Kalender speichern");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Kalenderdatei (Outlook, Google, Handy)", "*.ics"));
        chooser.setInitialFileName(name.replaceAll("[^\\p{L}\\p{Nd} ._-]+", " ").strip() + ".ics");
        if (lastFolder != null && lastFolder.isDirectory()) chooser.setInitialDirectory(lastFolder);
        File file = chooser.showSaveDialog(owner);
        if (file == null) return;
        lastFolder = file.getParentFile();
        try {
            Files.writeString(file.toPath(), file(items), StandardCharsets.UTF_8);
            tell.accept((items.size() == 1 ? "Der Termin liegt" : items.size() + " Termine liegen") + " jetzt in „" + file.getName() + "“.");
        } catch (IOException failure) {
            tell.accept("Die Datei ließ sich dort nicht speichern. Bitte einen anderen Ordner wählen.");
        }
    }

    String file(Collection<CalendarItem> items) {
        return CalendarFile.of(items, desk.calendar().clock().instant(),
                item -> item.group() == CalendarItem.Group.REPORT ? desk.history().known(item.entry().subject()).map(EarningsRecord::sentence).orElse("") : "");
    }
}
