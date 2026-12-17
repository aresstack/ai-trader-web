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
        views.setOpenChart(this::openChart);
        views.setOpenOrder(this::openOrder);
        views.setInstrumentActions(this::openInstrumentChart, this::openInstrumentOrder,
                this::addInstrumentToWatchlist);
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
            views.configureActions(node, widget.getActionsBox());
            if (node instanceof demo.ui.fx.TitledView titled) {
                widget.setTitle(titled.titleProperty().getValue());
                titled.titleProperty().addListener((observable, oldValue, value) -> widget.setTitle(value));
            }
            widget.setPrefSize(view == ViewId.SEARCH ? 880 : view == ViewId.NEWS ? 850 : view == ViewId.CHART ? 720 : 550, view == ViewId.NEWS ? 600 : 380);
            widget.setStatusText("");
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

    private void openInstrumentChart(com.aresstack.aitrader.domain.Instrument instrument) {
        openOrFocus(ViewId.CHART);
        javafx.scene.Node target = content.get(ViewId.CHART);
        if (target != null) views.showChartInstrument(target, instrument);
    }

    private void openInstrumentOrder(com.aresstack.aitrader.domain.Instrument instrument) {
        openOrFocus(ViewId.ORDER);
        javafx.scene.Node target = content.get(ViewId.ORDER);
        if (target != null) views.showOrderInstrument(target, instrument);
    }

    private void addInstrumentToWatchlist(com.aresstack.aitrader.domain.Instrument instrument) {
        openOrFocus(ViewId.WATCHLIST);
        javafx.scene.Node target = content.get(ViewId.WATCHLIST);
        if (target != null) views.addWatchlistInstrument(target, instrument);
    }

    private void openOrder(com.aresstack.aitrader.domain.WatchlistEntry entry) {
        openOrFocus(ViewId.ORDER);
        javafx.scene.Node order = content.get(ViewId.ORDER);
        if (order != null) views.showOrderEntry(order, entry);
    }

    private void openChart(com.aresstack.aitrader.domain.WatchlistEntry entry) {
        openOrFocus(ViewId.CHART);
        javafx.scene.Node chart = content.get(ViewId.CHART);
        if (chart != null) views.showChartEntry(chart, entry);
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
