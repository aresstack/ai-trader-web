package demo.ui.fx.present;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.workspace.FixedViews;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.workspace.FxPerspectives;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The tools an advisor presents with: open a window, read what it shows, set what chooses its content, and
 * frame the thing it is talking about. They work in every window, because they go through what a window is
 * built of ({@link PanelReader}); a window adds only what it paints itself ({@link Presentable}). What they do is
 * done by {@link Stagehand}, which a lesson uses without them.
 */
public final class ViewTools {
    private static final int DEFAULT_ROWS = 40;

    private final FxPerspectives perspectives;
    private final PerspectiveHost host;
    private final Stagehand hands;

    private ViewTools(FxPerspectives perspectives, PerspectiveHost host, Stagehand hands) {
        this.perspectives = perspectives;
        this.host = host;
        this.hands = hands;
    }

    public static void register(DeskToolbox toolbox, FxPerspectives perspectives, PerspectiveHost host, MarketOverview overview) {
        Stagehand hands = Stagehand.install(toolbox, perspectives, host, overview);
        ViewTools tools = new ViewTools(perspectives, host, hands);
        DeskTool.Parameter panel = new DeskTool.Parameter("panel", "Id of the window as view_list and view_open give it, "
                + "e.g. chart-3, or its kind, e.g. news; of several of that kind the one in front is meant.",
                DeskTool.Kind.TEXT, true);
        toolbox.topic(ToolTopic.of("view", "the windows of the program and its settings: open, read, set, press, point at something, show how something is done", ""));
        toolbox.register(DeskTool.of("view_list",
                        "The windows of the active perspective and those beside the main window (id, kind, title, instrument, "
                                + "whether on screen), the kinds of window that can be opened, and the perspectives. Start here "
                                + "when you want to show the user something.",
                        arguments -> DeskToolResult.text(tools.list())))
                .register(new DeskTool("view_open",
                        "Open a window or bring it to the front, e.g. kind chart with an instrument to show its chart. "
                                + "Returns the window's id. A chart needs an instrument. With the name of a perspective, "
                                + "e.g. Depot, it switches to that perspective; the window of the same name has its own id, e.g. portfolio. "
                                + "einstellungen opens the program's settings.",
                        List.of(new DeskTool.Parameter("kind", "Kind of window as view_list names it, e.g. chart, news, "
                                        + "indices, sectors; or the name of a perspective.",
                                        DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("instrument", "Name, WKN or ISIN of the security the window shall "
                                        + "show. Only for kinds that show one security, e.g. strategies or trade_plan, and for evaluation and pullbacks.",
                                        DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.open(text(arguments, "kind"), text(arguments, "instrument")))))
                .register(new DeskTool("view_window",
                        "Arrange a window for the user: close it, maximise it, restore its size, or minimise it. "
                                + "herauslösen gives one of its tabs a window of its own, e.g. to show what the analysts say "
                                + "beside the balance sheet; zurücklegen lays a tab into another window again. Close "
                                + "only what you opened yourself or what the user asked you to close.",
                        List.of(panel,
                                new DeskTool.Parameter("action", "schließen, maximieren, wiederherstellen, minimieren, herauslösen or zurücklegen.",
                                        DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("tab", "Which tab to take out or to lay back, as the setting Reiter in "
                                        + "view_read names it. Default: the one in front.", DeskTool.Kind.TEXT, false),
                                new DeskTool.Parameter("into", "Id of the window that takes the tab back. Default: the one it fits best.",
                                        DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.arrange(text(arguments, "panel"), text(arguments, "action"),
                                text(arguments, "tab"), text(arguments, "into")))))
                .register(new DeskTool("view_read",
                        "What a window shows right now: its settings with their choices, its buttons and menus, its "
                                + "tables and cards row by row, and what it paints, e.g. the patterns recognised in a chart with "
                                + "their ids. Read before you talk about a window, so you say what the user sees. "
                                + "The panel programm is the main window itself: menu, search, side bars, status bar. The panel "
                                + "einstellungen is the program's settings, open or not: what can be set, where, and what it stands on; "
                                + "containing adds the explanations, e.g. Meldungen or Finnhub.",
                        List.of(panel,
                                new DeskTool.Parameter("rows", "Most rows per table. Default " + DEFAULT_ROWS + ".", DeskTool.Kind.NUMBER, false),
                                new DeskTool.Parameter("from", "First row to list, counted from 1. Default 1.", DeskTool.Kind.NUMBER, false),
                                new DeskTool.Parameter("containing", "Only rows and painted items that contain these words; "
                                        + "for painted items also an id. Searches everything, also what a long list leaves out, "
                                        + "e.g. Doji or 21:37 for the patterns of a chart.", DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(hands.read(text(arguments, "panel"), number(arguments, "rows", DEFAULT_ROWS),
                                number(arguments, "from", 1), text(arguments, "containing")))))
                .register(new DeskTool("view_set",
                        "Set one of a window's settings as the user would: choose in a drop-down, type into a filter "
                                + "field, flip a switch, change the tab. The names and choices are in view_read; leer empties a "
                                + "field, numbers are written as in German (0,5). Where several can be chosen, a name adds it, "
                                + "\"KGV aus\" takes it away, \"nur KGV, KUV\" leaves just these. The user's window really changes, "
                                + "so say what you are doing.",
                        List.of(panel,
                                new DeskTool.Parameter("setting", "Name of the setting as view_read lists it.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("value", "The choice, the text, or an / aus for a switch.", DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(hands.set(text(arguments, "panel"), text(arguments, "setting"), text(arguments, "value")))))
                .register(new DeskTool("view_press",
                        "Press one of the buttons view_read lists as yours to press, e.g. Suchen after you set the "
                                + "criteria; it is framed and pressed before the user's eyes. Every other button only the "
                                + "user presses: point at it with view_point.",
                        List.of(panel,
                                new DeskTool.Parameter("button", "Name of the button as view_read lists it.", DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(hands.press(text(arguments, "panel"), text(arguments, "button")))))
                .register(new DeskTool("view_point",
                        "Point at something in a window, as in a presentation: the window comes to the front and a "
                                + "frame is drawn around the thing, which is scrolled into view. The target is the id of a "
                                + "painted item (e.g. a chart pattern from view_read; the chart then draws its lines), the "
                                + "number of a table row or card, words it contains, or the name of a setting, button, tab or "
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
                        arguments -> DeskToolResult.text(hands.point(text(arguments, "panel"), text(arguments, "target"),
                                text(arguments, "table"), flag(arguments, "select")))))
                .register(DeskTool.of("view_point_end", "Take the frame of view_point away, e.g. when the explanation is over.",
                        arguments -> {
                            hands.unpoint();
                            return DeskToolResult.text("Die Hervorhebung ist weg.");
                        }));
        StepTools.register(toolbox);
        // Inside a chart an advisor also draws, switches indicators and lets patterns glow.
        ChartTools.register(toolbox, hands);
    }

    // ── The tools ──────────────────────────────────────────────

    private String list() {
        return Stagehand.onFx(() -> {
            WorkspaceState state = perspectives.active().state();
            StringBuilder text = new StringBuilder("Perspektiven: ").append(String.join(", ", perspectives.tabs().stream()
                    .map(tab -> tab.name() + (tab.id().equals(perspectives.activeId()) ? " (aktiv)" : "")).toList())).append('\n');
            text.append("Offene Fenster in „").append(state.name()).append("“:\n");
            if (state.panels().isEmpty()) text.append("  keine\n");
            for (PanelState panel : state.panels()) line(text, state, panel);
            for (WorkspaceState other : perspectives.alsoOnScreen()) {
                text.append("Neben dem Hauptfenster, aus der Perspektive „").append(other.name()).append("“:\n");
                for (PanelState panel : other.outside()) line(text, other, panel);
            }
            text.append("Zu öffnen mit view_open (kind · Name):\n");
            for (PanelKind kind : PanelKind.values()) {
                if (!kind.inMenu() || !host.offers(kind)) continue;
                text.append("  ").append(kind.id()).append(" · ").append(kind.label());
                if (kind != kind.window()) text.append(" · ein Reiter im Fenster ").append(kind.window().label());
                else if (Stagehand.aboutOne(kind)) text.append(kind.instrumentBound() ? " · zeigt ein Wertpapier" : " · auch zu einem Wertpapier");
                text.append('\n');
            }
            text.append("Im Titel jedes Fensters, das ein Wertpapier zeigt, stehen Verknüpfung (die Kette) und Wertpapier, beide auch für view_set. "
                    + "Verknüpft mit dem aktiven Fenster zeigt es das Wertpapier, mit dem der Nutzer gerade arbeitet, in einer Farbe dasselbe wie "
                    + "alle Fenster dieser Farbe, unverknüpft sein eigenes. Wer das Wertpapier eines verknüpften Fensters setzt, löst die Verknüpfung.\n");
            text.append("Fenster mit einer Liste haben dieselbe Kette. Was dort gewählt wird, und worauf die Liste eingegrenzt wird, z. B. auf ein Land "
                    + "oder eine Branche, gilt verknüpft für alle verknüpften Fenster, in einer Farbe für diese Farbe, unverknüpft nur dort. "
                    + "Die Eingrenzung steht als Schildchen im Titel; ein Klick darauf hebt sie auf.\n");
            text.append("Am Rahmen jedes Fensters stehen Optionen (ein Menü), Aktualisieren, Abdocken, Maximieren, "
                    + "Minimieren und Schließen, bei Seitenfenstern Optionen, Als Fenster in die Mitte und Ausblenden; view_point zeigt auch darauf.\n");
            text.append("Das Hauptfenster selbst (Menü, Suche, Perspektiven, Seitenleisten, Statusleiste) heißt für view_read und view_point ")
                    .append(Stagehand.PROGRAM).append('.');
            for (GuidedWindow window : hands.guided()) {
                text.append("\n„").append(window.title()).append("“ heißt ").append(window.name()).append(window.showing() ? " und ist offen" : "")
                        .append(": view_read sagt, was dort steht, view_point zeigt die Stelle und öffnet es dafür. Eingeben kann dort nur der Nutzer.");
            }
            return text.toString();
        });
    }

    private void line(StringBuilder text, WorkspaceState state, PanelState panel) {
        text.append("  ").append(panel.panelId()).append(" · ").append(panel.face().id()).append(" · ").append(panel.label());
        if (panel.settings() instanceof FixedViews views && views.views().size() > 1) {
            text.append(", Reiter ").append(views.label(views.view()));
            // Some of its tabs stand in other windows.
            if (!views.whole()) text.append(" (daneben ").append(String.join(", ", views.views().stream().filter(view -> !view.equals(views.view())).map(views::label).toList())).append(')');
        }
        hands.security(state, panel).ifPresent(name -> text.append(" · ").append(name));
        if (panel.kind().linkable()) text.append(" · ").append(link(panel));
        String narrowed = state.scopeOf(panel).name();
        if (!narrowed.isEmpty()) text.append(" · zeigt nur ").append(narrowed);
        text.append(Stagehand.onScreen(state, panel) ? " · zu sehen" : " · nicht zu sehen");
        if (panel.undocked()) text.append(", neben dem Hauptfenster");
        if (!Stagehand.operable(panel.kind())) text.append(" · nur zeigen");
        text.append('\n');
    }

    /** How a window is linked, in the words of its chain. */
    public static String link(PanelState panel) {
        return panel.followsFocus() ? panel.kind().instrumentBound() ? "verknüpft mit dem aktiven Fenster" : "verknüpft"
                : panel.colour().map(colour -> "Gruppe " + colour.label()).orElse("unverknüpft");
    }

    private String open(String kind, String instrument) {
        GuidedWindow beside = hands.guided(kind).orElse(null);
        if (beside != null) {
            hands.open(kind, "");
            return "„" + beside.title() + "“ steht offen neben den anderen Fenstern. view_point zeigt dem Nutzer darin eine Stelle.";
        }
        PanelKind known = Stagehand.kind(kind).filter(host::offers).orElse(null);
        boolean perspective = hands.perspectives().stream().anyMatch(name -> name.equalsIgnoreCase(kind.strip()));
        if (known == null && !perspective) {
            throw new IllegalArgumentException("Kein Fenster und keine Perspektive heißt „" + kind + "“. view_list nennt, was es gibt.");
        }
        // "Depot" is a perspective and a window: the user reads the name on the tab, and the window has its id besides.
        if (perspective && instrument.isBlank() && (known == null || !known.id().equalsIgnoreCase(kind.strip()))) {
            hands.perspective(kind);
            return Stagehand.onFx(() -> "Die Perspektive „" + perspectives.active().state().name() + "“ ist zu sehen, mit den Fenstern: "
                    + String.join(", ", perspectives.active().state().panels().stream()
                    .map(panel -> panel.panelId() + " (" + panel.label() + ")").toList()) + "."
                    + (known == null ? "" : " Nur das Fenster „" + known.label() + "“ öffnet kind=" + known.id() + "."));
        }
        String id = hands.open(kind, instrument);
        String name = Stagehand.onFx(() -> {
            WorkspaceState state = hands.state(id);
            // One that belongs to no group of linked windows still says in its title what it is about, e.g. the trade plan.
            return hands.security(state, state.panel(id).orElseThrow()).map(shown -> " (" + known.label() + ") mit " + shown)
                    .orElseGet(() -> " (" + hands.heading(id).map(title -> "„" + title + "“").orElse(known.label()) + ")");
        });
        return "Fenster " + id + name + " ist zu sehen."
                + (instrument.isBlank() || Stagehand.aboutOne(known) ? ""
                : known == PanelKind.ORDER ? " Das Wertpapier wählt darin nur der Nutzer selbst, view_read sagt, welches gerade dort steht."
                : " Dieses Fenster zeigt kein einzelnes Wertpapier.");
    }

    private String arrange(String panel, String action, String tab, String into) {
        String wanted = action.strip().toLowerCase(Locale.ROOT);
        boolean close = wanted.startsWith("schlie") || wanted.equals("close");
        GuidedWindow beside = hands.guided(panel).orElse(null);
        if (beside != null && !close) throw new IllegalArgumentException("„" + beside.title() + "“ kannst du nur öffnen und schließen.");
        String id = beside != null ? beside.name() : hands.panelId(panel);
        String name = hands.title(id);
        if (close) {
            hands.close(id);
            return "Das Fenster „" + name + "“ ist geschlossen.";
        }
        if (wanted.startsWith("minim")) {
            hands.minimise(id);
            return "Das Fenster „" + name + "“ ist weggelegt; view_open holt es zurück.";
        }
        if (wanted.startsWith("heraus")) {
            String moved = hands.tabName(id, tab), made = hands.takeOut(id, tab);
            return "Der Reiter „" + moved + "“ steht jetzt in einem eigenen Fenster, " + made + ".";
        }
        if (wanted.startsWith("zurück")) {
            String moved = hands.tabName(id, tab), home = hands.layInto(id, tab, into);
            return "Der Reiter „" + moved + "“ steht jetzt im Fenster „" + hands.title(home) + "“, " + home + "."
                    + (hands.isOpen(id) ? "" : " Sein eigenes Fenster, " + id + ", ist damit geschlossen.");
        }
        boolean maximise = wanted.startsWith("maxim");
        if (!maximise && !wanted.startsWith("wieder") && !wanted.equals("restore")) {
            throw new IllegalArgumentException("„" + action + "“ kenne ich nicht. Es gibt: schließen, maximieren, wiederherstellen, minimieren, "
                    + "herauslösen, zurücklegen.");
        }
        hands.maximise(id, maximise);
        return "Das Fenster „" + name + "“ " + (maximise ? "füllt jetzt die Mitte." : "hat wieder seine alte Größe.");
    }

    // ── Arguments ──────────────────────────────────────────────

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
}
