package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.events.EventDetails;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.ideas.IdeasDesk;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Leads from a line of the start page into the window it speaks of: the window comes to the front, and in it the very
 * thing the line was about is selected. Called on the JavaFX thread.
 *
 * <p>Charts are not piled up. One that shows the security already is brought to the front; otherwise the chart this
 * page opened before is used again, as long as the user has not put something else into it.
 */
final class TodayNavigator {
    /** So often a window that has just been opened is asked for the row; it may still be loading. */
    private static final int TRIES = 6;
    private static final long PAUSE = 600;

    private final Predicate<PanelKind> offered;
    private final ResearchServices services;
    private final Executor worker;
    private final FxWorkspace workspace;
    private final Depots depots;
    private String chart;
    private Instrument charted;

    /**
     * @param offered whether the program has a window of this kind already
     * @param depots  chooses the depot a line speaks of; null without any
     */
    TodayNavigator(Predicate<PanelKind> offered, ResearchServices services, Executor worker, FxWorkspace workspace, Depots depots) {
        this.offered = offered;
        this.services = services;
        this.worker = worker;
        this.workspace = workspace;
        this.depots = depots;
    }

    /** Where a click really leads: into the window meant, else into the chart of the security; empty when neither is there. */
    Optional<TodayTarget> reachable(TodayTarget target) {
        if (target == null) return Optional.empty();
        if (offered.test(target.window())) return Optional.of(target);
        return target.instrument() == null ? Optional.empty() : Optional.of(TodayTarget.chart(target.instrument(), target.listing()));
    }

    /** @param words what the line says; finds its row in a window that knows no ids */
    void go(TodayTarget target, String words) {
        reachable(target).ifPresent(place -> {
            if (place.window() == PanelKind.CHART && place.instrument() != null) chart(place.instrument(), place.listing());
            else window(place, words);
        });
    }

    // ── Charts ─────────────────────────────────────────────────

    private void chart(Instrument instrument, Listing venue) {
        Listing listing = venue != null && venue.instrumentId().equals(instrument.id()) ? venue : null;
        WorkspaceState state = workspace.state();
        Optional<PanelState> shows = state.panels().stream().filter(panel -> panel.kind() == PanelKind.CHART && shows(state, panel, instrument))
                .max(Comparator.comparing((PanelState panel) -> state.inCenter(panel.panelId()) && !panel.minimized()));
        if (shows.isPresent()) {
            front(shows.get().panelId());
            return;
        }
        Optional<PanelState> own = chart == null ? Optional.empty() : state.panel(chart).filter(panel -> !panel.linked() && shows(state, panel, charted));
        charted = instrument;
        if (own.isPresent()) {
            String id = own.get().panelId();
            done(WorkspaceCommand.AssignInstrument.of(id, instrument, listing), result -> front(id));
        } else {
            done(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, listing), id -> {
                chart = id;
                front(id);
            });
        }
    }

    private static boolean shows(WorkspaceState state, PanelState panel, Instrument instrument) {
        return instrument != null && state.selectionOf(panel.panelId()).map(selection -> same(selection.instrument(), instrument)).orElse(false);
    }

    private static boolean same(Instrument one, Instrument other) {
        return one != null && (one.id().equals(other.id()) || !one.isin().isBlank() && one.isin().equals(other.isin()));
    }

    // ── Other windows ──────────────────────────────────────────

    private void window(TodayTarget place, String words) {
        PanelKind kind = place.window();
        boolean there = workspace.state().panelOfKind(kind).isPresent();
        boolean depot = kind == PanelKind.PORTFOLIO || kind == PanelKind.ORDERS;
        if (depot && depots != null) depots.choose(place.reference());
        // The window of ideas knows its lines by the same names as the page.
        Optional<IdeasDesk> ideas = kind == PanelKind.IDEAS && !place.reference().isEmpty() ? services.find(IdeasDesk.class) : Optional.empty();
        ideas.ifPresent(desk -> desk.show(null, place.reference()));
        done(WorkspaceCommand.OpenPanel.of(kind), id -> {
            front(id);
            if (ideas.isPresent()) return;
            if (kind == PanelKind.NEWS && !place.reference().isEmpty()) {
                article(id, place.reference(), there);
            } else if (!depot && !place.reference().isEmpty() || place.instrument() != null) {
                select(id, row(place, words), there ? 2 : TRIES);
            }
        });
    }

    /** What the row of the thing says in its window. */
    private String row(TodayTarget place, String words) {
        if (place.window() != PanelKind.EVENT_CALENDAR) return words;
        return services.find(EventCalendar.class).flatMap(calendar -> calendar.entry(place.reference()))
                .map(entry -> entry.details() instanceof EventDetails.Economic figure ? figure.title() : entry.subject().name())
                .filter(name -> !name.isBlank()).orElse(words);
    }

    private void article(String window, String article, boolean there) {
        workspace.execute(new WorkspaceCommand.OpenNewsArticle(article));
        if (there) return;
        // A list that is still loading does not know the article yet.
        repeat(() -> {
            if (Stagehand.get().selected(window, "").isPresent()) return true;
            workspace.execute(new WorkspaceCommand.OpenNewsArticle(article));
            return false;
        }, TRIES);
    }

    private void select(String window, String words, int tries) {
        if (words.isBlank()) return;
        repeat(() -> {
            Stagehand.get().select(window, words, "");
            return true;
        }, tries);
    }

    /** Tries on a thread of its own until it worked. A window without such a row is still the right window. */
    private void repeat(java.util.function.BooleanSupplier attempt, int tries) {
        worker.execute(() -> {
            for (int i = 0; i < tries; i++) {
                try {
                    if (attempt.getAsBoolean()) return;
                } catch (RuntimeException notYet) {
                    // The next try finds it, or it is not listed there.
                }
                try {
                    Thread.sleep(PAUSE);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        });
    }

    // ── Commands ───────────────────────────────────────────────

    /** @param then called with the id of the window on the JavaFX thread, unless the command failed; the workspace tells the user then */
    private void done(WorkspaceCommand command, Consumer<String> then) {
        workspace.execute(command).thenAccept(result -> {
            if (result.ok()) Platform.runLater(() -> then.accept(result.reference()));
        });
    }

    private void front(String id) {
        WorkspaceState state = workspace.state();
        PanelState panel = id == null ? null : state.panel(id).orElse(null);
        if (panel == null) return;
        if (state.inCenter(id)) {
            if (panel.minimized()) workspace.execute(new WorkspaceCommand.MinimizePanel(id, false));
            workspace.execute(new WorkspaceCommand.FocusPanel(id));
        } else if (!state.tools().isOpen(id)) {
            workspace.execute(new WorkspaceCommand.ShowTool(id, true));
        }
    }
}
