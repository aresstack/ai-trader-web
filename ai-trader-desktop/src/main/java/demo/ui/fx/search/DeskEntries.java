package demo.ui.fx.search;

import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.shortcut.ShortcutAction;
import com.aresstack.aitrader.application.workspace.PanelAbout;
import com.aresstack.aitrader.application.workspace.PanelGroup;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WindowPlaces.Arrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import demo.ui.fx.Theme;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.ConnectionController.State;
import demo.ui.fx.shortcut.FxShortcuts;
import demo.ui.fx.workspace.FxPerspectives;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * What the desk itself offers to the search in the title bar: its windows, the perspectives and the commands. A new
 * window is found by what {@link PanelAbout} says about it, a new command by its line in {@link DeskShortcuts}.
 */
public final class DeskEntries {
    /** Other words for commands; the name in the settings is found anyway. */
    private static final Map<String, List<String>> WORDS = Map.of(
            DeskShortcuts.SETTINGS, List.of("Einstellungen", "Optionen", "Konfiguration"),
            DeskShortcuts.HELP, List.of("Hilfe", "Anleitung", "Handbuch"),
            DeskShortcuts.REPORT, List.of("Fehler melden", "Problem", "Bericht", "Protokoll", "Bildschirmfoto", "Log", "Support", "Absturz"),
            DeskShortcuts.UNDO, List.of("Rückgängig", "Wiederherstellen", "Zurückholen", "Geschlossenes Fenster wieder öffnen"),
            DeskShortcuts.WINDOWS_RESET, List.of("Anordnung zurücksetzen", "Layout zurücksetzen", "Fenster zurücksetzen"),
            DeskShortcuts.WINDOW_MAXIMIZE, List.of("Vollbild", "Maximieren"),
            DeskShortcuts.TAB_APART, List.of("Reiter herauslösen", "Reiter herausziehen", "Reiter nebeneinander", "Reiter wieder andocken"),
            DeskShortcuts.PERSPECTIVE_NEW, List.of("Neuer Arbeitsbereich", "Neuer Reiter"),
            DeskShortcuts.arrange(Arrangement.COLUMNS), List.of("Kacheln", "Fenster aufräumen"),
            DeskShortcuts.arrange(Arrangement.GRID), List.of("Kacheln", "Gitter", "Fenster aufräumen"));

    private final FxPerspectives perspectives;
    private final FxShortcuts shortcuts;
    private final Predicate<PanelKind> offered;
    private final ConnectionController connection;

    private DeskEntries(FxPerspectives perspectives, FxShortcuts shortcuts, Predicate<PanelKind> offered, ConnectionController connection) {
        this.perspectives = perspectives;
        this.shortcuts = shortcuts;
        this.offered = offered;
        this.connection = connection;
    }

    /** @param offered whether the program has a window of this kind to open */
    public static void register(ProgramSearch search, FxPerspectives perspectives, FxShortcuts shortcuts,
                                Predicate<PanelKind> offered, ConnectionController connection) {
        DeskEntries desk = new DeskEntries(perspectives, shortcuts, offered, connection);
        search.register("windows", 100, desk::windows);
        search.register("perspectives", 200, desk::perspectives);
        search.register("commands", 300, desk::commands);
    }

    /** As in the menu: the window that is open comes to the front, without one it opens. */
    private List<ProgramEntry> windows() {
        List<ProgramEntry> entries = new ArrayList<>();
        for (PanelGroup group : PanelGroup.values()) {
            for (PanelKind kind : group.kinds()) {
                if (!offered.test(kind)) continue;
                PanelAbout about = PanelAbout.of(kind);
                entries.add(new ProgramEntry("Fenster", kind.label(), about.sentence(), about.words(),
                        () -> perspectives.execute(WorkspaceCommand.OpenPanel.named(kind))));
            }
        }
        return entries;
    }

    /** The open ones, and those of the program that are not open right now. */
    private List<ProgramEntry> perspectives() {
        List<ProgramEntry> entries = new ArrayList<>();
        for (FxPerspectives.Tab tab : perspectives.tabs()) {
            entries.add(new ProgramEntry("Perspektive", tab.name(), "Wechselt zu dieser Perspektive.", List.of("Arbeitsbereich " + tab.name()),
                    () -> perspectives.execute(new WorkspaceCommand.ActivatePerspective(tab.id()))));
        }
        for (WorkspaceConfiguration template : PerspectiveTemplates.all()) {
            boolean open = perspectives.tabs().stream().anyMatch(tab -> tab.id().equals(template.id()) || tab.name().equals(template.name()));
            if (open) continue;
            entries.add(new ProgramEntry("Perspektive", template.name(), "Legt diese Perspektive an.", List.of("Arbeitsbereich " + template.name()),
                    () -> perspectives.execute(new WorkspaceCommand.CreatePerspective(template.name(), template.id()))));
        }
        return entries;
    }

    private List<ProgramEntry> commands() {
        List<ProgramEntry> entries = new ArrayList<>();
        for (ShortcutAction action : shortcuts.shortcuts().actions()) {
            if (!shortcuts.handles(action.id()) || listedOtherwise(action.id())) continue;
            entries.add(new ProgramEntry("Befehl", action.label(), shortcuts.display(action.id()).get(),
                    WORDS.getOrDefault(action.id(), List.of()), () -> shortcuts.run(action.id())));
        }
        if (connection.state() == State.DISCONNECTED) {
            entries.add(new ProgramEntry("Befehl", "Bei comdirect anmelden", "Holt Kurse, Depot und Orders.",
                    List.of("Anmelden", "Einloggen", "Login", "Verbinden", "Verbindung herstellen"), connection::connect));
        } else if (connection.state() == State.CONNECTED || connection.state() == State.RECONNECTING) {
            entries.add(new ProgramEntry("Befehl", "Verbindung trennen", "Meldet dich bei comdirect ab.",
                    List.of("Abmelden", "Ausloggen", "Logout"), connection::disconnect));
        }
        for (Theme theme : Theme.values()) {
            if (theme == Theme.current()) continue;
            entries.add(new ProgramEntry("Befehl", "Darstellung " + theme.label(), "Wechselt die Farben des ganzen Programms.",
                    List.of(theme.label(), theme.dark() ? "Dunkel" : "Hell", theme.dark() ? "Nachtmodus" : "Heller Modus", "Farben", "Thema"),
                    () -> theme.select(null)));
        }
        return entries;
    }

    /** Windows and perspectives are found by their own names, and who searches needs no command for searching. */
    private static boolean listedOtherwise(String actionId) {
        if (actionId.startsWith(DeskShortcuts.VIEW_PREFIX) || actionId.equals(DeskShortcuts.SEARCH)
                || actionId.equals(DeskShortcuts.SEARCH_ALTERNATIVE)) return true;
        for (int number = 1; number <= DeskShortcuts.PERSPECTIVE_SLOTS; number++) {
            if (actionId.equals(DeskShortcuts.perspective(number))) return true;
        }
        return false;
    }
}
