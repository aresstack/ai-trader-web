package demo.ui.fx.present;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import javafx.geometry.Bounds;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The tools an advisor presents with: open a window, read what it shows, set what chooses its content, and
 * frame the thing it is talking about. They work in every window, because they go through what a window is
 * built of ({@link PanelReader}); a window adds only what it paints itself ({@link Presentable}).
 *
 * <p>The only buttons pressed here are the ones a window handed over as harmless ({@link AdvisorMay}), and the
 * order window can be opened and read but neither filled in nor pressed, so no tool of this class can place,
 * change or cancel an order.</p>
 */
public final class ViewTools {
    private static final int DEFAULT_ROWS = 40;
    /** The name under which the main window itself is read and pointed at: menu, search, perspectives, side bars. */
    static final String PROGRAM = "programm";
    /** Windows an advisor shows and reads but does not operate. */
    private static final java.util.Set<PanelKind> SHOWN_ONLY = java.util.Set.of(PanelKind.ORDER, PanelKind.ASSISTANT);
    /** So long a button is framed before it is pressed, in milliseconds. */
    private static final long PRESS_AFTER = 500;

    private final FxPerspectives perspectives;
    private final PerspectiveHost host;
    private final MarketOverview overview;

    private ViewTools(FxPerspectives perspectives, PerspectiveHost host, MarketOverview overview) {
        this.perspectives = perspectives;
        this.host = host;
        this.overview = overview;
    }

    /** Whether an advisor may set controls or select rows in windows of this kind. */
    public static boolean operable(PanelKind kind) {
        return !SHOWN_ONLY.contains(kind);
    }

    public static void register(DeskToolbox toolbox, FxPerspectives perspectives, PerspectiveHost host, MarketOverview overview) {
        ViewTools tools = new ViewTools(perspectives, host, overview);
        DeskTool.Parameter panel = new DeskTool.Parameter("panel", "Id of the window as view_list and view_open give it, "
                + "e.g. chart-3; the kind (e.g. news) is enough while only one window of that kind is open.",
                DeskTool.Kind.TEXT, true);
        toolbox.register(DeskTool.of("view_list",
                        "The windows of the active perspective (id, kind, title, instrument, whether on screen), the "
                                + "kinds of window that can be opened, and the perspectives. Start here when you want to "
                                + "show the user something.",
                        arguments -> DeskToolResult.text(tools.list())))
                .register(new DeskTool("view_open",
                        "Open a window or bring it to the front, e.g. kind chart with an instrument to show its chart. "
                                + "Returns the window's id. A chart needs an instrument. With the name of a perspective "
                                + "it switches to that perspective.",
                        List.of(new DeskTool.Parameter("kind", "Kind of window as view_list names it, e.g. chart, news, "
                                        + "indices, sectors; or the name of a perspective.",
                                        DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("instrument", "Name, WKN or ISIN of the security the window shall "
                                        + "show. Only for kinds that show one security.", DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.open(text(arguments, "kind"), text(arguments, "instrument")))))
                .register(new DeskTool("view_window",
                        "Arrange a window for the user: close it, maximise it, restore its size, or minimise it. Close "
                                + "only what you opened yourself or what the user asked you to close.",
                        List.of(panel,
                                new DeskTool.Parameter("action", "schließen, maximieren, wiederherstellen or minimieren.",
                                        DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(tools.arrange(text(arguments, "panel"), text(arguments, "action")))))
                .register(new DeskTool("view_read",
                        "What a window shows right now: its settings with their choices, its buttons and menus, its "
                                + "tables row by row, and what it paints, e.g. the patterns recognised in a chart with "
                                + "their ids. Read before you talk about a window, so you say what the user sees. "
                                + "The panel programm is the main window itself: menu, search, side bars, status bar.",
                        List.of(panel,
                                new DeskTool.Parameter("rows", "Most rows per table. Default " + DEFAULT_ROWS + ".", DeskTool.Kind.NUMBER, false),
                                new DeskTool.Parameter("from", "First row to list, counted from 1. Default 1.", DeskTool.Kind.NUMBER, false),
                                new DeskTool.Parameter("containing", "Only rows and painted items that contain these words; "
                                        + "for painted items also an id. Searches everything, also what a long list leaves out, "
                                        + "e.g. Doji or 21:37 for the patterns of a chart.", DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.read(text(arguments, "panel"), number(arguments, "rows", DEFAULT_ROWS),
                                number(arguments, "from", 1), text(arguments, "containing")))))
                .register(new DeskTool("view_set",
                        "Set one of a window's settings as the user would: choose in a drop-down, type into a filter "
                                + "field, flip a switch, change the tab. The names and choices are in view_read; leer empties a "
                                + "field, numbers are written as in German (0,5). The user's window really changes, so say what "
                                + "you are doing.",
                        List.of(panel,
                                new DeskTool.Parameter("setting", "Name of the setting as view_read lists it.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("value", "The choice, the text, or an / aus for a switch.", DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(tools.set(text(arguments, "panel"), text(arguments, "setting"), text(arguments, "value")))))
                .register(new DeskTool("view_press",
                        "Press one of the buttons view_read lists as yours to press, e.g. Suchen after you set the "
                                + "criteria; it is framed and pressed before the user's eyes. Every other button only the "
                                + "user presses: point at it with view_point.",
                        List.of(panel,
                                new DeskTool.Parameter("button", "Name of the button as view_read lists it.", DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(tools.press(text(arguments, "panel"), text(arguments, "button")))))
                .register(new DeskTool("view_point",
                        "Point at something in a window, as in a presentation: the window comes to the front and a "
                                + "frame is drawn around the thing, which is scrolled into view. The target is the id of a "
                                + "painted item (e.g. a chart pattern from view_read; the chart then draws its lines), the "
                                + "number of a table row, words a row contains, or the name of a setting, button, tab or "
                                + "column. Zeile 2 > Kurs is one cell. A menu is opened with the entry marked: Optionen > "
                                + "Anheften, or Zeile 2 > Rechtsklick > entry for the menu of a row. The answer also says what the program "
                                + "explains about the thing. The frame goes when you point at something else or the user "
                                + "clicks. One thing at a time: point, explain it in a sentence or two, then the next.",
                        List.of(panel,
                                new DeskTool.Parameter("target", "Item id, row number, words of a row, name of a setting, button, "
                                        + "tab or column, or the way into a menu.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("table", "Name of the table when the window has several. Default: all.", DeskTool.Kind.TEXT, false),
                                new DeskTool.Parameter("select", "Also select the row, as a click on it would; other windows "
                                        + "that follow the selection change then. Default false.", DeskTool.Kind.FLAG, false)),
                        arguments -> DeskToolResult.text(tools.point(text(arguments, "panel"), text(arguments, "target"),
                                text(arguments, "table"), flag(arguments, "select")))))
                .register(DeskTool.of("view_point_end", "Take the frame of view_point away, e.g. when the explanation is over.",
                        arguments -> onFx(() -> {
                            Spotlight.get().clear();
                            return DeskToolResult.text("Die Hervorhebung ist weg.");
                        })));
        // Inside a chart an advisor also draws, switches indicators and lets patterns glow.
        ChartTools.register(toolbox, tools);
    }

    // ── The tools ──────────────────────────────────────────────

    private String list() throws Exception {
        return onFx(() -> {
            WorkspaceState state = perspectives.active().state();
            StringBuilder text = new StringBuilder("Perspektiven: ").append(String.join(", ", perspectives.tabs().stream()
                    .map(tab -> tab.name() + (tab.id().equals(perspectives.activeId()) ? " (aktiv)" : "")).toList())).append('\n');
            text.append("Offene Fenster in „").append(state.name()).append("“:\n");
            if (state.panels().isEmpty()) text.append("  keine\n");
            for (PanelState panel : state.panels()) {
                text.append("  ").append(panel.panelId()).append(" · ").append(panel.kind().id()).append(" · ").append(panel.kind().label());
                state.selectionOf(panel.panelId()).ifPresent(selection -> text.append(" · ").append(selection.instrument().name()));
                text.append(onScreen(state, panel) ? " · zu sehen" : " · nicht zu sehen");
                if (!operable(panel.kind())) text.append(" · nur zeigen");
                text.append('\n');
            }
            text.append("Zu öffnen mit view_open (kind · Name):\n");
            for (PanelKind kind : PanelKind.values()) {
                if (!kind.inMenu() || !host.offers(kind)) continue;
                text.append("  ").append(kind.id()).append(" · ").append(kind.label());
                if (kind.instrumentBound()) text.append(" · zeigt ein Wertpapier");
                text.append('\n');
            }
            text.append("Am Rahmen jedes Fensters stehen Verknüpfung, Optionen (ein Menü), Aktualisieren, Minimieren, Maximieren, "
                    + "Abdocken und Schließen, bei Seitenfenstern Optionen, Als Fenster in die Mitte und Ausblenden; view_point zeigt auch darauf.\n");
            text.append("Das Hauptfenster selbst (Menü, Suche, Perspektiven, Seitenleisten, Statusleiste) heißt für view_read und view_point ")
                    .append(PROGRAM).append('.');
            return text.toString();
        });
    }

    private String open(String kindText, String instrumentText) throws Exception {
        Optional<PanelKind> known = kind(kindText).filter(host::offers);
        if (known.isEmpty()) {
            Optional<FxPerspectives.Tab> tab = onFx(() -> perspectives.tabs().stream()
                    .filter(candidate -> candidate.name().equalsIgnoreCase(kindText.strip())).findFirst());
            if (tab.isPresent()) return perspective(tab.get());
        }
        PanelKind kind = known.orElseThrow(() -> new IllegalArgumentException("Kein Fenster und keine Perspektive heißt „" + kindText
                + "“. view_list nennt, was es gibt."));
        Instrument instrument = null;
        if (!instrumentText.isBlank() && kind.instrumentBound()) {
            List<Instrument> found = overview.findInstruments(instrumentText).instruments();
            instrument = SelectionDefaults.instrument(found, instrumentText).orElseThrow(() ->
                    new IllegalArgumentException("Zu „" + instrumentText + "“ finde ich kein Wertpapier."));
        }
        Instrument wanted = instrument;
        // A window that already shows this security is brought to the front; nobody wants the same chart twice.
        Optional<PanelState> shows = onFx(() -> {
            WorkspaceState state = perspectives.active().state();
            if (wanted == null) return Optional.<PanelState>empty();
            return state.panels().stream().filter(panel -> panel.kind() == kind && state.selectionOf(panel.panelId())
                    .map(selection -> selection.instrument().id().equals(wanted.id())).orElse(false)).findFirst();
        });
        String id;
        if (shows.isPresent()) {
            id = shows.get().panelId();
        } else if (wanted != null && kind.multiInstance()) {
            id = done(perspectives.execute(WorkspaceCommand.OpenInstrumentPanel.of(kind, wanted, null))).reference();
        } else {
            id = done(perspectives.execute(WorkspaceCommand.OpenPanel.of(kind))).reference();
            if (wanted != null && id != null) done(perspectives.execute(WorkspaceCommand.AssignInstrument.of(id, wanted, null)));
        }
        if (id == null) throw new IllegalStateException("Das Fenster ließ sich nicht öffnen.");
        toFront(id);
        settle(id);
        String shown = id;
        return onFx(() -> {
            WorkspaceState state = perspectives.active().state();
            String name = state.selectionOf(shown).map(selection -> " mit " + selection.instrument().name()).orElse("");
            return "Fenster " + shown + " (" + kind.label() + ")" + name + " ist zu sehen."
                    + (!instrumentText.isBlank() && !kind.instrumentBound() ? " Dieses Fenster zeigt kein einzelnes Wertpapier." : "");
        });
    }

    private String perspective(FxPerspectives.Tab tab) throws Exception {
        done(perspectives.execute(new WorkspaceCommand.ActivatePerspective(tab.id())));
        return onFx(() -> "Die Perspektive „" + tab.name() + "“ ist zu sehen, mit den Fenstern: "
                + String.join(", ", perspectives.workspace(tab.id()).state().panels().stream()
                .map(panel -> panel.panelId() + " (" + panel.kind().label() + ")").toList()) + ".");
    }

    private String arrange(String panelText, String action) throws Exception {
        String id = panelId(panelText);
        String wanted = action.strip().toLowerCase(Locale.ROOT);
        String name = onFx(() -> perspectives.active().state().panel(id).orElseThrow().kind().label());
        boolean center = onFx(() -> perspectives.active().state().inCenter(id));
        if (wanted.startsWith("schlie") || wanted.equals("close")) {
            done(perspectives.execute(new WorkspaceCommand.ClosePanel(id)));
            return "Das Fenster „" + name + "“ ist geschlossen.";
        }
        boolean minimise = wanted.startsWith("minim");
        boolean maximise = wanted.startsWith("maxim");
        if (!minimise && !maximise && !wanted.startsWith("wieder") && !wanted.equals("restore")) {
            throw new IllegalArgumentException("„" + action + "“ kenne ich nicht. Es gibt: schließen, maximieren, wiederherstellen, minimieren.");
        }
        if (!center) {
            if (maximise) throw new IllegalArgumentException("„" + name + "“ steht in einer Seitenleiste und lässt sich dort nicht maximieren.");
            done(perspectives.execute(new WorkspaceCommand.ShowTool(id, !minimise)));
            return "Das Seitenfenster „" + name + "“ ist " + (minimise ? "ausgeblendet." : "zu sehen.");
        }
        if (minimise) {
            done(perspectives.execute(new WorkspaceCommand.MinimizePanel(id, true)));
            return "Das Fenster „" + name + "“ liegt jetzt unten in der Statusleiste.";
        }
        toFront(id);
        done(perspectives.execute(new WorkspaceCommand.MaximizePanel(id, maximise)));
        return "Das Fenster „" + name + "“ " + (maximise ? "füllt jetzt die Mitte." : "hat wieder seine alte Größe.");
    }

    private String read(String panelText, int most, int from, String containing) throws Exception {
        if (program(panelText)) return "Das Hauptfenster von AiTrader\n" + onFx(() -> lookAtProgram().describe(most, from, containing)).stripTrailing();
        String id = panelId(panelText);
        settle(id);
        return onFx(() -> {
            WorkspaceState state = perspectives.active().state();
            PanelState panelState = state.panel(id).orElseThrow();
            WorkspacePanel panel = panel(id);
            StringBuilder text = new StringBuilder("Fenster ").append(id).append(" · ").append(panelState.kind().label());
            String title = panel.title().getValue();
            if (title != null && !title.isBlank() && !title.equals(panelState.kind().label())) text.append(" · „").append(title).append('“');
            state.selectionOf(id).ifPresent(selection -> text.append(" · ").append(selection.instrument().name()));
            if (!onScreen(state, panelState)) text.append(" · gerade nicht zu sehen (view_open oder view_point holt es nach vorn)");
            return text.append('\n').append(look(id).describe(most, from, containing)).toString().stripTrailing();
        });
    }

    private String set(String panelText, String settingName, String value) throws Exception {
        if (program(panelText)) return onFx(() -> lookAtProgram().set(settingName, value));
        String id = panelId(panelText);
        return onFx(() -> {
            requireOperable(id);
            return look(id).set(settingName, value);
        });
    }

    /** Frames a button the window handed over and presses it, so the user sees what is being done. */
    private String press(String panelText, String button) throws Exception {
        if (program(panelText)) throw new IllegalArgumentException("Im Hauptfenster drückt nur der Nutzer selbst; zeig ihm den Knopf mit view_point.");
        String id = panelId(panelText);
        onFx(() -> {
            requireOperable(id);
            return null;
        });
        toFront(id);
        String name = onFx(() -> {
            // The frame's own "Aktualisieren" is there in every window and only fetches anew.
            Optional<Press> own = look(id).reader().press(button);
            if (own.isEmpty() && button.strip().equalsIgnoreCase("Aktualisieren")) {
                panel(id).refresh();
                return "Aktualisieren";
            }
            Press press = own.orElseThrow(() -> new IllegalArgumentException("Einen Knopf „" + button + "“ gibt es in diesem Fenster nicht. "
                    + "Drücken darfst du: " + pressable(id) + "."));
            if (!press.allowed()) throw new IllegalArgumentException("„" + press.name() + "“ drückt nur der Nutzer selbst; zeig ihm den Knopf "
                    + "mit view_point. Drücken darfst du hier: " + pressable(id) + ".");
            Node node = press.node();
            Spotlight.get().show(node, node::getLayoutBounds, null);
            return press.name();
        });
        if (name.equals("Aktualisieren") && onFx(() -> look(id).reader().press(button).isEmpty())) {
            settle(id);
            return "Aktualisiert. view_read zeigt den neuen Stand.";
        }
        // Long enough to see what is about to be pressed.
        Thread.sleep(PRESS_AFTER);
        onFx(() -> {
            look(id).reader().press(button).orElseThrow(() -> new IllegalArgumentException("Der Knopf ist inzwischen weg.")).press();
            return null;
        });
        Thread.sleep(200);
        settle(id);
        return "„" + name + "“ ist gedrückt. view_read zeigt, was daraus geworden ist.";
    }

    private String pressable(String id) {
        List<String> names = look(id).reader().presses().stream().filter(Press::allowed).map(Press::name).toList();
        return names.isEmpty() ? "keinen außer Aktualisieren" : String.join(", ", names);
    }

    private void requireOperable(String id) {
        PanelState state = perspectives.active().state().panel(id).orElseThrow();
        if (operable(state.kind())) return;
        throw new IllegalArgumentException("Das Fenster „" + state.kind().label() + "“ zeigt ein Berater nur. "
                + "Ausfüllen oder bedienen kann er es nicht.");
    }

    /** Frames something; also what {@link StepShow} does step by step. */
    String point(String panelText, String target, String table, boolean select) throws Exception {
        if (target.isBlank()) throw new IllegalArgumentException("Worauf soll ich zeigen? target fehlt.");
        if (program(panelText)) return onFx(() -> lookAtProgram().point(target, table, select));
        String id = panelId(panelText);
        toFront(id);
        settle(id);
        // One frame for the window to lay out what just came to the front.
        Thread.sleep(150);
        String said = onFx(() -> look(id).point(target, table, select));
        bringIn(id);
        return said;
    }

    /**
     * A window in the middle may hang over the edge of the desk. What is pointed at must be seen, so the
     * window moves in by as much as it takes; its size stays.
     */
    private void bringIn(String id) throws Exception {
        // The mark just set is laid out first, e.g. a card that opened.
        Thread.sleep(120);
        PanelBounds moved = onFx(() -> {
            Node target = Spotlight.get().target();
            if (target == null) return null;
            target.getScene().getRoot().applyCss();
            target.getScene().getRoot().layout();
            Bounds wanted = Spotlight.get().wanted();
            PanelState state = perspectives.active().state().panel(id).orElse(null);
            if (wanted == null || state == null || state.maximized()) return null;
            Node window = null;
            Node desk = null;
            for (Node at = target; at != null; at = at.getParent()) {
                if (at instanceof demo.ui.fx.shell.PanelHost) {
                    desk = at;
                    break;
                }
                window = at;
            }
            if (desk == null || window == null) return null;
            Bounds box = desk.localToScene(desk.getLayoutBounds());
            double margin = 8;
            double dx = shift(wanted.getMinX(), wanted.getMaxX(), box.getMinX() + margin, box.getMaxX() - margin);
            double dy = shift(wanted.getMinY(), wanted.getMaxY(), box.getMinY() + margin, box.getMaxY() - margin);
            if (dx == 0 && dy == 0) return null;
            Bounds now = window.getBoundsInParent();
            PanelBounds from = state.bounds() != null ? state.bounds()
                    : new PanelBounds(now.getMinX(), now.getMinY(), now.getWidth(), now.getHeight());
            return new PanelBounds(from.x() + dx, from.y() + dy, from.width(), from.height());
        });
        if (moved != null) done(perspectives.execute(new WorkspaceCommand.MovePanel(id, moved)));
    }

    /** How far a span must move to lie inside the limits; its start wins where it is longer than they are. */
    private static double shift(double from, double to, double low, double high) {
        double by = 0;
        if (to > high) by = high - to;
        if (from + by < low) by = low - from;
        return Math.abs(by) < 1 ? 0 : by;
    }

    // ── Windows ────────────────────────────────────────────────

    private static Optional<PanelKind> kind(String text) {
        String wanted = text == null ? "" : text.strip();
        for (PanelKind kind : PanelKind.values()) {
            if (kind.id().equalsIgnoreCase(wanted) || kind.label().equalsIgnoreCase(wanted)) return Optional.of(kind);
        }
        return Optional.empty();
    }

    /** The id of the window meant: its id, or its kind while only one window of that kind is open. */
    String panelId(String text) throws Exception {
        return onFx(() -> {
            WorkspaceState state = perspectives.active().state();
            String wanted = text == null ? "" : text.strip();
            if (state.panel(wanted).isPresent()) return wanted;
            Optional<PanelKind> kind = kind(wanted);
            List<PanelState> ofKind = kind.isEmpty() ? List.of() : state.panels().stream().filter(panel -> panel.kind() == kind.get()).toList();
            if (ofKind.size() == 1) return ofKind.get(0).panelId();
            String open = String.join(", ", state.panels().stream().map(panel -> panel.panelId() + " (" + panel.kind().label() + ")").toList());
            if (ofKind.size() > 1) throw new IllegalArgumentException("Es sind mehrere Fenster „" + kind.get().label() + "“ offen. Nimm die Id: " + open + ".");
            throw new IllegalArgumentException("Kein offenes Fenster heißt „" + wanted + "“. Offen sind: " + (open.isEmpty() ? "keine" : open)
                    + ". view_open öffnet eines.");
        });
    }

    WorkspacePanel panel(String id) {
        var registry = host.active().registry();
        return registry.existing(id).orElseGet(() -> registry.panel(registry.state(id)));
    }

    /** What a window shows right now. On the JavaFX thread. */
    Look look(String id) {
        PanelState state = perspectives.active().state().panel(id).orElseThrow();
        WorkspacePanel panel = panel(id);
        List<Node> roots = new ArrayList<>();
        roots.add(panel.node());
        // Header controls are listed only where they stand in a window; asking for them must not build new ones into nothing.
        for (Node control : panel.headerControls()) {
            if (control.getScene() != null) roots.add(control);
        }
        for (Node control : panel.titleControls()) {
            if (control.getScene() != null) roots.add(control);
        }
        Node centre = panel.headerCentre();
        if (centre != null && centre.getScene() != null) roots.add(centre);
        Node bar = titleBar(panel.node());
        PanelReader frame = bar == null ? null : new PanelReader(List.of(bar), roots::contains);
        DockWidget window = host.active().panels().widget(id);
        List<MenuItem> menu = window == null ? panel.options() : window.getOptionsMenu().getItems();
        return new Look(state.kind().label(), operable(state.kind()), new PanelReader(roots), frame, panel.presentable(), menu);
    }

    /** The bar with title and buttons of the window around a panel, or null while the panel is not on screen. */
    private static Node titleBar(Node content) {
        for (Node at = content.getParent(); at != null; at = at.getParent()) {
            if (at instanceof DockWidget) return at.lookup(".panel-header");
            if (at.getStyleClass().contains("tool-window")) return at.lookup(".tool-header");
        }
        return null;
    }

    /** The main window without the windows in it: title bar with menu and search, side bars, status bar. */
    Look lookAtProgram() {
        Node root = host.getScene() == null ? host : host.getScene().getRoot();
        PanelReader reader = new PanelReader(List.of(root), node -> node instanceof DockWidget || node.getStyleClass().contains("tool-window")
                || AdvisorMark.is(node));
        Look look = new Look("Hauptfenster", true, reader, null, null, List.of());
        String active = perspectives.tabs().stream().filter(tab -> tab.id().equals(perspectives.activeId())).map(FxPerspectives.Tab::name)
                .findFirst().orElse("");
        look.offer(new Presentable.Choice("Perspektive", active, perspectives.tabs().stream().map(FxPerspectives.Tab::name).toList(),
                name -> perspectives.tabs().stream().filter(tab -> tab.name().equals(name)).findFirst()
                        .ifPresent(tab -> perspectives.execute(new WorkspaceCommand.ActivatePerspective(tab.id()))), active));
        return look;
    }

    static boolean program(String panelText) {
        String wanted = panelText == null ? "" : panelText.strip().toLowerCase(Locale.ROOT);
        return wanted.equals(PROGRAM) || wanted.equals("program") || wanted.equals("main") || wanted.equals("hauptfenster") || wanted.equals("aitrader");
    }

    private static boolean onScreen(WorkspaceState state, PanelState panel) {
        return state.inCenter(panel.panelId()) ? !panel.minimized() : state.tools().isOpen(panel.panelId());
    }

    void toFront(String id) throws Exception {
        WorkspaceState state = onFx(() -> perspectives.active().state());
        PanelState panel = state.panel(id).orElseThrow();
        if (state.inCenter(id)) {
            if (panel.minimized()) done(perspectives.execute(new WorkspaceCommand.MinimizePanel(id, false)));
            done(perspectives.execute(new WorkspaceCommand.FocusPanel(id)));
        } else if (!state.tools().isOpen(id)) {
            done(perspectives.execute(new WorkspaceCommand.ShowTool(id, true)));
        }
    }

    /** Waits a moment for a window that is still fetching what it shows, e.g. a chart just opened. */
    void settle(String id) throws Exception {
        long deadline = System.currentTimeMillis() + 6000;
        boolean waited = false;
        while (System.currentTimeMillis() < deadline) {
            Boolean loading = onFx(() -> {
                if (perspectives.active().state().panel(id).isEmpty()) return null;
                WorkspacePanel panel = panel(id);
                Presentable presentable = panel.presentable();
                return presentable != null && presentable.loading() || new PanelReader(List.of(panel.node())).loading();
            });
            if (loading == null || !loading) break;
            waited = true;
            Thread.sleep(150);
        }
        // What is computed from the fetched data, e.g. the patterns, follows a moment later.
        if (waited) Thread.sleep(700);
    }

    private static CommandResult done(CompletableFuture<CommandResult> command) throws Exception {
        CommandResult result = command.get(20, TimeUnit.SECONDS);
        if (!result.ok()) throw new IllegalStateException(result.message().isBlank() ? "Das hat das Programm abgelehnt." : result.message());
        return result;
    }

    static String text(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        if (value == null) return "";
        // A model may write 20 or 7.5 without quotes; a field of this program reads them as 20 and 7,5.
        if (value instanceof Number number) {
            double exact = number.doubleValue();
            return exact == Math.rint(exact) && Math.abs(exact) < 1e15 ? String.valueOf((long) exact) : String.valueOf(value).replace('.', ',');
        }
        return String.valueOf(value);
    }

    static int number(Map<String, Object> arguments, String name, int fallback) {
        Object value = arguments.get(name);
        if (value instanceof Number number) return number.intValue();
        if (value == null || value.toString().isBlank()) return fallback;
        return (int) Double.parseDouble(value.toString());
    }

    static boolean flag(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value instanceof Boolean flag ? flag : value != null && List.of("true", "ja", "1", "an").contains(value.toString().toLowerCase(Locale.ROOT));
    }

    /** Runs on the JavaFX thread and waits for the result; tools are called from server threads. */
    static <T> T onFx(Callable<T> task) throws Exception {
        if (Platform.isFxApplicationThread()) return task.call();
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(task.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        try {
            return result.get(15, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            throw failure.getCause() instanceof Exception cause ? cause : failure;
        }
    }
}
