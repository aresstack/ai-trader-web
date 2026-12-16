package demo.ui.fx.window;

import demo.ui.fx.ViewId;
import demo.ui.fx.DesktopViews;
import demo.ui.fx.FxErrorHandler;
import java.util.EnumMap;
import java.util.Map;

public final class WindowManager {
    private final DesktopViews views;
    private final Map<ViewId, DockWidget> widgets = new EnumMap<>(ViewId.class);
    private final Map<ViewId, javafx.scene.Node> content = new EnumMap<>(ViewId.class);
    private DockPane dockPane;
    private FxErrorHandler errorHandler;

    public WindowManager(DesktopViews views) {
        this.views = views;
    }

    public void setDockPane(DockPane dockPane) {
        this.dockPane = dockPane;
    }

    public void setErrorHandler(FxErrorHandler errorHandler) {
        this.errorHandler = errorHandler;
    }

    public void openOrFocus(ViewId view) {
        try {
            DockWidget existing = widgets.get(view);
            if (existing != null) {
                existing.bringToFront();
                return;
            }
            var node = views.create(view);
            DockWidget widget = new DockWidget(view.getDisplayName(), node);
            content.put(view, node);
            widget.setOnRefresh(() -> views.refresh(node));
            views.configureOptions(node, widget.getOptionsMenu());
            widget.setPrefSize(view == ViewId.NEWS ? 850 : view == ViewId.CHART ? 720 : 550, view == ViewId.NEWS ? 600 : 380);
            widget.setStatusText(view == ViewId.NEWS ? "" : "Simulation - keine Brokerverbindung");
            widget.setOnClose(() -> {
                widgets.remove(view);
                content.remove(view);
                views.release(node);
                dockPane.removeWidget(widget);
            });
            widgets.put(view, widget);
            dockPane.addWidget(widget);
        } catch (RuntimeException error) {
            errorHandler.handle(error);
        }
    }

    public void openSearch(String query) {
        views.setSearchQuery(query);
        DockWidget old = widgets.remove(ViewId.SEARCH);
        if (old != null) {
            dockPane.removeWidget(old);
            views.release(content.remove(ViewId.SEARCH));
        }
        openOrFocus(ViewId.SEARCH);
    }

    public void closeAll() {
        for (DockWidget widget : widgets.values()) {
            widget.closeDetachedWindow();
            dockPane.removeWidget(widget);
        }
        content.values().forEach(views::release);
        content.clear();
        widgets.clear();
    }
}
