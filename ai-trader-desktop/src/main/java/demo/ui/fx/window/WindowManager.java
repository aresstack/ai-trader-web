package demo.ui.fx.window;

import demo.ui.fx.ViewId;
import demo.ui.fx.DemoViews;
import demo.ui.fx.FxErrorHandler;
import java.util.EnumMap;
import java.util.Map;

public final class WindowManager {
    private final DemoViews views;
    private final Map<ViewId, DockWidget> widgets = new EnumMap<>(ViewId.class);
    private DockPane dockPane;
    private FxErrorHandler errorHandler;

    public WindowManager(DemoViews views) {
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
            DockWidget widget = new DockWidget(view.getDisplayName(), views.create(view));
            widget.setPrefSize(view == ViewId.CHART ? 720 : 550, 380);
            widget.setStatusText("Simulation – keine Brokerverbindung");
            widget.setOnClose(() -> {
                widgets.remove(view);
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
        }
        openOrFocus(ViewId.SEARCH);
    }

    public void closeAll() {
        for (DockWidget widget : widgets.values()) {
            widget.closeDetachedWindow();
            dockPane.removeWidget(widget);
        }
        widgets.clear();
    }
}
