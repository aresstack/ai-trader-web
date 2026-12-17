package demo.ui.fx.explorer;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.ExplorerMode;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.Map;

/** Icon rail plus the content of the active explorer mode; modes are created lazily. */
public final class MarketExplorer implements AutoCloseable {
    private final DesktopContext context;
    private final VBox rail = new VBox();
    private final StackPane content = new StackPane();
    private final Map<ExplorerMode, ToggleButton> buttons = new EnumMap<>(ExplorerMode.class);
    private final Map<ExplorerMode, ExplorerView> views = new EnumMap<>(ExplorerMode.class);
    private final ToggleGroup toggles = new ToggleGroup();
    private final Subscription events;
    private ExplorerMode mode;

    public MarketExplorer(DesktopContext context) {
        this.context = context;
        rail.getStyleClass().add("rail");
        for (ExplorerMode candidate : ExplorerMode.values()) {
            ToggleButton button = new ToggleButton(icon(candidate));
            button.setToggleGroup(toggles);
            button.setFocusTraversable(false);
            button.setTooltip(new Tooltip(candidate.available() ? candidate.label()
                    : candidate.label() + " – noch keine Datenquelle"));
            button.setDisable(!candidate.available());
            button.setOnAction(event -> {
                if (candidate == mode) button.setSelected(true);
                else context.workspace().execute(new WorkspaceCommand.SetExplorerMode(candidate));
            });
            buttons.put(candidate, button);
            rail.getChildren().add(button);
        }
        events = context.workspace().onEvent(this::onEvent);
        show(context.workspace().state().explorerMode());
    }

    public Node rail() {
        return rail;
    }

    public Node content() {
        return content;
    }

    public ExplorerMode mode() {
        return mode;
    }

    /** Switch to the search mode and run a query from the global search bar. */
    public void search(String query) {
        context.workspace().execute(new WorkspaceCommand.ShowExplorer(true));
        context.workspace().execute(new WorkspaceCommand.SetExplorerMode(ExplorerMode.SEARCH))
                .thenRun(() -> javafx.application.Platform.runLater(() -> {
                    show(ExplorerMode.SEARCH);
                    ((SearchExplorer) views.get(ExplorerMode.SEARCH)).search(query);
                }));
    }

    ExplorerView view(ExplorerMode mode) {
        return views.get(mode);
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.ExplorerModeChanged changed -> show(changed.mode());
            case WorkspaceEvent.WorkspaceSwitched switched -> show(switched.state().explorerMode());
            default -> { }
        }
    }

    private void show(ExplorerMode target) {
        mode = target;
        buttons.get(target).setSelected(true);
        ExplorerView view = views.computeIfAbsent(target, this::create);
        content.getChildren().setAll(view.node());
        view.activate();
    }

    private ExplorerView create(ExplorerMode target) {
        return switch (target) {
            case WATCHLIST -> new WatchlistExplorer(context);
            case SEARCH -> new SearchExplorer(context);
            case PORTFOLIO -> new PortfolioExplorer(context);
            default -> {
                Label label = new Label(target.label() + ": noch keine bestätigte Datenquelle.");
                label.getStyleClass().add("placeholder");
                label.setWrapText(true);
                yield new ExplorerView() {
                    @Override public Node node() { return label; }
                    @Override public void close() { }
                };
            }
        };
    }

    private static String icon(ExplorerMode mode) {
        return switch (mode) {
            case WATCHLIST -> "★";
            case SEARCH -> "🔍";
            case PORTFOLIO -> "💼";
            case SECTORS -> "🏭";
            case INDICES -> "📊";
            case SCREENER -> "⚙";
            case HISTORY -> "🕘";
        };
    }

    @Override public void close() {
        events.close();
        views.values().forEach(ExplorerView::close);
        views.clear();
    }
}
