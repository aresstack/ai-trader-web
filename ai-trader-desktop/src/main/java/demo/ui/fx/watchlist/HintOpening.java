package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.research.ResearchPanels;
import demo.ui.fx.research.ideas.IdeasDesk;
import demo.ui.fx.research.pullback.PullbackDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Opens the window a hint leads to. A window that shows the value already comes to the front, so following five hints does not
 * leave five windows behind; a chart opened for a low of the year shows that year.
 */
final class HintOpening {
    /** What only makes sense on a chart of the daily prices. */
    private static final Set<WatchHint.Symbol> LONG_TERM = EnumSet.of(WatchHint.Symbol.LOW, WatchHint.Symbol.HIGH, WatchHint.Symbol.PATTERN,
            WatchHint.Symbol.VOLUME, WatchHint.Symbol.PULLBACK);

    private final DesktopContext context;
    private final FxWorkspace workspace;

    HintOpening(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
    }

    /**
     * @param selected done once the value is the one the linked windows show; one of them may be the window looked for
     * @param chart    the chart of the value, for a window this program does not offer
     */
    void open(WatchHint hint, CompletableFuture<CommandResult> selected, WorkspaceCommand chart) {
        if (hint.open() == null) return;
        WorkspaceCommand wanted = kind(hint.open()).filter(kind -> !ResearchPanels.offered(context, kind)).isPresent() ? chart : hint.open();
        if (!(wanted instanceof WorkspaceCommand.OpenInstrumentPanel panel) || panel.instrument() == null) {
            workspace.execute(wanted);
            return;
        }
        // These two show many values in one window: it comes to the front, it is not opened once more for each of them.
        if (panel.kind() == PanelKind.IDEAS) {
            idea(panel.instrument());
            return;
        }
        if (panel.kind() == PanelKind.PULLBACKS) {
            fall(panel.instrument());
            return;
        }
        boolean years = panel.kind() == PanelKind.CHART && LONG_TERM.contains(hint.symbol());
        selected.whenComplete((result, failure) -> Platform.runLater(() -> open(panel, years)));
    }

    /** The window with the ideas opens on the one about this share. */
    private void idea(Instrument share) {
        context.research().find(IdeasDesk.class).ifPresentOrElse(desk -> desk.show(workspace, share.isin().isBlank() ? share.id() : share.isin()),
                () -> workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.IDEAS)));
    }

    /** The window with the falls explains the one of this share. */
    private void fall(Instrument share) {
        context.research().find(PullbackDesk.class).ifPresentOrElse(desk -> desk.show(workspace, share),
                () -> workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.PULLBACKS)));
    }

    private void open(WorkspaceCommand.OpenInstrumentPanel wanted, boolean years) {
        WorkspaceState state = workspace.state();
        Optional<PanelState> there = state.panels().stream().filter(panel -> panel.kind() == wanted.kind())
                .filter(panel -> state.selectionOf(panel.panelId()).map(selection -> selection.instrument().id().equals(wanted.instrument().id())).orElse(false))
                .filter(panel -> !years || showsYears(panel)).findFirst();
        if (there.isPresent()) {
            String id = there.get().panelId();
            workspace.execute(state.inCenter(id) ? new WorkspaceCommand.FocusPanel(id) : new WorkspaceCommand.ShowTool(id, true));
            return;
        }
        workspace.execute(wanted).thenAccept(opened -> {
            if (!years || !opened.ok() || opened.reference() == null) return;
            workspace.execute(new WorkspaceCommand.ConfigureChart(opened.reference(), null, ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY, null, null));
        });
    }

    private static boolean showsYears(PanelState panel) {
        return panel.settings() instanceof ChartSettings chart && chart.period() == AggregationPeriod.ONE_DAY
                && chart.range().compareTo(ChartRange.SIX_MONTHS) >= 0 && !chart.analysis();
    }

    private static Optional<PanelKind> kind(WorkspaceCommand command) {
        return switch (command) {
            case WorkspaceCommand.OpenInstrumentPanel open -> Optional.of(open.kind());
            case WorkspaceCommand.OpenPanel open -> Optional.of(open.kind());
            default -> Optional.empty();
        };
    }
}
