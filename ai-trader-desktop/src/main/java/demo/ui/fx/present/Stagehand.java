package demo.ui.fx.present;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.shell.PerspectiveView;
import demo.ui.fx.ui.PanelHeader;
import demo.ui.fx.ui.TabStrip;
import demo.ui.fx.ui.WindowTitle;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.application.Platform;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.stage.Popup;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

/**
 * Does with the windows what the user would do: opens one, reads and sets what it shows, points at something in it.
 * An advisor works through it with its tools ({@link ViewTools}), a lesson or any other code calls it directly.
 *
 * <p>A window is meant by its id or by its kind, e.g. {@code chart}; of several of that kind it is the one in front. The main
 * window itself is {@link #PROGRAM}. Settings, buttons and targets are called as the user reads them, see
 * {@link PanelReader}. What does not work is said in an {@link IllegalArgumentException} in words for the user. A
 * {@link GuidedWindow}, e.g. the settings, is opened, read and pointed into by its name, and nothing in it is set.</p>
 *
 * <p>Whatever opens, changes or frames something waits until it can be seen. Call it from a thread of your own, never
 * from the JavaFX thread. Looking something up ({@link #value}, {@link #selected}, {@link #missing}, {@link #window})
 * works from any thread.</p>
 *
 * <p>The only buttons pressed here are the ones a window handed over as harmless ({@link AdvisorMay}), and the order
 * window can be opened and read but neither filled in nor pressed. So nothing here can place, change or cancel an
 * order.</p>
 */
public final class Stagehand {
    /** The name under which the main window itself is read and pointed at: menu, search, perspectives, side bars. */
    public static final String PROGRAM = "programm";
    /** Windows that are shown and read but not operated. */
    private static final Set<PanelKind> SHOWN_ONLY = Set.of(PanelKind.ORDER, PanelKind.ASSISTANT);
    /** Windows without a chain in the title that nevertheless are about the security one hands them. */
    private static final Set<PanelKind> ABOUT_ONE = Set.of(PanelKind.PULLBACKS);
    /** So long a button is framed before it is pressed, in milliseconds. */
    private static final long PRESS_AFTER = 500;
    /** So long after a change a window may begin with what follows from it: many wait until nothing more is typed, in milliseconds. */
    private static final long TAKES_IT_UP = 600;
    /** How long a tool waits for the thread that draws, in seconds. Opening a full perspective for the first time takes many on a busy machine. */
    public static final int PATIENCE = 40;
    /** So long at most a window may take to fetch what it shows before somebody works with it, in milliseconds. */
    static final long FETCHED = 6000;
    /** So long one letter takes when an advisor types where the user watches, in milliseconds. */
    private static final long LETTER = 90;
    /** So long at most the hits for what was typed may take to come, in milliseconds. */
    private static final long HITS = 4000;
    private static volatile Stagehand current;

    private final DeskToolbox toolbox;
    private final FxPerspectives perspectives;
    private final PerspectiveHost host;
    private final MarketOverview overview;
    /** Windows beside those of the desk that are only explained and pointed into, e.g. the settings. */
    private final List<GuidedWindow> guided = new CopyOnWriteArrayList<>();

    private Stagehand(DeskToolbox toolbox, FxPerspectives perspectives, PerspectiveHost host, MarketOverview overview) {
        this.toolbox = toolbox;
        this.perspectives = perspectives;
        this.host = host;
        this.overview = overview;
    }

    /** Called once when the application's windows are up. */
    static Stagehand install(DeskToolbox toolbox, FxPerspectives perspectives, PerspectiveHost host, MarketOverview overview) {
        Stagehand created = new Stagehand(toolbox, perspectives, host, overview);
        current = created;
        return created;
    }

    /** The one of the running application. */
    public static Stagehand get() {
        Stagehand running = current;
        if (running == null) throw new IllegalStateException("Das Programm hat noch keine Fenster.");
        return running;
    }

    /** Makes a window known that is no window of the desk, from now on by its name. */
    public void guide(GuidedWindow window) {
        guided.add(window);
    }

    /** The windows beside those of the desk. */
    List<GuidedWindow> guided() {
        return List.copyOf(guided);
    }

    Optional<GuidedWindow> guided(String window) {
        return guided.stream().filter(known -> known.called(window)).findFirst();
    }

    /** Whether the program has a window of this kind; the main window is always there. */
    public boolean offers(String kind) {
        return program(kind) || guided(kind).isPresent() || kind(kind).filter(host::offers).isPresent();
    }

    /** Whether a window of this kind can be opened at a security. What an order is for only the user chooses. */
    static boolean aboutOne(PanelKind kind) {
        return operable(kind) && (kind.instrumentBound() || ABOUT_ONE.contains(kind));
    }

    /** Whether controls may be set, rows selected and buttons pressed in windows of this kind. */
    public static boolean operable(PanelKind kind) {
        return !SHOWN_ONLY.contains(kind);
    }

    // ── Windows ────────────────────────────────────────────────

    /**
     * Opens a window or brings it to the front; one that already shows the security is not opened twice.
     *
     * @param kind       id or name of the kind, e.g. {@code chart}
     * @param instrument name, WKN or ISIN of the security it shall show; null or empty for whatever it shows by itself
     * @return the window's id
     */
    public String open(String kind, String instrument) {
        return open(kind, instrument, FETCHED);
    }

    /** @param most so long, in milliseconds, the window may go on fetching what it shows before this comes back */
    String open(String kind, String instrument, long most) {
        Optional<GuidedWindow> beside = guided(kind);
        if (beside.isPresent()) return bring(beside.get(), "").name();
        PanelKind known = kind(kind).filter(host::offers).orElseThrow(() -> new IllegalArgumentException("Kein Fenster heißt „" + kind + "“."));
        return open(known, instrument != null && !instrument.isBlank() && aboutOne(known) ? instrument(instrument) : null, most);
    }

    /** The security meant by a name, a WKN or an ISIN. */
    private Instrument instrument(String wanted) {
        return SelectionDefaults.instrument(overview.findInstruments(wanted).instruments(), wanted).orElseThrow(() ->
                new IllegalArgumentException("Zu „" + wanted + "“ finde ich kein Wertpapier."));
    }

    /** As {@link #open(String, String)} with a security that is already known; null for whatever the window shows by itself. */
    public String open(PanelKind kind, Instrument instrument) {
        return open(kind, instrument, FETCHED);
    }

    private String open(PanelKind kind, Instrument instrument, long most) {
        off();
        // A window that already shows this security is brought to the front; nobody wants the same chart twice. One without a
        // chain is told in any case: it may have gone on to another security by itself.
        Optional<String> shows = instrument == null || !kind.instrumentBound() ? Optional.empty() : onFx(() ->
                // One on the wanted tab goes first, then one that has it as its own: a linked window may show something else a click later.
                windows().stream().filter(panel -> panel.offers(kind) && state(panel.panelId()).subjectOf(panel.panelId())
                                .map(selection -> selection.instrument().id().equals(instrument.id())).orElse(false))
                        .min(Comparator.comparing((PanelState panel) -> !panel.shows(kind)).thenComparing(PanelState::followsFocus)).map(PanelState::panelId));
        String id;
        if (shows.isPresent()) id = shows.get();
        else if (instrument != null && kind.instrumentBound() && kind.multiInstance()) {
            id = done(WorkspaceCommand.OpenInstrumentPanel.of(kind, instrument, null)).reference();
        } else {
            id = done(WorkspaceCommand.OpenPanel.of(kind)).reference();
            if (instrument != null && id != null) done(WorkspaceCommand.AssignInstrument.of(id, instrument, null));
        }
        if (id == null) throw new IllegalStateException("Das Fenster ließ sich nicht öffnen.");
        turn(id, kind);
        toFront(id);
        settle(id, most);
        return id;
    }

    /**
     * Turns a window to the tab an entry leads to; a window that is on it already, or an entry without a tab, changes nothing.
     *
     * @return false when that tab stands in another window
     */
    boolean turn(String id, PanelKind entry) {
        PanelState window = onFx(() -> state(id).panel(id).orElse(null));
        if (window == null || window.shows(entry)) return true;
        if (!window.offers(entry)) return false;
        CompanyTab.of(entry).ifPresent(tab -> done(new WorkspaceCommand.ConfigureCompany(id, tab)));
        return true;
    }

    /** The perspectives by name, in the order of their tabs. */
    public List<String> perspectives() {
        return onFx(() -> perspectives.tabs().stream().map(FxPerspectives.Tab::name).toList());
    }

    /** Opens a window beside those of the desk, or turns it to what is about to be framed. */
    private GuidedWindow bring(GuidedWindow window, String target) {
        off();
        onFx(() -> {
            window.open(target, talk());
            return null;
        });
        // It lays out its page first; what is on it has no place before.
        pause(250);
        return window;
    }

    /** Where on the screen the user talks with the advisors; null while that is not to be seen. */
    private Bounds talk() {
        Node advisors = scene() == null ? null : scene().getRoot().lookup(".advisors");
        return advisors == null || !StepCard.seen(advisors) ? null : advisors.localToScreen(advisors.getLayoutBounds());
    }

    /** Something on the desk is shown now: what was opened over it only to be pointed into makes room. */
    private void leaveGuided() {
        if (guided.isEmpty()) return;
        onFx(() -> {
            guided.forEach(GuidedWindow::leave);
            return null;
        });
    }

    /** Switches to the perspective with this name. */
    public void perspective(String name) {
        off();
        leaveGuided();
        String id = onFx(() -> perspectives.tabs().stream().filter(tab -> tab.name().equalsIgnoreCase(name.strip())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Keine Perspektive heißt „" + name + "“."))).id();
        done(new WorkspaceCommand.ActivatePerspective(id));
    }

    public void close(String window) {
        close(window, false);
    }

    /** Puts a window away that only stood there to show something: nothing offers to bring it back. */
    public void putAway(String window) {
        close(window, true);
    }

    private void close(String window, boolean forgotten) {
        off();
        Optional<GuidedWindow> beside = guided(window);
        if (beside.isPresent()) {
            if (!onFx(beside.get()::close)) throw new IllegalArgumentException("In „" + beside.get().title() + "“ hat der Nutzer schon etwas getan; "
                    + "das Fenster schließt er selbst.");
            return;
        }
        done(new WorkspaceCommand.ClosePanel(panelId(window), forgotten));
    }

    /** Lets a window of the middle fill it, or gives it its size back. */
    public void maximise(String window, boolean on) {
        off();
        String id = panelId(window);
        if (!onFx(() -> state(id).inCenter(id))) {
            if (on) throw new IllegalArgumentException("„" + title(id) + "“ steht in einer Seitenleiste und lässt sich dort nicht maximieren.");
            done(new WorkspaceCommand.ShowTool(id, true));
            return;
        }
        toFront(id);
        done(new WorkspaceCommand.MaximizePanel(id, on));
    }

    /** Puts a window away without closing it: to the status bar, or back into its side bar. */
    public void minimise(String window) {
        off();
        String id = panelId(window);
        done(onFx(() -> state(id).inCenter(id)) ? new WorkspaceCommand.MinimizePanel(id, true) : new WorkspaceCommand.ShowTool(id, false));
    }

    /**
     * Gives a tab a window of its own, so that it can be seen beside the others, e.g. the analysts beside the balance sheet.
     *
     * @param tab as the window calls it; empty for the one in front
     * @return the new window's id
     */
    public String takeOut(String window, String tab) {
        off();
        String id = panelId(window);
        String made = done(onFx(() -> host.of(id).tabs().out(id, tab(id, tab)))).reference();
        toFront(made);
        settle(made);
        return made;
    }

    /**
     * Lays a tab into another window. One that had no other tab closes by it.
     *
     * @param tab  as the window calls it; empty for the one in front
     * @param into the window that takes it; empty for the one it fits best
     * @return the id of that window
     */
    public String layInto(String window, String tab, String into) {
        off();
        String id = panelId(window), to = into.isBlank() ? onFx(() -> home(id, tab(id, tab))) : panelId(into);
        if (to.equals(id)) throw new IllegalArgumentException("Dort steht der Reiter schon.");
        done(new WorkspaceCommand.MoveTab(id, onFx(() -> tab(id, tab)), to));
        toFront(to);
        settle(to);
        return to;
    }

    private String home(String id, String tab) {
        PanelState from = state(id).panel(id).orElseThrow();
        if (from.frontTab() == null) throw new IllegalArgumentException("„" + from.label() + "“ hat keine Reiter.");
        return state(id).homes(from, tab).stream().findFirst().map(PanelState::panelId)
                .orElseThrow(() -> new IllegalArgumentException("Es ist kein anderes Fenster offen, in das dieser Reiter passt."));
    }

    /** The tab a window calls so; empty for one without tabs, the workspace says so then. On the JavaFX thread. */
    private String tab(String id, String name) {
        PanelState window = state(id).panel(id).orElseThrow();
        TabStrip row = panel(id).tabStrip();
        if (name.isBlank() || row == null) return Objects.requireNonNullElse(window.frontTab(), "");
        List<String> names = window.tabNames().stream().map(row::label).toList();
        int found = Setting.match(names, name.strip());
        if (found < 0) throw new IllegalArgumentException("In „" + window.label() + "“ heißt kein Reiter „" + name.strip() + "“. Es gibt: " + String.join(", ", names) + ".");
        return window.tabNames().get(found);
    }

    /** What a window calls a tab; empty for the one in front, and the name of the window where it has none. */
    String tabName(String window, String tab) {
        String id = panelId(window);
        return onFx(() -> {
            TabStrip row = panel(id).tabStrip();
            String found = tab(id, tab);
            return row == null || found.isEmpty() ? state(id).panel(id).orElseThrow().label() : row.label(found);
        });
    }

    /**
     * The window of this kind the user sees, the one in front when there are several; empty when none is on screen.
     * An id is answered with itself while its window is on screen.
     */
    public Optional<String> window(String kind) {
        String wanted = kind == null ? "" : kind.strip();
        Optional<GuidedWindow> beside = guided(wanted);
        if (beside.isPresent()) return onFx(() -> beside.filter(GuidedWindow::showing).map(GuidedWindow::name));
        return onFx(() -> {
            Optional<PanelKind> known = kind(wanted);
            return inFront(windows().stream().filter(panel -> panel.panelId().equals(wanted) || known.isPresent() && panel.shows(known.get())).toList());
        });
    }

    /**
     * Which of these windows is meant: the one in front of the others. Where views were taken out of a window, the one with the
     * most of them still goes by the name of the whole. Empty when none is on screen. On the JavaFX thread.
     */
    private Optional<String> inFront(List<PanelState> windows) {
        return windows.stream().filter(panel -> onScreen(state(panel.panelId()), panel))
                .max(Comparator.comparingInt((PanelState panel) -> -panel.lacking()).thenComparingInt(panel -> height(panel.panelId()))).map(PanelState::panelId);
    }

    /** The windows of the perspective in front, then those of others that stand on screen beside the main window. On the JavaFX thread. */
    List<PanelState> windows() {
        return Stream.concat(perspectives.active().state().panels().stream(), perspectives.alsoOnScreen().stream().flatMap(state -> state.outside().stream())).toList();
    }

    /** The perspective a window belongs to. On the JavaFX thread. */
    WorkspaceState state(String id) {
        return perspectives.of(id).state();
    }

    /** Whether a window with this id is there, also one that is put away. */
    public boolean isOpen(String id) {
        Optional<GuidedWindow> beside = guided(id);
        return onFx(() -> beside.map(GuidedWindow::showing).orElseGet(() -> windows().stream().anyMatch(panel -> panel.panelId().equals(id))));
    }

    /** What the user calls a window, e.g. "Optionsscheine". */
    public String title(String window) {
        if (program(window)) return "AiTrader";
        Optional<GuidedWindow> beside = guided(window);
        if (beside.isPresent()) return beside.get().title();
        String id = panelId(window);
        return onFx(() -> state(id).panel(id).orElseThrow().label());
    }

    // ── What a window shows ────────────────────────────────────

    /**
     * Everything a window shows, in words.
     *
     * @param rows       rows per table
     * @param from       first row to list, counted from 1
     * @param containing only rows and painted items with these words; empty for all
     */
    public String read(String window, int rows, int from, String containing) {
        if (program(window)) return "Das Hauptfenster von AiTrader\n" + onFx(() -> lookAtProgram().describe(rows, from, containing)).stripTrailing();
        Optional<GuidedWindow> beside = guided(window);
        if (beside.isPresent()) return onFx(() -> beside.get().read(containing));
        String id = panelId(window);
        settle(id);
        return onFx(() -> {
            WorkspaceState state = state(id);
            PanelState panelState = state.panel(id).orElseThrow();
            StringBuilder text = new StringBuilder("Fenster ").append(id).append(" · ").append(panelState.label());
            heading(id).ifPresent(title -> text.append(" · „").append(title).append('“'));
            security(state, panelState).ifPresent(name -> text.append(" · ").append(name));
            if (!onScreen(state, panelState)) text.append(" · gerade nicht zu sehen (view_open oder view_point holt es nach vorn)");
            return text.append('\n').append(look(id).describe(rows, from, containing)).toString().stripTrailing();
        });
    }

    /** What a window's title says beyond the name of the window; empty while it says nothing else. On the JavaFX thread. */
    Optional<String> heading(String id) {
        return state(id).panel(id).flatMap(panel -> host.of(id).registry().existing(id).map(shown -> shown.title().getValue())
                .filter(title -> !title.isBlank() && !title.equals(panel.label())));
    }

    /**
     * The security a window is about, with the share it shows where that one is a warrant; empty for one that only stands
     * in a group of linked windows and shows none, e.g. the map of the world or the news of a country. On the JavaFX thread.
     */
    Optional<String> security(WorkspaceState state, PanelState panel) {
        var window = host.of(panel.panelId()).registry().existing(panel.panelId());
        if (!window.map(WorkspacePanel::aboutInstrument).map(ObservableValue::getValue).orElse(true)) return Optional.empty();
        return state.subjectOf(panel.panelId()).map(selection -> selection.instrument().name()).filter(name -> panel.kind().instrumentBound()
                || window.map(shown -> shown.title().getValue()).filter(title -> title.contains(name)).isPresent())
                .map(name -> name + window.map(WorkspacePanel::titleLead).filter(WindowTitle.Lead.class::isInstance).map(WindowTitle.Lead.class::cast)
                        .map(lead -> lead.subject().getValue()).filter(behind -> !behind.isEmpty()).map(behind -> " (zeigt " + behind + ")").orElse(""));
    }

    /** What a setting stands on; empty when the window is not open or has no such setting. */
    public Optional<String> value(String window, String setting) {
        Optional<GuidedWindow> beside = guided(window);
        if (beside.isPresent()) return onFx(() -> beside.get().showing() ? beside.get().value(setting) : Optional.empty());
        return quietly(() -> Optional.ofNullable(lookAt(window).valueOf(setting)));
    }

    /** Whether a setting stands on this value, read as {@link #set} reads it; false while the window or the setting is not there. */
    public boolean stands(String window, String setting, String value) {
        if (guided(window).isEmpty()) return quietly(() -> Optional.of(lookAt(window).stands(setting, value))).orElse(false);
        // Where several things are set in one line, e.g. "an, Handel", one of them is meant.
        return value(window, setting).filter(now -> Setting.same(now, value)
                || (" " + now.toLowerCase(Locale.ROOT).replace(",", " ") + " ").contains(" " + value.strip().toLowerCase(Locale.ROOT) + " ")).isPresent();
    }

    /**
     * Whether it can be seen what a setting stands on, so that a step may wait for it: what the user enters in a window
     * that is only explained is told in parts.
     */
    boolean told(String window, String setting) {
        Optional<GuidedWindow> beside = guided(window);
        return beside.isEmpty() || onFx(() -> beside.get().value(setting).isPresent());
    }

    /**
     * Sets a setting as the user would and says what it is now. The window has worked that in when this returns, so what is
     * read next belongs to the new value.
     *
     * @param value a choice, a text, a day, {@code an}/{@code aus}; {@code leer} empties a field
     * @throws IllegalArgumentException in words when the window does not take the value; it then stands on what it did before
     */
    public String set(String window, String setting, String value) {
        return set(window, setting, value, true);
    }

    /** Sets something as it was before, without waiting for what the window makes of it. */
    public void putBack(String window, String setting, String value) {
        set(window, setting, value, false);
    }

    /** @param rest whether to wait until the window has worked the value in; without it only what stands there at once is known */
    String set(String window, String setting, String value, boolean rest) {
        if (program(window)) return rest ? type(setting, value.strip()) : onFx(() -> lookAtProgram().set(setting, value));
        String id = panelId(window);
        if (Setting.instrument(setting) && instrumentBound(id)) return showIn(id, value.strip());
        String before = onFx(() -> {
            requireOperable(id);
            return look(id).valueOf(setting);
        });
        String said = onFx(() -> look(id).set(setting, value));
        if (rest) {
            pause(TAKES_IT_UP);
            settle(id);
        }
        return onFx(() -> look(id).became(setting, value, before, said));
    }

    /** The main window has nothing to write into but its search. Whoever watches sees the letters come one by one, and then the hits. */
    private String type(String setting, String text) {
        Setting field = onFx(() -> lookAtProgram().reader().setting(setting).filter(found -> found.kind().equals("text")).orElse(null));
        boolean there = field == null || text.isEmpty() || onFx(() -> field.value().equals(text) && hitsOpen());
        for (int typed = 0; !there && typed < text.length(); typed++) {
            String part = text.substring(0, typed);
            onFx(() -> field.set(part));
            pause(LETTER);
        }
        String said = onFx(() -> lookAtProgram().set(setting, text));
        for (long waited = 0; !there && waited < HITS && !onFx(Stagehand::hitsOpen); waited += 100) pause(100);
        return said;
    }

    private boolean instrumentBound(String id) {
        return onFx(() -> state(id).panel(id).orElseThrow().kind().instrumentBound());
    }

    /** Names another security in the title of a window, as the user would: one that was linked keeps it as its own from then on. */
    private String showIn(String id, String wanted) {
        onFx(() -> {
            requireOperable(id);
            return null;
        });
        Instrument instrument = instrument(wanted);
        done(WorkspaceCommand.AssignInstrument.of(id, instrument, null));
        settle(id);
        return Setting.INSTRUMENT + " steht jetzt auf „" + instrument.name() + "“.";
    }

    /**
     * What every setting of a window stands on, by its name and in the order of the window, so that somebody who changes
     * some can put them back; empty when the window is not open.
     */
    public Map<String, String> settings(String window) {
        return quietly(() -> Optional.of(lookAt(window).values())).orElse(Map.of());
    }

    /** What a setting can be set to; empty for a field to type into, and when there is no such setting. */
    public List<String> options(String window, String setting) {
        return quietly(() -> Optional.of(lookAt(window).optionsOf(setting))).orElse(List.of());
    }

    /** The selected row of a table, its columns apart by " | "; empty when none is selected or the window is not open. */
    public Optional<String> selected(String window, String table) {
        return quietly(() -> lookAt(window).selected(text(table)));
    }

    /**
     * A selected row.
     *
     * @param number counted from 1, as the rows stand right now
     * @param texts  what is in it, one per column
     */
    public record Selected(int number, List<String> texts) {
    }

    /** As {@link #selected}, but with its place in the table, to tell another row from the same one with new prices. */
    public Optional<Selected> selectedRow(String window, String table) {
        return quietly(() -> lookAt(window).selectedRow(text(table)));
    }

    /**
     * How often a row of a table was handed on to the other windows, which takes the user a double click or Enter; -1 for
     * a table in which selecting a row is all there is to do.
     */
    public int picks(String window, String table) {
        return quietly(() -> Optional.of(lookAt(window).picks(text(table)))).orElse(-1);
    }

    /**
     * Leaves no row of a table selected, so that the user has one to choose. Many windows choose one themselves once
     * they have fetched what they show; that is waited for.
     */
    public void unselect(String window, String table) {
        String id = panelId(window);
        settle(id);
        onFx(() -> {
            look(id).unselect(text(table));
            return null;
        });
    }

    /** Selects a row by its number or by words in it, as a click on it would, and says what is in it. */
    public String select(String window, String row, String table) {
        off();
        String id = panelId(window);
        toFront(id);
        settle(id);
        return onFx(() -> {
            requireOperable(id);
            return look(id).select(row, text(table));
        });
    }

    /** Frames a button the window handed over and presses it, so the user sees what is being done. */
    public String press(String window, String button) {
        off();
        if (program(window)) throw new IllegalArgumentException("Im Hauptfenster drückt nur der Nutzer selbst; zeig ihm den Knopf mit view_point.");
        String id = panelId(window);
        onFx(() -> {
            requireOperable(id);
            return null;
        });
        toFront(id);
        String name = onFx(() -> {
            Optional<Press> own = look(id).reader().press(button);
            // The frame's own "Aktualisieren" is there in every window and only fetches anew.
            if (own.isEmpty() && button.strip().equalsIgnoreCase(REFRESH)) {
                panel(id).refresh();
                return null;
            }
            Press press = allowed(id, button);
            Node node = press.node();
            Spotlight.get().show(node, node::getLayoutBounds, null);
            return press.name();
        });
        if (name == null) {
            settle(id);
            return "Aktualisiert. view_read zeigt den neuen Stand.";
        }
        // Long enough to see what is about to be pressed.
        pause(PRESS_AFTER);
        onFx(() -> {
            look(id).reader().press(button).orElseThrow(() -> new IllegalArgumentException("Der Knopf ist inzwischen weg.")).press();
            return null;
        });
        pause(TAKES_IT_UP);
        settle(id);
        return "„" + name + "“ ist gedrückt. view_read zeigt, was daraus geworden ist.";
    }

    private static final String REFRESH = "Aktualisieren";

    private Press allowed(String id, String button) {
        Press press = look(id).reader().press(button).orElseThrow(() -> new IllegalArgumentException("Einen Knopf „" + button
                + "“ gibt es in diesem Fenster nicht. Drücken darfst du: " + pressable(id) + "."));
        if (!press.allowed()) throw new IllegalArgumentException("„" + press.name() + "“ drückt nur der Nutzer selbst; zeig ihm den Knopf "
                + "mit view_point. Drücken darfst du hier: " + pressable(id) + ".");
        return press;
    }

    private String pressable(String id) {
        List<String> names = look(id).reader().presses().stream().filter(Press::allowed).map(Press::name).toList();
        return names.isEmpty() ? "keinen außer Aktualisieren" : String.join(", ", names);
    }

    /**
     * Tells when the user presses a button, also one an advisor may not press.
     *
     * @param then called every time, on the JavaFX thread
     * @return ends the listening
     */
    public AutoCloseable onPressed(String window, String button, Runnable then) {
        return onFx(() -> {
            Optional<GuidedWindow> beside = guided(window);
            Node node = beside.isPresent() ? beside.get().spot(button).node() : lookAt(window).button(button).node();
            EventHandler<ActionEvent> pressed = event -> then.run();
            node.addEventHandler(ActionEvent.ACTION, pressed);
            return () -> onFx(() -> {
                node.removeEventHandler(ActionEvent.ACTION, pressed);
                return null;
            });
        });
    }

    /**
     * Does one move at once, as a step of a {@link Walkthrough} would.
     *
     * @param seen whether somebody watches: then a setting is framed before it changes
     */
    public void make(Move move, boolean seen) {
        off();
        new TourWindows(this).make(move, seen);
    }

    /** Why a move cannot be made right now, in words; empty when it can. Opens the window it is about. */
    public Optional<String> missing(Move move) {
        off();
        return new TourWindows(this).missing(move);
    }

    /** The chart in a window, for whoever draws into it; empty when the window shows none. On the JavaFX thread. */
    public Optional<HistoricalChartView> chart(String window) {
        return panel(panelId(window)).presentable() instanceof ChartPresentation chart ? Optional.of(chart.view()) : Optional.empty();
    }

    // ── The other tools ────────────────────────────────────────

    /** Calls one of the desk's tools, e.g. to draw into a chart, and gives what it answers. */
    public String tool(String name, Map<String, Object> arguments) {
        DeskTool tool = toolbox.find(name).orElseThrow(() -> new IllegalArgumentException("Das Werkzeug " + name + " gibt es nicht."));
        try {
            return tool.call(arguments) instanceof DeskToolResult.Text words ? words.text() : "";
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException(failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage(), failure);
        }
    }

    public boolean hasTool(String name) {
        return toolbox.find(name).isPresent();
    }

    // ── Pointing ───────────────────────────────────────────────

    /**
     * Brings the window to the front, frames something in it and says what it is. The frame goes when something else is
     * framed, when the user clicks, or with {@link #unpoint}.
     *
     * @param target a row by number or words, the name of a setting, button, tab or column, the id of a painted item,
     *               a word in the window, one cell as {@code Zeile 2 > Kurs}, or the way into a menu
     * @param table  the table meant when there are several; null or empty for all
     */
    public String point(String window, String target, String table) {
        return point(window, target, table, false);
    }

    /** @param select whether the row is selected as well */
    String point(String window, String target, String table, boolean select) {
        return point(window, target, table, select, FETCHED);
    }

    /** @param most so long, in milliseconds, the window may go on fetching what it shows before something in it is framed */
    String point(String window, String target, String table, boolean select, long most) {
        if (target == null || target.isBlank()) throw new IllegalArgumentException("Worauf soll ich zeigen? target fehlt.");
        Optional<GuidedWindow> beside = guided(window);
        if (beside.isPresent()) {
            bring(beside.get(), target);
            return onFx(() -> {
                GuidedWindow.Spot spot = beside.get().spot(target);
                Spotlight.get().show(spot.node(), spot.node()::getLayoutBounds, null);
                return spot.said();
            });
        }
        leaveGuided();
        if (program(window)) return onFx(() -> lookAtProgram().point(target, text(table))) + covered();
        off();
        String id = panelId(window);
        toFront(id);
        settle(id, most);
        // One frame for the window to lay out what just came to the front.
        pause(150);
        String said = onFx(() -> select ? look(id).selectAndPoint(target, text(table)) : look(id).point(target, text(table)));
        bringIn(id);
        return said + unseen(id) + rolled() + covered();
    }

    /** What to know when the window has no room for what is framed, as for the last columns of an empty table; empty when it can be seen. */
    private String unseen(String id) {
        // A column comes into sight a moment later, and so does what lies in a part that has just opened.
        for (int i = 0; i < 6; i++) {
            if (onFx(() -> {
                Spotlight.get().place();
                return !Spotlight.get().showing() || Spotlight.get().bounds() != null;
            })) return "";
            pause(80);
        }
        PanelState state = onFx(() -> state(id).panel(id).orElse(null));
        String way = state == null || state.maximized() ? "" : !state.undocked() && onFx(() -> state(id).inCenter(id))
                ? " view_window mit maximieren macht es groß." : " Der Nutzer kann es größer ziehen.";
        return "\nDer Rahmen ist gerade nicht zu sehen, weil das Fenster dafür zu klein ist." + way;
    }

    /** Where the user would have had to scroll to find it; empty when it was in sight. */
    private static String rolled() {
        double by = onFx(() -> Spotlight.get().rolled());
        return by > 1 ? "\nDas steht weiter unten im Fenster; es ist dorthin gerollt." : by < -1 ? "\nDas steht weiter oben im Fenster; es ist dorthin gerollt." : "";
    }

    /** What to know when a window that only the user closes lies over the frame; empty when it can be seen. */
    private String covered() {
        if (guided.isEmpty()) return "";
        return onFx(() -> {
            Node target = Spotlight.get().target();
            Bounds wanted = Spotlight.get().wanted();
            Bounds frame = target == null || wanted == null ? null : target.getScene().getRoot().localToScreen(target.getScene().getRoot().sceneToLocal(wanted));
            return frame == null ? "" : guided.stream().filter(GuidedWindow::showing).filter(beside -> {
                Window window = beside.scene().getWindow();
                return window != target.getScene().getWindow() && frame.intersects(window.getX(), window.getY(), window.getWidth(), window.getHeight());
            }).findFirst().map(beside -> " Davor liegt noch „" + beside.title() + "“; der Nutzer hat dort etwas getan und schließt das Fenster selbst.").orElse("");
        });
    }

    /** Takes the frame away. */
    public void unpoint() {
        onFx(() -> {
            Spotlight.get().clear();
            return null;
        });
    }

    /**
     * Why something cannot be pointed at right now, in words; empty when it is there. Nothing is framed and nothing in
     * the window changes, so a tour can be checked before anybody sees it.
     */
    public Optional<String> missing(String window, String target) {
        return missing(window, target, "");
    }

    public Optional<String> missing(String window, String target, String table) {
        Optional<GuidedWindow> beside = guided(window);
        return reason(() -> {
            if (beside.isPresent()) beside.get().check(target, null);
            else lookAt(window).find(target, text(table));
            return null;
        });
    }

    /** Why a setting cannot be set to a value right now, in words; empty when it can. A null value asks for the setting alone. */
    public Optional<String> missingSetting(String window, String setting, String value) {
        return reason(() -> {
            if (!program(window)) requireOperable(panelId(window));
            lookAt(window).check(setting, value);
            return null;
        });
    }

    /** Whether the window has a button of exactly this name, whoever may press it. */
    public boolean hasButton(String window, String name) {
        return quietly(() -> Optional.of(lookAt(window).reader().pressNamed(name).isPresent())).orElse(false);
    }

    /**
     * Why the user cannot set this to the value, in words; empty when they can. Unlike {@link #missingSetting} this is also
     * asked of windows in which an advisor sets nothing.
     *
     * @param value null for any
     */
    Optional<String> unreachable(String window, String setting, String value) {
        Optional<GuidedWindow> beside = guided(window);
        return reason(() -> {
            if (beside.isPresent()) beside.get().check(setting, value);
            else lookAt(window).check(setting, value);
            return null;
        });
    }

    /** Why a button cannot be pressed here right now, in words; empty when it can. */
    public Optional<String> missingButton(String window, String button) {
        return reason(() -> {
            String id = panelId(window);
            requireOperable(id);
            if (!button.strip().equalsIgnoreCase(REFRESH)) allowed(id, button);
            return null;
        });
    }

    /** Why a row cannot be selected right now, in words; empty when it can. */
    public Optional<String> missingRow(String window, String row, String table) {
        return reason(() -> {
            String id = panelId(window);
            requireOperable(id);
            look(id).checkRow(row, text(table));
            return null;
        });
    }

    private Optional<String> reason(Callable<?> looking) {
        try {
            onFx(looking);
            return Optional.empty();
        } catch (IllegalArgumentException missing) {
            return Optional.of(missing.getMessage());
        }
    }

    /** What is simply not there while the window is closed. */
    private static <T> Optional<T> quietly(Callable<Optional<T>> looking) {
        try {
            return onFx(looking);
        } catch (IllegalArgumentException notOpen) {
            return Optional.empty();
        }
    }

    // ── For the tools beside it ────────────────────────────────

    private void requireOperable(String id) {
        PanelState state = state(id).panel(id).orElseThrow();
        if (operable(state.kind())) return;
        throw new IllegalArgumentException("Das Fenster „" + state.label() + "“ zeigt ein Berater nur. "
                + "Ausfüllen oder bedienen kann er es nicht.");
    }

    static Optional<PanelKind> kind(String text) {
        String wanted = text == null ? "" : text.strip();
        for (PanelKind kind : PanelKind.values()) {
            if (kind.id().equalsIgnoreCase(wanted) || kind.label().equalsIgnoreCase(wanted)) return Optional.of(kind);
        }
        return Optional.empty();
    }

    /** The id of the window meant: its id, or its kind; of several of that kind the one in front is meant. */
    String panelId(String text) {
        guided(text).ifPresent(beside -> {
            throw new IllegalArgumentException("In „" + beside.title() + "“ stellt nur der Nutzer selbst etwas ein; zeig ihm die Stelle mit view_point, "
                    + "in view_steps mit user.");
        });
        return onFx(() -> {
            String wanted = text == null ? "" : text.strip();
            List<PanelState> windows = windows();
            if (windows.stream().anyMatch(panel -> panel.panelId().equals(wanted))) return wanted;
            Optional<PanelKind> kind = kind(wanted);
            List<PanelState> ofKind = kind.isEmpty() ? List.of() : windows.stream().filter(panel -> panel.shows(kind.get())).toList();
            if (ofKind.size() == 1) return ofKind.get(0).panelId();
            Optional<String> front = inFront(ofKind);
            if (front.isPresent()) return front.get();
            String open = String.join(", ", windows.stream().map(panel -> panel.panelId() + " (" + panel.label() + ")").toList());
            if (ofKind.size() > 1) throw new IllegalArgumentException("Es sind mehrere Fenster „" + kind.get().label()
                    + "“ offen und keines davon zu sehen. Nimm die Id: " + open + ".");
            throw new IllegalArgumentException("Kein offenes Fenster heißt „" + wanted + "“. Offen sind: " + (open.isEmpty() ? "keine" : open)
                    + ". view_open öffnet eines.");
        });
    }

    WorkspacePanel panel(String id) {
        var registry = host.of(id).registry();
        return registry.existing(id).orElseGet(() -> registry.panel(registry.state(id)));
    }

    /** The window or the main window, by whatever name. On the JavaFX thread. */
    private Look lookAt(String window) {
        return program(window) ? lookAtProgram() : look(panelId(window));
    }

    /** What a window shows right now. On the JavaFX thread. */
    Look look(String id) {
        PanelState state = state(id).panel(id).orElseThrow();
        WorkspacePanel panel = panel(id);
        List<Node> roots = new ArrayList<>();
        // First what stands first in the title: how the window is linked and which instrument it shows.
        if (panel.titleLead() != null && panel.titleLead().getScene() != null) roots.add(panel.titleLead());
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
        // A button for which the bar has no room is still the window's: it is pointed at in the menu.
        PanelReader frame = bar == null ? null : new PanelReader(Stream.concat(Stream.of(bar), PanelHeader.buttonsInMenu(bar).stream()).toList(), roots::contains);
        DockWidget window = host.of(id).panels().widget(id);
        List<MenuItem> menu = window != null ? window.options() : bar instanceof PanelHeader header ? header.options() : panel.options();
        return new Look(state.label(), operable(state.kind()), new PanelReader(roots), frame, panel.presentable(), menu);
    }

    /** The bar with title and buttons of the window around a panel, or null while the panel is not on screen. */
    private static Node titleBar(Node content) {
        Node frame = frame(content);
        return frame == null ? null : frame.lookup(frame instanceof DockWidget ? ".panel-header" : ".tool-header");
    }

    /** The window around a panel or something in it, or null while it is not on screen. */
    static Node frame(Node content) {
        for (Node at = content.getParent(); at != null; at = at.getParent()) {
            if (at instanceof DockWidget || at.getStyleClass().contains("tool-window")) return at;
        }
        return null;
    }

    /** Where a window the user sees lies in this scene; null when it is not in it. On the JavaFX thread. */
    Bounds place(String window, Scene scene) {
        if (guided(window).isPresent()) return null;
        Node frame = window(window).map(id -> frame(panel(id).node())).orElse(null);
        return frame == null || frame.getScene() != scene ? null : frame.localToScene(frame.getLayoutBounds());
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

    /** The middle of the desk while no window stands there, in the main window's scene; null while there is one. On the JavaFX thread. */
    Bounds emptyDesk() {
        WorkspaceState state = perspectives.active().state();
        if (host.getScene() == null || state.panels().stream().anyMatch(panel ->
                state.inCenter(panel.panelId()) && !panel.minimized() && !panel.undocked())) return null;
        PanelHost desk = host.active().panels();
        return desk.localToScene(desk.getLayoutBounds());
    }

    /** The main window's scene. On the JavaFX thread. */
    Scene scene() {
        return host.getScene();
    }

    /** The scene a window lies in: its own for one beside the desk while it is open, the main window's for all others. */
    Scene scene(String window) {
        return guided(window).map(GuidedWindow::scene).orElseGet(this::scene);
    }

    private static boolean hitsOpen() {
        return Window.getWindows().stream().anyMatch(Stagehand::hits);
    }

    /** Whether this is the open list of hits below a search field. On the JavaFX thread. */
    static boolean hits(Window window) {
        return window instanceof Popup popup && popup.isShowing()
                && popup.getContent().stream().anyMatch(part -> part.getStyleClass().contains("search-popup"));
    }

    /** Whether a menu is open right now, e.g. because the last thing pointed at is in it. */
    static boolean menuOpen() {
        return onFx(() -> Window.getWindows().stream().anyMatch(window -> window instanceof ContextMenu menu && menu.isShowing()));
    }

    static boolean program(String window) {
        String wanted = window == null ? "" : window.strip().toLowerCase(Locale.ROOT);
        return wanted.equals(PROGRAM) || wanted.equals("program") || wanted.equals("main") || wanted.equals("hauptfenster") || wanted.equals("aitrader");
    }

    static boolean onScreen(WorkspaceState state, PanelState panel) {
        return state.inCenter(panel.panelId()) ? !panel.minimized() : state.tools().isOpen(panel.panelId());
    }

    /** How far in front a window of the middle lies; the side bars lie behind them all, and one on another screen counts while the user works in it. */
    private int height(String id) {
        PerspectiveView desk = host.of(id);
        DockWidget window = desk.panels().widget(id);
        if (window != null && window.isUndocked()) return window.isWindowFocused() ? Integer.MAX_VALUE : 0;
        return window == null || window.getParent() == null ? -1 : window.getParent().getChildrenUnmodifiable().indexOf(window);
    }

    void toFront(String id) {
        leaveGuided();
        WorkspaceState state = onFx(() -> state(id));
        PanelState panel = state.panel(id).orElseThrow();
        if (state.inCenter(id)) {
            if (panel.minimized()) done(new WorkspaceCommand.MinimizePanel(id, false));
            done(new WorkspaceCommand.FocusPanel(id));
        } else if (!state.tools().isOpen(id)) {
            done(new WorkspaceCommand.ShowTool(id, true));
        }
    }

    /** Waits a moment for a window that is still fetching what it shows, e.g. a chart just opened. */
    void settle(String id) {
        settle(id, FETCHED);
    }

    /** @param most so long at most, in milliseconds */
    void settle(String id, long most) {
        if (Platform.isFxApplicationThread()) return;
        long deadline = System.currentTimeMillis() + most;
        boolean waited = false;
        while (System.currentTimeMillis() < deadline) {
            Boolean loading = onFx(() -> {
                if (state(id).panel(id).isEmpty()) return null;
                WorkspacePanel panel = panel(id);
                Presentable presentable = panel.presentable();
                return presentable != null && presentable.loading() || new PanelReader(List.of(panel.node())).loading();
            });
            if (loading == null || !loading) break;
            waited = true;
            pause(150);
        }
        // What is computed from the fetched data, e.g. the patterns, follows a moment later.
        if (waited && most >= FETCHED) pause(700);
    }

    /**
     * A window in the middle may hang over the edge of the desk. What is pointed at must be seen, so the
     * window moves in by as much as it takes; its size stays.
     */
    private void bringIn(String id) {
        // The mark just set is laid out first, e.g. a card that opened.
        pause(120);
        PanelBounds moved = onFx(() -> {
            Node target = Spotlight.get().target();
            if (target == null) return null;
            target.getScene().getRoot().applyCss();
            target.getScene().getRoot().layout();
            Spotlight.get().place();
            Bounds wanted = Spotlight.get().wanted();
            PanelState state = state(id).panel(id).orElse(null);
            if (wanted == null || state == null || state.maximized() || state.undocked()) return null;
            Node window = null;
            Node desk = null;
            for (Node at = target; at != null; at = at.getParent()) {
                if (at instanceof PanelHost) {
                    desk = at;
                    break;
                }
                window = at;
            }
            if (desk == null || window == null) return null;
            Bounds box = desk.localToScene(desk.getLayoutBounds());
            Bounds whole = window.localToScene(window.getLayoutBounds());
            double margin = 8;
            // Only a window that sticks out has to come in; what is cut off in one that fits, its own size cuts off.
            double dx = within(whole.getMinX(), whole.getMaxX(), box.getMinX(), box.getMaxX()) ? 0
                    : shift(wanted.getMinX(), wanted.getMaxX(), box.getMinX() + margin, box.getMaxX() - margin);
            double dy = within(whole.getMinY(), whole.getMaxY(), box.getMinY(), box.getMaxY()) ? 0
                    : shift(wanted.getMinY(), wanted.getMaxY(), box.getMinY() + margin, box.getMaxY() - margin);
            if (dx == 0 && dy == 0) return null;
            // Where the window stands right now: the stored place may be a share of the area.
            Bounds now = window.getLayoutBounds();
            return new PanelBounds(window.getLayoutX() + dx, window.getLayoutY() + dy, now.getWidth(), now.getHeight(),
                    desk.getLayoutBounds().getWidth(), desk.getLayoutBounds().getHeight());
        });
        if (moved != null) done(new WorkspaceCommand.MovePanel(id, moved));
    }

    private static boolean within(double from, double to, double low, double high) {
        return from >= low - 1 && to <= high + 1;
    }

    /** How far a span must move to lie inside the limits; its start wins where it is longer than they are. */
    private static double shift(double from, double to, double low, double high) {
        double by = 0;
        if (to > high) by = high - to;
        if (from + by < low) by = low - from;
        return Math.abs(by) < 1 ? 0 : by;
    }

    // ── Threads ────────────────────────────────────────────────

    /** What waits for the windows must not be called by the thread that draws them. */
    private static void off() {
        if (Platform.isFxApplicationThread()) throw new IllegalStateException("Nicht auf dem JavaFX-Thread aufrufen.");
    }

    private CommandResult done(WorkspaceCommand command) {
        CommandResult result = wait(perspectives.execute(command));
        if (!result.ok()) throw new IllegalStateException(result.message().isBlank() ? "Das hat das Programm abgelehnt." : result.message());
        return result;
    }

    /** Runs on the JavaFX thread and waits for the result; tools are called from server threads. */
    static <T> T onFx(Callable<T> task) {
        CompletableFuture<T> result = new CompletableFuture<>();
        Runnable run = () -> {
            try {
                result.complete(task.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        };
        if (Platform.isFxApplicationThread()) run.run();
        else Platform.runLater(run);
        return wait(result);
    }

    private static <T> T wait(CompletableFuture<T> result) {
        try {
            return result.get(PATIENCE, TimeUnit.SECONDS);
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof RuntimeException said) throw said;
            if (failure.getCause() instanceof Error broken) throw broken;
            throw new IllegalStateException(failure.getCause());
        } catch (TimeoutException slow) {
            throw new IllegalStateException("Die Oberfläche antwortet gerade nicht.");
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new CancellationException("abgebrochen");
        }
    }

    static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new CancellationException("abgebrochen");
        }
    }

    private static String text(String maybe) {
        return maybe == null ? "" : maybe;
    }
}
