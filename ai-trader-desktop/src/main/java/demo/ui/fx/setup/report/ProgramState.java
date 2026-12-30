package demo.ui.fx.setup.report;

import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceStatus;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.Theme;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.ProgramVersion;
import demo.ui.fx.setup.StateWords;
import demo.ui.fx.setup.access.AccessState;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.theme.ProgramSize;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * What one asks first when something does not work: which version runs on what, how it is drawn, which windows are open
 * and what it is connected to. In the words the user sees in the program, one thing to a line.
 */
final class ProgramState {
    private final List<String> lines = new ArrayList<>();

    private ProgramState() {
    }

    /** The program and the computer. Reads files, so on any thread but that of the windows. */
    static List<String> program(boolean demo) {
        ProgramState state = new ProgramState();
        state.heading("Programm");
        state.line("Fassung", ProgramVersion.text() + (demo ? ", Demo-Modus" : ""));
        state.line("Gestartet", when(Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime())));
        state.line("Betriebssystem", property("os.name") + " " + property("os.version") + " (" + property("os.arch") + ")");
        state.line("Java", version(Runtime.version()) + ", von " + property("java.vendor"));
        state.line("JavaFX", javaFx());
        Runtime machine = Runtime.getRuntime();
        state.line("Rechner", machine.availableProcessors() + " Prozessoren, Speicher des Programms " + StateWords.size(machine.totalMemory() - machine.freeMemory())
                + " von höchstens " + StateWords.size(machine.maxMemory()));
        return state.lines;
    }

    /** The fourth number stands apart: "21.0.13.1" could be the address of a computer and would be taken out. */
    static String version(Runtime.Version version) {
        String text = version.feature() + "." + version.interim() + "." + version.update();
        return version.patch() == 0 ? text : text + ", Ausgabe " + version.patch();
    }

    private static String javaFx() {
        String version = property("javafx.runtime.version");
        try {
            return version(Runtime.Version.parse(version));
        } catch (IllegalArgumentException other) {
            return version;
        }
    }

    /** What is on the screen and what the program is connected to. On the JavaFX thread. */
    static List<String> desk(Stage main, FxPerspectives perspectives, ConnectionController connection, DataSources sources, List<WindowPicture> pictures) {
        ProgramState state = new ProgramState();
        state.heading("Anzeige");
        state.line("Grafikkarte", Platform.isSupported(ConditionalFeature.SCENE3D) ? "wird benutzt" : "wird nicht benutzt, der Prozessor zeichnet");
        state.line("Darstellung", Theme.current().label() + ", Größe " + ProgramSize.running() + " %, Zeilenabstand " + ThemeManager.get().rows().label());
        int number = 1;
        for (Screen screen : Screen.getScreens()) {
            double scale = screen.getOutputScaleX();
            state.line("Bildschirm " + number++, Math.round(screen.getBounds().getWidth() * scale) + " × " + Math.round(screen.getBounds().getHeight() * scale)
                    + ", vergrößert auf " + Math.round(scale * 100) + " %" + (screen.equals(Screen.getPrimary()) ? ", Hauptbildschirm" : ""));
        }
        state.heading("Fenster");
        state.line("Hauptfenster", Math.round(main.getWidth()) + " × " + Math.round(main.getHeight()) + " Punkte, links oben bei " + Math.round(main.getX()) + ", " + Math.round(main.getY()));
        state.windows(perspectives);
        for (int i = 0; i < pictures.size(); i++) state.line(ReportFile.picture(i + 1), pictures.get(i).title());
        state.heading("Verbindung");
        state.connection(connection);
        Accesses.running().ifPresent(accesses -> {
            state.heading("Zugänge");
            for (Accesses.Group group : accesses.groups()) {
                group.accesses().stream().filter(access -> access.offered()).forEach(access -> {
                    AccessState now = access.state();
                    state.line(access.offer().name(), now.reason().isEmpty() ? now.text() : now.text() + ": " + now.reason());
                });
            }
        });
        if (sources != null) {
            state.heading("Datenquellen");
            sources.all().forEach(source -> state.line(source.source().name(), source.source().id().equals(SourceCatalog.SUBSCRIPTIONS.id()) ? subscriptions(source) : source.text()));
        }
        return state.lines;
    }

    /** Each of them bears the name of what the user wants to read about. */
    private static String subscriptions(SourceStatus status) {
        String text = status.text();
        int number = 1;
        for (SourceStatus.Part part : status.parts()) text = text.replace(part.name(), "Abo " + number++);
        return text;
    }

    private void windows(FxPerspectives perspectives) {
        if (perspectives == null) return;
        WorkspaceState desk = perspectives.active().state();
        // A name the user has thought of says more about the user than about the program.
        boolean own = PerspectiveTemplates.all().stream().noneMatch(template -> template.name().equals(desk.name()));
        line("Perspektive", (own ? "eine eigene" : desk.name()) + ", " + StateWords.amount(perspectives.tabs().size(), "offen", "offen"));
        List<String> middle = new ArrayList<>(), side = new ArrayList<>();
        for (PanelState panel : desk.panels()) {
            boolean center = desk.inCenter(panel.panelId());
            String how = center ? panel.undocked() ? " (eigenes Fenster)" : panel.minimized() ? " (minimiert)" : panel.maximized() ? " (groß)" : ""
                    : desk.tools().isOpen(panel.panelId()) ? "" : " (zu)";
            (center ? middle : side).add(panel.kind().label() + how);
        }
        if (!middle.isEmpty()) line("In der Mitte", String.join(", ", middle));
        if (!side.isEmpty()) line("Am Rand", String.join(", ", side));
    }

    private void connection(ConnectionController connection) {
        if (connection == null) return;
        String now = switch (connection.state()) {
            case CONNECTED -> "verbunden seit " + when(connection.connectedSinceProperty().get());
            case CONNECTING -> "wird aufgebaut";
            case RECONNECTING -> "abgerissen, wird wieder aufgebaut";
            case DISCONNECTING -> "wird getrennt";
            case DISCONNECTED -> connection.disconnectedAtProperty().get() == null ? "nicht angemeldet"
                    : "getrennt seit " + when(connection.disconnectedAtProperty().get()) + ": " + connection.lastReasonProperty().get().text();
        };
        line("comdirect", now);
        int broken = connection.interruptionsProperty().get();
        if (broken > 0) line("Unterbrechungen", broken + " seit der Anmeldung");
    }

    private static String when(Instant time) {
        return time == null ? "unbekannt" : StateWords.when(time, Instant.now(), ZoneId.systemDefault());
    }

    private static String property(String name) {
        return System.getProperty(name, "unbekannt");
    }

    private void heading(String text) {
        if (!lines.isEmpty()) lines.add("");
        lines.add(text);
    }

    private void line(String what, String text) {
        lines.add("  " + what + ": " + text);
    }
}
