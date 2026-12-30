package demo.ui.fx.research.school;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.school.Goal;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.chart.DrawingLayer;
import demo.ui.fx.present.Narrator;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.finder.FinderDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * Sees in the running program whether the user has done what a task asks for. How they got there does not matter:
 * only what is there now is looked at.
 */
final class LessonGoals {
    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final Stagehand hands;
    private final Optional<LessonDepot> depot;
    private final Set<String> practised = ConcurrentHashMap.newKeySet();

    LessonGoals(DesktopContext context, FxPerspectives perspectives, Stagehand hands) {
        this.context = context;
        this.perspectives = perspectives;
        this.hands = hands;
        depot = LessonDepot.of(context);
    }

    /** The search for warrants and certificates; empty when the program has none. */
    Optional<FinderDesk> finder() {
        return context.research().find(FinderDesk.class);
    }

    /** Where orders are practised; empty without a practice account. */
    Optional<LessonDepot> depot() {
        return depot;
    }

    /** One goal, asked again and again while the user is at it. Not on the JavaFX thread. */
    final class Watch implements BooleanSupplier {
        private final Goal goal;
        private final long reading;
        private boolean again;
        private volatile Object before;
        private long begun;
        private Object typed;
        private long typedAt;

        private Watch(Goal goal, long reading) {
            this.goal = goal;
            this.reading = reading;
        }

        /** The step begins, for the first time or once more. */
        void begin() {
            again = before != null;
            before = null;
            typed = null;
        }

        /** Everything is ready for the user: whatever they do from here on counts. */
        void look() {
            if (before != null) return;
            before = stand(goal);
            begun = System.nanoTime();
        }

        boolean looking() {
            return before != null;
        }

        @Override public boolean getAsBoolean() {
            look();
            Object now = stand(goal);
            if (now instanceof Boolean reached) {
                if (!reached) before = false;
                if (!reached || before.equals(false)) return reached;
                // It stood so from the start. Whoever has come back to the step wants to stay at it; the first time the
                // lesson goes on by itself, but not before the task could be read.
                return !again && System.nanoTime() - begun > reading * 1_000_000;
            }
            if (now instanceof Set<?> things) {
                if (((Set<?>) before).containsAll(things)) {
                    // What the user has taken away and puts back again counts.
                    before = things;
                    return false;
                }
                if (goal instanceof Goal.Drawn) things.stream().filter(id -> !((Set<?>) before).contains(id)).forEach(id -> practised.add((String) id));
                return true;
            }
            if (now instanceof Picked picked) {
                // In a list that drives other windows one click only marks a row: there the double click counts.
                if (picked.picks() >= 0) return passedOn(picked);
                if (picked.number() == 0) return false;
                if (picked.number() != ((Picked) before).number() && !picked.what().equals(((Picked) before).what())) return true;
                // The same row, perhaps at another place because the table was sorted anew.
                if (picked.what().equals(((Picked) before).what())) before = picked;
                return false;
            }
            if (now.equals(before) || now.equals("")) return false;
            return !(goal instanceof Goal.Setting setting) || typedOut(setting, now);
        }

        private boolean passedOn(Picked now) {
            int then = ((Picked) before).picks();
            if (then >= 0 && now.picks() > then) return true;
            // A list that was not there yet or was drawn anew has begun to count from the start.
            before = now;
            return false;
        }

        /** Whoever types into a field is through once they pause; a choice counts at once. */
        private boolean typedOut(Goal.Setting setting, Object now) {
            if (!now.equals(typed)) {
                typed = now;
                typedAt = System.nanoTime();
            }
            return System.nanoTime() - typedAt > 1_200_000_000L
                    || !window(setting.window()).map(id -> hands.options(id, setting.setting())).orElse(List.of()).isEmpty();
        }
    }

    /** @param task what the user is told to do; read before a goal counts that is reached from the start */
    Watch watch(Goal goal, String task) {
        return new Watch(goal, Narrator.readingTime(task));
    }

    /** The drawings made because a lesson asked for them; they go when it ends. */
    Set<String> practised() {
        return Set.copyOf(practised);
    }

    /** Whether the program can see this goal at all; otherwise the user says when they are done. */
    boolean visible(Goal goal) {
        return switch (goal) {
            case null -> false;
            case Goal.PracticeOrder order -> depot.isPresent();
            case Goal.AlarmSet alarm -> alerts().isPresent();
            default -> true;
        };
    }

    /**
     * How things stand with a goal: yes or no where a state is asked for, otherwise what is there, so that something
     * new is noticed.
     */
    private Object stand(Goal goal) {
        return switch (goal) {
            case Goal.Opened opened -> hands.window(opened.window()).isPresent();
            case Goal.Setting setting -> {
                Optional<String> window = window(setting.window());
                String value = window.flatMap(id -> hands.value(id, setting.setting())).orElse("");
                // A menu may call the choice by more than the button does: "Deine Werte (3)" and "Betrifft: Deine Werte".
                yield setting.anyChange() ? value : (Object) (same(value, setting.value())
                        || window.filter(id -> hands.stands(id, setting.setting(), setting.value())).isPresent());
            }
            case Goal.Selected selected -> {
                Optional<String> window = window(selected.window());
                Optional<Stagehand.Selected> row = window.flatMap(id -> hands.selectedRow(id, selected.table()));
                yield selected.row().isEmpty() || selected.row().matches("\\d+")
                        ? Picked.of(row.orElse(null), window.map(id -> hands.picks(id, selected.table())).orElse(-1))
                        : (Object) row.map(chosen -> contains(String.join(" ", chosen.texts()), selected.row())).orElse(false);
            }
            case Goal.IndicatorShown indicator -> Fx.call(() -> charts().stream().anyMatch(chart -> shown(chart, indicator.name()).isPresent()));
            case Goal.Drawn drawn -> Fx.call(() -> drawings(drawn.tool()));
            case Goal.Watched watched -> watched();
            case Goal.AlarmSet alarm -> alarms();
            case Goal.PracticeOrder order -> practised(order);
        };
    }

    /**
     * What there is of a goal right now, whatever window it is in: something new in it means that the user has reached
     * the goal by themselves. Empty for a goal that says nothing about what they can do. On the JavaFX thread.
     */
    Set<String> things(Goal goal) {
        return switch (goal) {
            case Goal.Opened opened -> perspectives.active().state().panels().stream().filter(panel -> panel.kind().id().equalsIgnoreCase(opened.window()))
                    .map(PanelState::panelId).collect(Collectors.toSet());
            case Goal.IndicatorShown indicator -> perspectives.active().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                    .map(PanelState::panelId).filter(id -> hands.chart(id).flatMap(chart -> shown(chart, indicator.name())).isPresent()).collect(Collectors.toSet());
            case Goal.Drawn drawn -> drawings(drawn.tool());
            case Goal.Watched watched -> watched();
            case Goal.AlarmSet alarm -> alarms();
            case Goal.PracticeOrder order -> practised(order);
            case Goal.Setting setting -> Set.of();
            case Goal.Selected selected -> Set.of();
        };
    }

    /**
     * A selected row.
     *
     * @param number counted from 1; 0 for none
     * @param what   what stands in it, without the figures: they change while the same row is selected
     * @param picks  see {@link Stagehand#picks}
     */
    private record Picked(int number, String what, int picks) {
        static Picked of(Stagehand.Selected row, int picks) {
            if (row == null) return new Picked(0, "", picks);
            return new Picked(row.number(), String.join(" | ", row.texts().stream()
                    .filter(text -> !text.matches("[^\\p{L}\\d]*\\d[\\d.,: ]*\\P{L}*\\p{L}{0,4}\\.?")).toList()), picks);
        }
    }

    boolean reached(Goal goal) {
        return stand(goal) instanceof Boolean reached && reached;
    }

    /** Two ways of writing the same choice: "ab 3 Monate" and "Ab 3 Monate", "1.000" and "1000". */
    static boolean same(String one, String other) {
        return plain(one).equals(plain(other));
    }

    private static String plain(String text) {
        String plain = text.strip().toLowerCase(Locale.GERMAN).replace('\u00a0', ' ').replaceAll("\\s+", " ");
        return plain.matches("[0-9.,]+") ? plain.replace(".", "").replaceFirst(",0+$", "") : plain;
    }

    private static boolean contains(String text, String words) {
        return plain(text).contains(plain(words));
    }

    /** The window of this kind the user sees. */
    private Optional<String> window(String name) {
        return hands.window(name);
    }

    private Optional<AlertDesk> alerts() {
        return context.research().find(AlertDesk.class);
    }

    private Set<String> alarms() {
        return alerts().map(desk -> desk.all().stream().filter(alert -> alert.own() && !alert.proposed()).map(Alert::id).collect(Collectors.toSet())).orElse(Set.of());
    }

    private Set<String> practised(Goal.PracticeOrder wanted) {
        return depot.map(accounts -> accounts.orders(wanted)).orElse(Set.of());
    }

    private Set<String> watched() {
        Set<String> entries = new HashSet<>();
        for (var list : context.watchlists().all()) {
            list.entries().forEach(entry -> entries.add(list.id() + " " + entry.listing().id()));
        }
        return entries;
    }

    // ── In charts, on the JavaFX thread ────────────────────────

    /** The charts of the perspective on screen. */
    List<HistoricalChartView> charts() {
        List<HistoricalChartView> charts = new ArrayList<>();
        for (PanelState panel : perspectives.active().state().panels()) {
            if (panel.kind() == PanelKind.CHART) hands.chart(panel.panelId()).ifPresent(charts::add);
        }
        return charts;
    }

    /** The indicator of this name as far as it is to be seen in the chart. */
    static Optional<IndicatorSpec> shown(HistoricalChartView chart, String name) {
        Optional<IndicatorType> type = indicator(name);
        return chart.indicators().stream().filter(spec -> type.isPresent() && spec.type() == type.get() && !chart.isIndicatorHidden(spec)).findFirst();
    }

    static Optional<IndicatorType> indicator(String name) {
        for (IndicatorType type : IndicatorType.values()) {
            if (type.id().equalsIgnoreCase(name.strip()) || type.shortName().equalsIgnoreCase(name.strip()) || type.label().equalsIgnoreCase(name.strip())) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }

    private Set<String> drawings(String tool) {
        Set<String> drawn = new HashSet<>();
        for (HistoricalChartView chart : charts()) {
            chart.drawings().drawings().stream().filter(drawing -> !DrawingLayer.passing(drawing) && !DrawingLayer.byAdvisor(drawing))
                    .filter(drawing -> tool.isEmpty() || drawing.tool().equalsIgnoreCase(tool))
                    .forEach(drawing -> drawn.add(drawing.id()));
        }
        return drawn;
    }
}
