package demo.ui.fx.notify;

import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import javafx.stage.Popup;
import javafx.stage.Screen;

import java.time.Clock;

/** The bell in the title bar: a dot says that there is something new, a click opens the history below it. */
final class NoticeBell extends Button {
    private final Circle dot = new Circle(3.6);
    private final Popup popup = new Popup();
    private final NoticeHistoryView view;
    private final Runnable shown;
    /** A click on the bell while the history is open closes it: the press hides the popup, the click must not open it again. */
    private long closed;

    /** @param shown fills the view just before it appears */
    NoticeBell(Clock clock, ContextMenu menu, java.util.function.Consumer<NoticeHistoryView> shown) {
        view = new NoticeHistoryView(clock, menu);
        this.shown = () -> shown.accept(view);
        setId("notice-bell");
        getStyleClass().add("icon-button");
        setFocusTraversable(false);
        dot.getStyleClass().add("notice-dot");
        dot.setMouseTransparent(true);
        StackPane.setAlignment(dot, Pos.TOP_RIGHT);
        Node icon = Icons.of(Icons.BELL, 17);
        setGraphic(new StackPane(icon, dot));
        setTooltip(new Tooltip());
        popup.setAutoHide(true);
        popup.getContent().add(view);
        popup.setOnHidden(event -> closed = System.nanoTime());
        setOnAction(event -> {
            if (popup.isShowing()) popup.hide();
            else if (System.nanoTime() - closed > 250_000_000L) open();
        });
        unread(0);
    }

    /** So many notices were not read yet. */
    void unread(int count) {
        dot.setVisible(count > 0);
        getTooltip().setText(count == 0 ? "Meldungen" : count == 1 ? "1 neue Meldung" : count + " neue Meldungen");
    }

    boolean dotted() {
        return dot.isVisible();
    }

    boolean isOpen() {
        return popup.isShowing();
    }

    NoticeHistoryView view() {
        return view;
    }

    void open() {
        if (getScene() == null || popup.isShowing()) return;
        shown.run();
        Bounds bell = localToScreen(getLayoutBounds());
        if (bell == null) return;
        double right = Screen.getScreensForRectangle(bell.getMinX(), bell.getMinY(), 1, 1).stream().findFirst()
                .orElse(Screen.getPrimary()).getVisualBounds().getMaxX();
        double x = Math.min(bell.getMaxX() - NoticeHistoryView.WIDTH + 60, right - NoticeHistoryView.WIDTH - 4);
        popup.show(this, Math.max(0, x), bell.getMaxY() + 5);
    }

    void close() {
        popup.hide();
    }
}
