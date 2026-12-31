package demo.ui.fx.shell;

import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.layout.StackPane;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shows the active perspective and keeps the others alive in the background, so switching
 * tabs neither rebuilds views nor re-subscribes market data.
 *
 * <p>Only the active one is part of the window. JavaFX looks at every node of a window with every frame, hidden or not:
 * seven perspectives in the background cost several times as much as the one the user works with, and a window in them
 * could not tell that nobody is looking. For everything inside, going to the background is the same as leaving the
 * screen: {@code getScene()} is null until the perspective is back.
 */
public final class PerspectiveHost extends StackPane implements AutoCloseable {
    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final Map<String, PerspectiveView> views = new LinkedHashMap<>();
    private final javafx.beans.property.ReadOnlyObjectWrapper<PerspectiveView> active =
            new javafx.beans.property.ReadOnlyObjectWrapper<>();
    private final UndoHint undoHint;
    private demo.ui.fx.shortcut.FxShortcuts shortcuts;

    public PerspectiveHost(DesktopContext context, FxPerspectives perspectives) {
        this.context = context;
        this.perspectives = perspectives;
        getStyleClass().add("perspective-host");
        // A window too narrow for the panels cuts them off at the right and nothing else: with their least width
        // as its own, this pane would make title bar and status bar as wide and push the window buttons out.
        setMinWidth(0);
        setAlignment(Pos.TOP_LEFT);
        undoHint = new UndoHint(perspectives);
        setAlignment(undoHint, Pos.BOTTOM_CENTER);
        setMargin(undoHint, new javafx.geometry.Insets(0, 0, 14, 0));
        getChildren().add(undoHint);
        perspectives.activeIdProperty().addListener((observable, oldValue, value) -> show(value));
        perspectives.tabs().addListener((ListChangeListener<FxPerspectives.Tab>) change -> dropClosed());
        show(perspectives.activeId());
    }

    public PerspectiveView active() {
        return views.get(perspectives.activeId());
    }

    /** The view a window is in: the one on screen, or that of a window which stands beside the main window all the time. */
    public PerspectiveView of(String panelId) {
        return view(perspectives.of(panelId).state().perspectiveId());
    }

    /** Whether the program has a window of this kind to open; see {@link demo.ui.fx.research.ResearchPanels#offered}. */
    public boolean offers(com.aresstack.aitrader.application.workspace.PanelKind kind) {
        return demo.ui.fx.research.ResearchPanels.offered(context, kind);
    }

    /** The bar that offers the way back after something was closed. */
    public UndoHint undoHint() {
        return undoHint;
    }

    /** The keys of the program: the menus of the windows say them, and windows beside the main window listen for those about tabs. */
    public void setShortcuts(demo.ui.fx.shortcut.FxShortcuts keys) {
        shortcuts = keys;
    }

    /** The perspective on screen; the status bar follows it with its minimized windows. */
    public javafx.beans.property.ReadOnlyObjectProperty<PerspectiveView> activeProperty() {
        return active.getReadOnlyProperty();
    }

    /**
     * At the start: the windows that stand beside the main window come up as well when they belong to another perspective
     * than the one shown, but only once this one has all its windows.
     */
    public void showOutside() {
        active().registry().queue().afterwards(() -> perspectives.tabs().stream().map(FxPerspectives.Tab::id)
                .filter(id -> !views.containsKey(id) && !perspectives.workspace(id).state().outside().isEmpty())
                .forEach(id -> view(id).panels().showOutside()));
    }

    private PerspectiveView view(String perspectiveId) {
        return views.computeIfAbsent(perspectiveId, id -> new PerspectiveView(context, perspectives.workspace(id), () -> shortcuts));
    }

    private void show(String perspectiveId) {
        if (perspectiveId == null) return;
        PerspectiveView view = view(perspectiveId);
        if (!getChildren().contains(view)) {
            getChildren().removeIf(PerspectiveView.class::isInstance);
            getChildren().addFirst(view);
        }
        active.set(view);
    }

    private void dropClosed() {
        var open = perspectives.tabs().stream().map(FxPerspectives.Tab::id).toList();
        for (String id : views.keySet().stream().filter(id -> !open.contains(id)).toList()) {
            PerspectiveView view = views.remove(id);
            if (active.get() == view) active.set(null);
            getChildren().remove(view);
            view.close();
        }
    }

    @Override public void close() {
        active.set(null);
        undoHint.close();
        views.values().forEach(PerspectiveView::close);
        views.clear();
        getChildren().clear();
    }
}
