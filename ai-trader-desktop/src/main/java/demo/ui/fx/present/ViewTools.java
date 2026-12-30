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
import demo.ui.fx.workspace.FxPerspectives;
import javafx.application.Platform;
import javafx.scene.Node;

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
 * <p>Nothing here presses a button, and the order window can be opened and read but not filled in, so no tool
 * of this class can place, change or cancel an order.</p>
 */
public final class ViewTools {
    private static final int DEFAULT_ROWS = 40;
    private static final int MOST_OPTIONS = 30;
    /** So many painted items a search lists at most. */
    private static final int MOST_FOUND = 60;
    /** Windows an advisor shows and reads but does not operate. */
    private static final java.util.Set<PanelKind> SHOWN_ONLY = java.util.Set.of(PanelKind.ORDER, PanelKind.ASSISTANT);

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
                        "The windows of the active perspective (id, kind, title, instrument, whether on screen) and "
                                + "the kinds of window that can be opened. Start here when you want to show the user something.",
                        arguments -> DeskToolResult.text(tools.list())))
                .register(new DeskTool("view_open",
                        "Open a window or bring it to the front, e.g. kind chart with an instrument to show its chart. "
                                + "Returns the window's id. A chart needs an instrument.",
                        List.of(new DeskTool.Parameter("kind", "Kind of window as view_list names it, e.g. chart, news, indices, sectors.",
                                        DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("instrument", "Name, WKN or ISIN of the security the window shall "
                                        + "show. Only for kinds that show one security.", DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.open(text(arguments, "kind"), text(arguments, "instrument")))))
                .register(new DeskTool("view_read",
                        "What a window shows right now: its settings with their choices, its tables row by row, and "
                                + "what it paints, e.g. the patterns recognised in a chart with their ids. Read before you "
                                + "talk about a window, so you say what the user sees.",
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
                                + "field, flip a switch, change the tab. The names and choices are in view_read. The user's "
                                + "window really changes, so say what you are doing.",
                        List.of(panel,
                                new DeskTool.Parameter("setting", "Name of the setting as view_read lists it.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("value", "The choice, the text, or an / aus for a switch.", DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(tools.set(text(arguments, "panel"), text(arguments, "setting"), text(arguments, "value")))))
                .register(new DeskTool("view_point",
                        "Point at something in a window, as in a presentation: the window comes to the front and a "
                                + "frame is drawn around the thing, which is scrolled into view. The target is the id of a "
                                + "painted item (e.g. a chart pattern from view_read; the chart then draws its lines), the "
                                + "number of a table row, words a row contains, or the name of a setting. The frame "
                                + "goes when you point at something else or the user clicks. One thing at a time: point, "
                                + "explain it in a sentence or two, then point at the next.",
                        List.of(panel,
                                new DeskTool.Parameter("target", "Item id, row number, words of a row, or name of a setting.", DeskTool.Kind.TEXT, true),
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
            StringBuilder text = new StringBuilder("Offene Fenster in „").append(state.name()).append("“:\n");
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
            return text.toString().stripTrailing();
        });
    }

    private String open(String kindText, String instrumentText) throws Exception {
        PanelKind kind = kind(kindText).filter(host::offers).orElseThrow(() -> new IllegalArgumentException("Kein Fenster heißt „" + kindText
                + "“. view_list nennt die Arten."));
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

    private String read(String panelText, int most, int from, String containing) throws Exception {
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
            text.append('\n');
            PanelReader reader = reader(panel);
            Presentable presentable = panel.presentable();
            List<Presentable.Choice> choices = presentable == null ? List.of() : presentable.choices();
            if (!reader.settings().isEmpty() || !choices.isEmpty()) {
                text.append(operable(panelState.kind()) ? "Einstellungen (view_set):\n" : "Einstellungen (nur zum Lesen):\n");
                for (Presentable.Choice choice : choices) {
                    text.append("  ").append(choice.name()).append(" = ").append(choice.value()).append(" · zur Wahl: ")
                            .append(String.join(", ", choice.options())).append('\n');
                }
                for (PanelReader.Setting setting : reader.settings()) {
                    text.append("  ").append(setting.name()).append(" = ").append(setting.value().isEmpty() ? "leer" : setting.value());
                    List<String> options = setting.options();
                    if (setting.kind().equals("text")) text.append(" · Textfeld");
                    else if (setting.kind().equals("switch")) text.append(" · an/aus");
                    else if (!options.isEmpty()) {
                        text.append(" · zur Wahl: ").append(String.join(", ", options.subList(0, Math.min(MOST_OPTIONS, options.size()))));
                        if (options.size() > MOST_OPTIONS) text.append(", … (").append(options.size()).append(" insgesamt)");
                    }
                    if (setting.node().isDisabled()) text.append(" · gerade nicht wählbar");
                    text.append('\n');
                }
            }
            String needle = containing.toLowerCase(Locale.ROOT).strip();
            for (PanelReader.Grid grid : reader.grids()) {
                int rows = grid.rows();
                text.append(grid.name()).append(" (").append(rows).append(rows == 1 ? " Zeile" : " Zeilen").append(")");
                List<String> columns = grid.columns();
                if (!columns.isEmpty()) text.append(" · Spalten: ").append(String.join(" | ", columns));
                text.append('\n');
                int listed = 0;
                int index = Math.max(0, from - 1);
                for (; index < rows && listed < Math.max(1, most); index++) {
                    String line = String.join(" | ", grid.row(index));
                    if (!needle.isEmpty() && !line.toLowerCase(Locale.ROOT).contains(needle)) continue;
                    text.append("  ").append(index + 1).append(": ").append(line).append('\n');
                    listed++;
                }
                if (index < rows) text.append("  … weiter mit from=").append(index + 1).append('\n');
            }
            if (presentable != null) {
                List<Presentable.Item> everything = presentable.all();
                if (needle.isEmpty()) {
                    List<Presentable.Item> items = presentable.items();
                    text.append(presentable.heading()).append(" (").append(everything.size()).append(", zeigen mit view_point und der Id):\n");
                    for (Presentable.Item item : items) text.append("  ").append(item.id()).append(" — ").append(item.text()).append('\n');
                    // A long list is cut, never silently: the rest is found by a search or by its id.
                    if (everything.size() > items.size()) {
                        text.append("  … ").append(everything.size() - items.size()).append(" weitere sind hier nicht aufgeführt. "
                                + "containing sucht in allen, nach Art, Uhrzeit oder Id (z. B. containing=Doji, containing=21:37); "
                                + "view_point findet jede Id, auch eine nicht aufgeführte.\n");
                    }
                } else {
                    List<Presentable.Item> found = matching(everything, needle);
                    text.append(presentable.heading()).append(" mit „").append(containing.strip()).append("“ (").append(found.size())
                            .append(" von ").append(everything.size()).append(", zeigen mit view_point und der Id):\n");
                    for (Presentable.Item item : found.subList(0, Math.min(MOST_FOUND, found.size()))) {
                        text.append("  ").append(item.id()).append(" — ").append(item.text()).append('\n');
                    }
                    if (found.size() > MOST_FOUND) text.append("  … ").append(found.size() - MOST_FOUND).append(" weitere; such genauer, etwa mit der Uhrzeit.\n");
                }
            }
            // Headings, figures and status lines; all of them where the window has no table to read instead.
            boolean rows = reader.grids().stream().anyMatch(grid -> grid.rows() > 0);
            String words = reader.text(rows ? 600 : 3000);
            if (!words.isEmpty()) text.append("Text im Fenster (view_point zeigt auch auf ein Wort daraus): ").append(words).append('\n');
            if (reader.painted() && presentable == null) {
                text.append("Das Fenster malt außerdem ein Bild. Was darin zu sehen ist, kann ich noch nicht lesen; "
                        + "desk_screenshot zeigt es dir.\n");
            }
            if (reader.settings().isEmpty() && choices.isEmpty() && reader.grids().isEmpty() && presentable == null && words.isEmpty()
                    && !reader.painted()) {
                text.append("Dieses Fenster zeigt gerade nichts Lesbares.\n");
            }
            return text.toString().stripTrailing();
        });
    }

    private String set(String panelText, String settingName, String value) throws Exception {
        String id = panelId(panelText);
        return onFx(() -> {
            PanelState state = perspectives.active().state().panel(id).orElseThrow();
            if (!operable(state.kind())) {
                throw new IllegalArgumentException("Das Fenster „" + state.kind().label() + "“ zeigt ein Berater nur. "
                        + "Ausfüllen oder bedienen kann er es nicht.");
            }
            WorkspacePanel panel = panel(id);
            Presentable presentable = panel.presentable();
            List<Presentable.Choice> choices = presentable == null ? List.of() : presentable.choices();
            for (Presentable.Choice choice : choices) {
                if (!choice.name().equalsIgnoreCase(settingName.strip())) continue;
                String option = choice.options().stream().filter(candidate -> candidate.equalsIgnoreCase(value.strip())).findFirst()
                        .or(() -> choice.options().stream().filter(candidate -> value.strip().length() > 1
                                && candidate.toLowerCase(Locale.ROOT).startsWith(value.strip().toLowerCase(Locale.ROOT))).findFirst())
                        .orElseThrow(() -> new IllegalArgumentException("„" + choice.name() + "“ kennt „" + value + "“ nicht. Zur Wahl: "
                                + String.join(", ", choice.options()) + "."));
                choice.choose().accept(option);
                return choice.name() + " steht jetzt auf „" + option + "“.";
            }
            PanelReader reader = reader(panel);
            PanelReader.Setting setting = reader.setting(settingName).orElseThrow(() -> new IllegalArgumentException(
                    "Das Fenster hat keine Einstellung „" + settingName + "“. Es gibt: " + String.join(", ",
                            java.util.stream.Stream.concat(choices.stream().map(Presentable.Choice::name),
                                    reader.settings().stream().map(PanelReader.Setting::name)).toList()) + "."));
            setting.set(value);
            return setting.name() + " steht jetzt auf „" + setting.value() + "“.";
        });
    }

    private String point(String panelText, String target, String table, boolean select) throws Exception {
        String id = panelId(panelText);
        if (target.isBlank()) throw new IllegalArgumentException("Worauf soll ich zeigen? target fehlt.");
        toFront(id);
        settle(id);
        // One frame for the window to lay out what just came to the front.
        Thread.sleep(150);
        String said = pointAt(id, target, table, select);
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

    private String pointAt(String id, String target, String table, boolean select) throws Exception {
        return onFx(() -> {
            PanelState state = perspectives.active().state().panel(id).orElseThrow();
            WorkspacePanel panel = panel(id);
            Presentable presentable = panel.presentable();
            PanelReader reader = reader(panel);
            if (presentable != null) {
                // An id always leads to its item, also to one a long list left out.
                Optional<Presentable.Item> item = presentable.all().stream().filter(candidate -> candidate.id().equalsIgnoreCase(target.strip())).findFirst();
                if (item.isPresent()) return frame(presentable, item.get());
            }
            List<PanelReader.Grid> grids = table.isBlank() ? reader.grids() : reader.grid(table).map(List::of).orElse(List.of());
            Integer number = rowNumber(target);
            for (PanelReader.Grid grid : grids) {
                int row = number != null ? (number >= 1 && number <= grid.rows() ? number - 1 : -1) : grid.find(target, 0);
                if (row < 0) continue;
                if (select) {
                    if (!operable(state.kind())) throw new IllegalArgumentException("In diesem Fenster wählt ein Berater nichts aus.");
                    grid.select(row);
                }
                Presentable.Spot spot = grid.spot(row);
                Spotlight.get().show(spot.node(), spot.area(), null);
                return "Hervorgehoben: Zeile " + (row + 1) + " in " + grid.name() + ": " + String.join(" | ", grid.row(row))
                        + (select ? " (ausgewählt)" : "");
            }
            Optional<PanelReader.Setting> setting = reader.setting(target);
            if (setting.isPresent()) {
                Node node = setting.get().node();
                Spotlight.get().show(node, node::getLayoutBounds, null);
                return "Hervorgehoben: die Einstellung „" + setting.get().name() + "“ (steht auf „" + setting.get().value() + "“).";
            }
            if (presentable != null) {
                String needle = target.toLowerCase(Locale.ROOT).strip();
                List<Presentable.Item> found = matching(presentable.all(), needle);
                if (!found.isEmpty()) {
                    // "Doji" means the Doji before the Doji Star: an item named exactly so goes first.
                    Presentable.Item best = found.stream().filter(candidate -> name(candidate).equals(needle)).findFirst().orElse(found.get(0));
                    return frame(presentable, best) + (found.size() == 1 ? "" : "\nAuf „" + target.strip() + "“ passen " + found.size()
                            + "; das ist nur einer davon. view_read mit containing listet alle mit ihren Ids, nimm dann die Id.");
                }
            }
            Optional<Node> word = reader.word(target);
            if (word.isPresent()) {
                Node node = word.get();
                Spotlight.get().show(node, node::getLayoutBounds, null);
                return "Hervorgehoben: „" + PanelReader.textOf(node) + "“.";
            }
            throw new IllegalArgumentException("„" + target + "“ finde ich in diesem Fenster nicht. view_read zeigt, was es gibt.");
        });
    }

    /** The items that contain every word of what is looked for, in their text or as their id. */
    private static List<Presentable.Item> matching(List<Presentable.Item> items, String needle) {
        String[] words = needle.toLowerCase(Locale.ROOT).strip().split("\\s+");
        return items.stream().filter(item -> {
            if (item.id().equalsIgnoreCase(needle.strip())) return true;
            String text = item.text().toLowerCase(Locale.ROOT);
            for (String word : words) {
                if (!text.contains(word)) return false;
            }
            return true;
        }).toList();
    }

    /** What an item is called: its text up to the first bracket or separator, in lower case. */
    private static String name(Presentable.Item item) {
        String text = item.text();
        int end = text.length();
        for (String mark : new String[] {" (", " · "}) {
            int at = text.indexOf(mark);
            if (at >= 0) end = Math.min(end, at);
        }
        return text.substring(0, end).toLowerCase(Locale.ROOT).strip();
    }

    private static String frame(Presentable presentable, Presentable.Item item) {
        // The frame before goes first, so its window lets go of what it marked before this one marks anew.
        Spotlight.get().clear();
        Presentable.Spot spot = presentable.show(item.id()).orElseThrow(() ->
                new IllegalArgumentException("„" + item.id() + "“ zeigt das Fenster nicht mehr. Lies es mit view_read neu."));
        Spotlight.get().show(spot.node(), spot.area(), presentable::release);
        return "Hervorgehoben: " + item.text();
    }

    // ── Windows ────────────────────────────────────────────────

    private static Integer rowNumber(String target) {
        String words = target.strip().toLowerCase(Locale.ROOT).replaceFirst("^(zeile|row|nr\\.?|#)\\s*", "");
        return words.matches("\\d{1,6}") ? Integer.valueOf(words) : null;
    }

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

    private static PanelReader reader(WorkspacePanel panel) {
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
        return new PanelReader(roots);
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
                Presentable presentable = panel(id).presentable();
                return presentable != null && presentable.loading();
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
        return value == null ? "" : String.valueOf(value);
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
