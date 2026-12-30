package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.daily.ReportWish;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.daily.Newsroom;
import demo.ui.fx.research.events.EventViews;
import demo.ui.fx.research.ideas.IdeasDesk;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.stream.Stream;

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
    /** News come from several sources; a quarter of a minute is not unusual for the first list. */
    private static final int TRIES_FOR_NEWS = 25;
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

    /** @param words what the line says, the most precise first; finds its row in a window that knows no ids */
    void go(TodayTarget target, String... words) {
        reachable(target).ifPresent(place -> {
            if (place.window() == PanelKind.CHART && place.instrument() != null) chart(place.instrument(), place.listing());
            else window(place, Stream.of(words).map(String::strip).filter(text -> !text.isEmpty()).distinct().toList());
        });
    }

    // ── Charts ─────────────────────────────────────────────────

    private void chart(Instrument instrument, Listing venue) {
        Listing listing = venue(instrument, venue);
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

    /** The venue if it is one of this security; otherwise the program chooses. */
    private static Listing venue(Instrument instrument, Listing venue) {
        return venue != null && venue.instrumentId().equals(instrument.id()) ? venue : null;
    }

    private static boolean same(Instrument one, Instrument other) {
        return one != null && (one.id().equals(other.id()) || !one.isin().isBlank() && one.isin().equals(other.isin()));
    }

    // ── Other windows ──────────────────────────────────────────

    private void window(TodayTarget place, List<String> words) {
        PanelKind kind = place.window();
        WorkspaceState state = workspace.state();
        // A window at the side that is closed exists for the workspace, but nothing has been loaded into it yet.
        boolean there = state.panelOfKind(kind).filter(panel -> state.inCenter(panel.panelId()) ? !panel.minimized() : state.tools().isOpen(panel.panelId())).isPresent();
        boolean depot = kind == PanelKind.PORTFOLIO || kind == PanelKind.ORDERS;
        if (depot && depots != null) depots.choose(place.reference());
        boolean told = !place.reference().isEmpty() && tell(kind, place.reference());
        done(WorkspaceCommand.OpenPanel.of(kind), id -> {
            front(id);
            if (told) return;
            if (kind == PanelKind.NEWS && !place.reference().isEmpty()) {
                article(id, place);
            } else if (!depot && !place.reference().isEmpty() || place.instrument() != null) {
                select(id, words, there ? 2 : TRIES);
            }
        });
    }

    /** Some windows know their lines by the same names as the page and show the one they are told, now or as soon as they are open. */
    private boolean tell(PanelKind kind, String reference) {
        return switch (kind) {
            case IDEAS -> services.find(IdeasDesk.class).map(desk -> {
                desk.show(null, reference);
                return true;
            }).orElse(false);
            case EVENT_CALENDAR -> services.find(EventViews.class).map(calendar -> {
                calendar.open(null, reference);
                return true;
            }).orElse(false);
            case INSIGHT -> services.find(Newsroom.class).map(room -> {
                room.expect(ReportWish.of(reference));
                return true;
            }).orElse(false);
            default -> false;
        };
    }

    /**
     * The article appears for reading and is selected in the list. A list that is still loading does not know it yet; it
     * is asked again until it does, or until the user has chosen another one.
     */
    private void article(String window, TodayTarget place) {
        about(window, place);
        String[] before = {null};
        repeat(attempt -> {
            String chosen = Stagehand.get().selected(window, "").orElse("");
            if (before[0] == null) before[0] = chosen;
            else if (!chosen.isEmpty() && (!chosen.equals(before[0]) || attempt > 1)) return true;
            workspace.execute(new WorkspaceCommand.OpenNewsArticle(place.reference()));
            return false;
        }, TRIES_FOR_NEWS);
    }

    /** A window that shows another security only, e.g. the one of the chart in front, has nothing about this one: it changes over. */
    private void about(String window, TodayTarget place) {
        WorkspaceState state = workspace.state();
        Instrument instrument = place.instrument();
        if (instrument == null || state.selectionOf(window).filter(shown -> !same(shown.instrument(), instrument)).isEmpty()) return;
        Listing venue = venue(instrument, place.listing());
        // A window that goes along with the others stays with them.
        workspace.execute(state.panel(window).filter(PanelState::followsFocus).isPresent() ? WorkspaceCommand.SelectInstrument.of(WorkspaceState.FOCUS_GROUP, instrument, venue)
                : WorkspaceCommand.AssignInstrument.of(window, instrument, venue));
    }

    private void select(String window, List<String> words, int tries) {
        if (words.isEmpty()) return;
        repeat(attempt -> {
            Stagehand.get().select(window, words.get(attempt % words.size()), "");
            return true;
        }, tries);
    }

    /** Tries on a thread of its own until it worked. A window without such a row is still the right window. */
    private void repeat(IntPredicate attempt, int tries) {
        worker.execute(() -> {
            for (int i = 0; i < tries; i++) {
                try {
                    if (attempt.test(i)) return;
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
