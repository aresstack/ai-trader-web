package demo.ui.fx.research.school;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.school.ChartFigures;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.DemoMode;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.chart.DrawingLayer;
import demo.ui.fx.present.Move;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.finder.FinderDesk;
import demo.ui.fx.workspace.FxPerspectives;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The windows a lesson works in: a perspective of its own, so that the user's windows stay as they are. It turns what a
 * lesson does into the moves of a tour, remembers how every window was set, and puts everything back in the end. An
 * instruction or a term is shown among the user's own windows; then only what is set for showing it goes back.
 *
 * <p>Everything here runs on the lesson's own thread and waits for the windows.</p>
 */
final class LessonStage {
    static final String NAME = "Trading-Schule";
    /** Under these names the school notes the lesson's perspective and the one the user came from. */
    private static final String OWN = "stage", HOME = "stage.home";
    /** What everybody knows and every provider has. */
    private static final Map<Act.Example, String> USUAL = Map.of(
            Act.Example.SHARE, "DE0007164600", Act.Example.US_SHARE, "US0378331005", Act.Example.INDEX, "DE0008469008");
    private static final Map<Act.Example, String> DEMO = Map.of(
            Act.Example.SHARE, "DEMOA1", Act.Example.US_SHARE, "DEMOU1", Act.Example.INDEX, "Demo-Index 12");
    /** The search at the top, by the first words of its explanation. */
    private static final String SEARCH = "Name, Symbol, ISIN oder WKN";
    /** What is typed there: several companies begin like this, and only one has the number. */
    private static final Map<Act.Example, Map<Act.By, String>> TYPED = Map.of(
            Act.Example.SHARE, Map.of(Act.By.NAME, "Siem", Act.By.SYMBOL, "SIE", Act.By.WKN, "723610", Act.By.ISIN, "DE0007236101"),
            Act.Example.US_SHARE, Map.of(Act.By.NAME, "Appl", Act.By.SYMBOL, "AAPL", Act.By.WKN, "865985", Act.By.ISIN, "US0378331005"),
            Act.Example.INDEX, Map.of(Act.By.NAME, "DAX", Act.By.SYMBOL, "DAX", Act.By.WKN, "846900", Act.By.ISIN, "DE0008469008"));
    private static final Map<Act.Example, Map<Act.By, String>> TYPED_IN_DEMO = Map.of(
            Act.Example.SHARE, Map.of(Act.By.NAME, "Demo Ind", Act.By.SYMBOL, "DMA", Act.By.WKN, "DEMOA1", Act.By.ISIN, "DEMOA1"),
            Act.Example.US_SHARE, Map.of(Act.By.NAME, "Demo US", Act.By.SYMBOL, "DMU", Act.By.WKN, "DEMOU1", Act.By.ISIN, "DEMOU1"),
            Act.Example.INDEX, Map.of(Act.By.NAME, "Demo-Index", Act.By.SYMBOL, "Demo-Index", Act.By.WKN, "Demo-Index", Act.By.ISIN, "Demo-Index"));
    /** The windows orders are given and watched in. */
    private static final Set<String> ORDERS = Set.of("order", "orders");
    private static final Set<PanelKind> SEARCHES = Set.of(PanelKind.WARRANTS, PanelKind.CERTIFICATES);
    /** What the choice of the depot is called in every window that has it. */
    private static final String DEPOT = "Depot";
    /** The colour of the frame an advisor points with, so that what is drawn reads as pointing too. */
    private static final DrawingStyle STYLE = DrawingStyle.DEFAULT.withColour("#f5a623").withWidth(2);

    private final SchoolStore store;
    private final FxPerspectives perspectives;
    private final Stagehand hands;
    private final LessonGoals goals;
    private final boolean separate;
    /** What the steps themselves set, by window and setting. */
    private final Map<PanelKind, Set<String>> script = new HashMap<>();
    /** How the windows were set when the lesson first saw them, by their id. */
    private final Map<String, Map<String, String>> before = new LinkedHashMap<>();
    private final Map<Act.Draw, List<String>> drawn = new HashMap<>();
    /** Puts back what was changed besides settings, such as an indicator in a chart of the user's; on the JavaFX thread. */
    private final List<Runnable> undo = new ArrayList<>();
    /** Everything the steps type into the search at the top. */
    private final Set<String> searched = new HashSet<>();
    private final Instrument worksWith;
    /** Whether one of the steps is about the product search. */
    private boolean searches;
    /** Whether the lesson is about orders and is therefore given in the practice account. */
    private boolean orders;
    /** Turns the product search from what the user has said there to what the lesson says, and back; null while it is not shown. */
    private Runnable search;
    private boolean searching;
    private String home;
    private String own;

    /**
     * @param separate whether the steps are shown in a perspective of their own
     * @param steps    everything that will be shown, to know what is going to be set
     */
    LessonStage(SchoolStore store, FxPerspectives perspectives, Stagehand hands, LessonGoals goals, boolean separate, List<LessonStep> steps) {
        this.store = store;
        this.perspectives = perspectives;
        this.hands = hands;
        this.goals = goals;
        this.separate = separate;
        worksWith = Fx.call(() -> perspectives.active().focusSelection()).map(Selection::instrument).orElse(null);
        for (LessonStep step : steps) {
            if (step instanceof LessonStep.Say say) say.acts().forEach(this::note);
            if (step instanceof LessonStep.Task task) {
                task.shown().forEach(this::note);
                if (task.goal() instanceof Goal.Setting goal) note(new Act.Put(goal.window(), goal.setting(), goal.value()));
                orders |= task.goal() instanceof Goal.PracticeOrder || task.goal() instanceof Goal.Opened opened && ORDERS.contains(opened.window().toLowerCase());
            }
        }
    }

    private void note(Act act) {
        // Also what only points into the ticket: a button of the product search has filled it in and chosen the practice account.
        orders |= ORDERS.contains(act.window().toLowerCase());
        searches |= kind(act.window()).filter(SEARCHES::contains).isPresent();
        if (act instanceof Act.Search search) searched.add(typed(search));
        if (act instanceof Act.Put put) kind(put.window()).ifPresent(kind -> script.computeIfAbsent(kind.window(), some -> new HashSet<>()).add(put.setting().toLowerCase()));
    }

    static Optional<PanelKind> kind(String window) {
        for (PanelKind kind : PanelKind.values()) if (kind.id().equalsIgnoreCase(window)) return Optional.of(kind);
        return Optional.empty();
    }

    // ── Coming and going ───────────────────────────────────────

    /** Opens the lesson's own perspective; what the user has open stays in theirs just as it is. */
    void enter() {
        borrow();
        if (!separate) return;
        back();
        home = Fx.call(perspectives::activeId);
        // Apart from the user's own: what a lesson shows does not come along into them.
        CommandResult created = execute(new WorkspaceCommand.CreatePerspective(NAME, null, true));
        if (!created.ok()) throw new IllegalStateException(created.message());
        own = created.reference();
        // Known to the next start of the program, should this one end in the middle of the lesson.
        store.note(HOME, home);
        store.note(OWN, own);
        waitFor(own);
    }

    /** Takes a perspective that is there already and stays when the lesson leaves it: for many lessons in a row. */
    void enter(String perspective) {
        borrow();
        own = perspective;
        comeBack();
        back();
    }

    /**
     * What is said in the product search belongs to the whole program. A lesson begins it anew and leaves the user's own alone.
     * An instruction goes on with what the user has said, but shows it in the suggestions, whichever view the user has open.
     */
    private void borrow() {
        if (!separate && !searches) return;
        goals.finder().ifPresent(finder -> {
            search = Fx.call(() -> finder.rehearse(separate));
            searching = true;
        });
    }

    /** @param lesson whether what the lesson says there applies from now on, or what the user has said */
    private void search(boolean lesson) {
        if (search == null || searching == lesson) return;
        searching = lesson;
        Fx.run(search);
    }

    /** The lesson's perspective; null while the steps are shown among the user's own windows. */
    String own() {
        return own;
    }

    /** Comes back to the lesson's perspective when the user has been elsewhere. */
    void comeBack() {
        if (own == null || Fx.call(perspectives::activeId).equals(own)) return;
        execute(new WorkspaceCommand.ActivatePerspective(own));
        waitFor(own);
    }

    /** The user goes to their own windows in the middle of the lesson: there it is their own depot, and what they said themselves. */
    void away() {
        goals.depot().ifPresent(depot -> depot.giveBack(store));
        search(false);
    }

    /** The lesson's windows are in front, and those of a lesson about orders show the practice account. */
    void back() {
        if (orders) goals.depot().ifPresent(depot -> depot.take(store));
        search(true);
    }

    /** Whether the lesson's perspective is still there; the user may have closed it. */
    boolean there() {
        return own == null || open(own);
    }

    /** Puts everything back as it was and returns to where the user came from, or leaves them where they went. */
    void leave() {
        endSearch();
        away();
        if (own == null) {
            restore();
            erase();
            return;
        }
        try {
            if (!open(own)) return;
            String now = Fx.call(perspectives::activeId);
            comeBack();
            restore();
            erase();
            // Not one of this lesson's own.
            if (home == null) return;
            String back = !now.equals(own) ? now : home;
            if (open(back)) {
                execute(new WorkspaceCommand.ActivatePerspective(back));
                waitFor(back);
            }
            execute(new WorkspaceCommand.ClosePerspective(own));
        } finally {
            store.note(OWN, null);
            store.note(HOME, null);
        }
    }

    /** Closes the perspective of a lesson the end of the program cut off. On the JavaFX thread. */
    static void tidy(SchoolStore store, FxPerspectives perspectives) {
        String own = store.noted(OWN, ""), home = store.noted(HOME, "");
        if (own.isEmpty()) return;
        store.note(OWN, null);
        store.note(HOME, null);
        List<String> open = perspectives.tabs().stream().map(FxPerspectives.Tab::id).toList();
        if (!open.contains(own) || open.size() < 2) return;
        if (own.equals(perspectives.activeId()) && open.contains(home)) perspectives.execute(new WorkspaceCommand.ActivatePerspective(home));
        perspectives.execute(new WorkspaceCommand.ClosePerspective(own));
    }

    private boolean open(String perspective) {
        return Fx.call(() -> perspectives.tabs().stream().anyMatch(tab -> tab.id().equals(perspective)));
    }

    private CommandResult execute(WorkspaceCommand command) {
        try {
            return Fx.call(() -> perspectives.execute(command)).get(20, TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new CancellationException("abgebrochen");
        } catch (ExecutionException | TimeoutException failed) {
            throw new IllegalStateException("Die Perspektive ließ sich nicht wechseln.", failed);
        }
    }

    private void waitFor(String perspective) {
        for (int i = 0; i < 100 && !Fx.call(() -> perspective.equals(perspectives.activeId())); i++) pause(50);
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new CancellationException("abgebrochen");
        }
    }

    // ── As it was before ───────────────────────────────────────

    /**
     * Remembers how those windows are set that were not there the last time, as far as the steps set something in them. What
     * a window sets by itself while it is being built is nobody's change, and one the lesson does not touch is not even
     * asked: a closed one would be built for that. Call it before something is changed.
     */
    void look() {
        List<PanelState> panels = Fx.call(() -> perspectives.active().state().panels());
        for (PanelState panel : panels) {
            Set<String> scripted = script.getOrDefault(panel.kind(), Set.of());
            if (scripted.isEmpty() || before.containsKey(panel.panelId())) continue;
            Map<String, String> settings = new LinkedHashMap<>(hands.settings(panel.panelId()));
            settings.keySet().removeIf(name -> !scripted.contains(name.toLowerCase()));
            // The depot is lent and given back for all windows at once.
            if (separate && orders) settings.remove(DEPOT);
            if (search != null && SEARCHES.contains(panel.kind())) settings.keySet().removeAll(FinderDesk.SETTINGS);
            before.put(panel.panelId(), settings);
        }
    }

    /**
     * Fills in the ticket of a practice order the user was asked for and frames the button; sending it stays with them.
     *
     * @return whether it could be filled in
     */
    boolean fill(Goal.PracticeOrder order) {
        if (goals.depot().isEmpty() || !goals.depot().get().fill(order, security(new Act.Open("chart", Act.Example.SHARE)))) return false;
        hands.make(Move.point("order", "Übungsorder senden"), true);
        return true;
    }

    private void restore() {
        List<String> windows = new ArrayList<>(before.keySet());
        Collections.reverse(windows);
        for (String window : windows) {
            Set<String> tried = new HashSet<>();
            // Some settings can only be put back once others are.
            for (int round = 0; round < 4 && restore(window, tried); round++) pause(60);
        }
    }

    /**
     * @param tried what was put back without success, so that it is not tried in vain again
     * @return whether something was changed
     */
    private boolean restore(String window, Set<String> tried) {
        PanelKind kind = Fx.call(() -> perspectives.active().state().panel(window).map(PanelState::kind).orElse(null));
        if (kind == null) return false;
        Map<String, String> is = hands.settings(window);
        List<String> different = new ArrayList<>();
        before.get(window).forEach((name, value) -> {
            if (is.containsKey(name) && !is.get(name).equals(value)) different.add(name);
        });
        // Of switches that exclude each other the one that was on goes first and takes the others with it.
        different.sort(java.util.Comparator.comparing(name -> before.get(window).get(name).equals("aus")));
        boolean changed = false;
        for (String name : different) {
            String value = before.get(window).get(name);
            List<String> options = hands.options(window, name);
            // Nothing was chosen yet when it was looked at, and nothing cannot be chosen.
            if (value.isEmpty() && !options.isEmpty() || !tried.add(name + "=" + is.get(name))) continue;
            try {
                Set<String> shall = chosen(value, options), are = chosen(is.get(name), options);
                if (!options.isEmpty() && (are.size() > 1 || shall.size() != 1)) {
                    // A menu with several choices: each one is switched on its own.
                    for (String option : options) if (shall.contains(option) != are.contains(option)) hands.putBack(window, name, option);
                } else {
                    hands.putBack(window, name, value);
                }
                changed = true;
            } catch (IllegalArgumentException notToBeHadAnyMore) {
                // e.g. a choice the window offers no longer
            }
        }
        return changed;
    }

    private static Set<String> chosen(String value, List<String> options) {
        if (options.contains(value)) return Set.of(value);
        Set<String> chosen = new HashSet<>(List.of(value.split(", ")));
        chosen.retainAll(options);
        return chosen;
    }

    /** Takes away what the lesson has drawn and what the user has drawn because the lesson asked them to. */
    private void erase() {
        Set<String> ids = new HashSet<>(goals.practised());
        drawn.values().forEach(ids::addAll);
        Fx.run(() -> {
            if (!ids.isEmpty()) goals.charts().forEach(chart -> chart.drawings().remove(ids));
            // The lesson's own charts go with their perspective.
            if (!separate) for (int i = undo.size() - 1; i >= 0; i--) undo.get(i).run();
            undo.clear();
        });
    }

    // ── What a lesson does ─────────────────────────────────────

    /** What the tour does for an act. */
    Move move(Act act) {
        return switch (act) {
            case Act.Open open -> Move.open(open.window(), security(open));
            case Act.Close close -> Move.close(close.window());
            case Act.Put put -> Move.set(put.window(), put.setting(), put.value());
            case Act.Search search -> Move.set(search.window(), SEARCH, typed(search));
            case Act.Point point -> Move.point(point.window(), point.target(), point.table());
            case Act.Select select -> Move.select(select.window(), select.row(), select.table());
            case Act.Press press -> Move.press(press.window(), press.button());
            case Act.Draw draw -> Move.run("In den Chart zeichnen", () -> {
                draw(draw);
                return null;
            });
            case Act.Indicator indicator -> Move.run("Den Indikator zeigen", () -> {
                show(indicator);
                return null;
            });
        };
    }

    private static String typed(Act.Search search) {
        return search.example() == null ? search.text() : (DemoMode.active() ? TYPED_IN_DEMO : TYPED).get(search.example()).get(search.by());
    }

    /** Whether a step types into the search at the top. */
    static boolean searches(Move move) {
        return move instanceof Move.Set set && set.setting().equals(SEARCH);
    }

    /** What was typed into the search at the top goes with the step it belongs to. What the user writes there is theirs. */
    void endSearch() {
        if (searched.isEmpty()) return;
        // The step may have ended in the middle of a word.
        hands.value(Act.MAIN, SEARCH).filter(now -> !now.isEmpty() && searched.stream().anyMatch(text -> text.startsWith(now)))
                .ifPresent(ours -> hands.putBack(Act.MAIN, SEARCH, ""));
    }

    /** Frames where the user can do a task; null when it names no place. */
    Move place(LessonStep.Task task) {
        Act.Point place = task.place();
        if (task.goal() instanceof Goal.Setting setting && !setting.anyChange() && place != null && place.target().equals(setting.setting())) {
            // Some choices have a button of their own beside the menu, as the time spans of a chart do.
            if (hands.window(setting.window()).filter(window -> hands.hasButton(window, setting.value())).isPresent()) return Move.point(setting.window(), setting.value());
        }
        if (place == null) return null;
        return move(place);
    }

    /** What the window shall show, as one would type it into the search; empty for whatever it shows by itself. */
    private String security(Act.Open open) {
        boolean bound = kind(open.window()).map(PanelKind::instrumentBound).orElse(false);
        // Among the user's own windows the one that is there shows what the user works with.
        if (!bound || !separate && open.example() == null) return "";
        SecurityForm form = SecurityForm.of(worksWith);
        String known = worksWith == null ? "" : !worksWith.isin().isEmpty() ? worksWith.isin() : worksWith.wkn();
        boolean american = known.startsWith("US") || worksWith != null && worksWith.currency().equalsIgnoreCase("USD");
        boolean fits = !known.isEmpty() && switch (open.example()) {
            case null -> form == SecurityForm.STOCK || form == SecurityForm.INDEX;
            case SHARE -> form == SecurityForm.STOCK && !american;
            case US_SHARE -> form == SecurityForm.STOCK && american;
            case INDEX -> form == SecurityForm.INDEX;
        };
        if (fits) return known;
        return (DemoMode.active() ? DEMO : USUAL).get(open.example() == null ? Act.Example.SHARE : open.example());
    }

    /**
     * Leaves the user something to do: what they shall open is closed, what they shall set stands otherwise, what they
     * shall show is hidden. Among their own windows nothing is touched for that.
     */
    void prepare(Goal goal) {
        // What was pointed at before has nothing to do with the task.
        hands.unpoint();
        if (own == null) return;
        switch (goal) {
            case Goal.Opened opened -> {
                for (int i = 0; i < 5; i++) {
                    Optional<String> window = hands.window(opened.window());
                    if (window.isEmpty()) return;
                    hands.putAway(window.get());
                }
            }
            case Goal.Setting setting when !setting.anyChange() && goals.reached(setting) -> {
                String window = hands.window(setting.window()).orElseThrow();
                hands.options(window, setting.setting()).stream().filter(option -> !LessonGoals.same(option, setting.value()))
                        .findFirst().ifPresent(other -> hands.set(window, setting.setting(), other));
            }
            case Goal.IndicatorShown indicator -> Fx.run(() -> goals.charts().forEach(chart ->
                    LessonGoals.shown(chart, indicator.name()).ifPresent(spec -> chart.setIndicatorHidden(spec, true))));
            case Goal.Selected selected -> hands.window(selected.window()).ifPresent(window -> hands.unselect(window, selected.table()));
            case null, default -> {
                // Something new has to appear, whatever is there already.
            }
        }
    }

    // ── In a chart ─────────────────────────────────────────────

    private HistoricalChartView chart(String window) {
        return hands.window(window).flatMap(hands::chart).orElseThrow(() -> new IllegalArgumentException("Es ist kein Chart zu sehen."));
    }

    private void show(Act.Indicator act) {
        Fx.run(() -> {
            HistoricalChartView chart = chart(act.window());
            IndicatorType type = LessonGoals.indicator(act.name())
                    .orElseThrow(() -> new IllegalArgumentException("Einen Indikator „" + act.name() + "“ gibt es nicht."));
            List<IndicatorSpec> same = chart.indicators().stream().filter(spec -> spec.type() == type).toList();
            if (act.show()) {
                if (same.stream().anyMatch(spec -> !chart.isIndicatorHidden(spec))) return;
                IndicatorSpec spec = same.isEmpty() ? new IndicatorSpec(type, Map.of()) : same.get(0);
                chart.showIndicator(spec);
                undo.add(() -> chart.setIndicatorHidden(spec, true));
                return;
            }
            for (IndicatorSpec spec : same) {
                if (chart.isIndicatorHidden(spec)) continue;
                chart.setIndicatorHidden(spec, true);
                undo.add(() -> chart.setIndicatorHidden(spec, false));
            }
        });
    }

    private void draw(Act.Draw act) {
        Fx.run(() -> {
            // Shown once more after going back, it is there already.
            if (drawn.containsKey(act)) return;
            HistoricalChartView chart = chart(act.window());
            ChartProjection projection = chart.chart().projection();
            ChartFigures.Place place = projection == null ? null : ChartFigures.find(act.figure(), chart.chart().visibleCandles()).orElse(null);
            if (place == null) throw new IllegalArgumentException("In diesem Chart ist gerade kein Platz für „" + act.figure().word() + "“.");
            List<Drawing> drawings = drawings(act, place, projection);
            drawings.forEach(chart.drawings()::add);
            drawn.put(act, drawings.stream().map(Drawing::id).toList());
            chart.chart().refresh();
        });
    }

    private static List<Drawing> drawings(Act.Draw act, ChartFigures.Place place, ChartProjection at) {
        List<Drawing> drawings = new ArrayList<>();
        double x = at.x(place.from().time()), y = at.y(place.from().price());
        // Roughly: what does not fit to the right of its place moves to the left.
        double wide = act.text().length() * 6.2;
        switch (place.shape()) {
            case LEVEL -> {
                drawings.add(drawing("horizontal-line", List.of(point(place.from()))));
                // Below a support and above everything else there are no candles in the way.
                x = at.left() + 78;
                y += act.figure() == Act.Figure.SUPPORT ? 14 : -5;
            }
            case LINE -> {
                drawings.add(drawing("trend-line", List.of(point(place.from()), point(place.to()))).withAttribute("extend", "right"));
                boolean rising = place.to().price() >= place.from().price();
                x = (x + at.x(place.to().time())) / 2;
                y = (y + at.y(place.to().price())) / 2 + (rising ? 26 : -18);
            }
            case CANDLE -> {
                double bottom = at.y(place.to().price());
                // The newest one lies at the edge; the frame is closed there too.
                drawings.add(drawing("rectangle", List.of(at.point(x - 9, y - 8), at.point(Math.min(x + 9, at.right() - 2), bottom + 8))));
                x -= wide / 2;
                y = y - 15 > at.top() + 12 ? y - 15 : bottom + 22;
            }
        }
        if (!act.text().isEmpty()) {
            x = Math.max(at.left() + 4, Math.min(x, at.right() - wide - 6));
            y = Math.max(at.top() + 12, Math.min(y, at.bottom() - 4));
            drawings.add(drawing("text", List.of(at.point(x, y))).withAttribute("text", act.text()));
        }
        return drawings;
    }

    private static Drawing drawing(String tool, List<ChartPoint> anchors) {
        return Drawing.create(tool, anchors, STYLE).withAttribute(DrawingLayer.AUTHOR, DrawingLayer.ADVISOR)
                .withAttribute(DrawingLayer.PASSING, "true");
    }

    private static ChartPoint point(ChartFigures.Spot spot) {
        return new ChartPoint(spot.time(), spot.price());
    }
}
