package demo.ui.fx.shell;

import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.collections.ListChangeListener;
import javafx.scene.layout.StackPane;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shows the active perspective and keeps the others alive in the background, so switching
 * tabs neither rebuilds views nor re-subscribes market data.
 */
public final class PerspectiveHost extends StackPane implements AutoCloseable {
    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final Map<String, PerspectiveView> views = new LinkedHashMap<>();

    public PerspectiveHost(DesktopContext context, FxPerspectives perspectives) {
        this.context = context;
        this.perspectives = perspectives;
        getStyleClass().add("perspective-host");
        perspectives.activeIdProperty().addListener((observable, oldValue, value) -> show(value));
        perspectives.tabs().addListener((ListChangeListener<FxPerspectives.Tab>) change -> dropClosed());
        show(perspectives.activeId());
    }

    public PerspectiveView active() {
        return views.get(perspectives.activeId());
    }

    private void show(String perspectiveId) {
        if (perspectiveId == null) return;
        PerspectiveView view = views.computeIfAbsent(perspectiveId,
                id -> new PerspectiveView(context, perspectives.workspace(id)));
        for (PerspectiveView other : views.values()) {
            boolean visible = other == view;
            other.setVisible(visible);
            other.setManaged(visible);
        }
        if (!getChildren().contains(view)) getChildren().add(view);
        view.toFront();
    }

    private void dropClosed() {
        var open = perspectives.tabs().stream().map(FxPerspectives.Tab::id).toList();
        for (String id : views.keySet().stream().filter(id -> !open.contains(id)).toList()) {
            PerspectiveView view = views.remove(id);
            getChildren().remove(view);
            view.close();
        }
    }

    @Override public void close() {
        views.values().forEach(PerspectiveView::close);
        views.clear();
        getChildren().clear();
    }
}
