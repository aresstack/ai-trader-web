package demo.ui.fx.notify;

import com.aresstack.aitrader.application.notify.Notice;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.Locale;

/**
 * One notice as a card: what sort of thing, the headline, the rest in a quieter type, the time, and what one can do
 * about it. A click anywhere on it goes to the place it is about; the cross puts it away. Both settle it.
 */
final class NoticeCard extends HBox {
    static final double WIDTH = 350;

    private final Label title = new Label(), clock = new Label();
    private final NoticeText text = new NoticeText("");
    private final NoticeLines lines;
    private Notice notice;

    /**
     * @param time    when it happened, as it is shown
     * @param open    goes to the place, or null when there is none
     * @param settled the user has seen it: clicked it, put it away or done something about it
     */
    NoticeCard(Notice notice, String time, Runnable open, Runnable settled) {
        this.notice = notice;
        getStyleClass().addAll("notice-card", styleOf(notice.kind()));
        setSpacing(9);
        setMinWidth(WIDTH);
        setPrefWidth(WIDTH);
        setMaxWidth(WIDTH);
        // The stack may be squeezed in a low window; a card then goes whole instead of losing its last line.
        setMinHeight(Region.USE_PREF_SIZE);

        title.getStyleClass().add("notice-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        keep(notice, title);
        clock.getStyleClass().add("notice-time");
        clock.setMinWidth(Region.USE_PREF_SIZE);
        IconButton close = new IconButton(Icons.CLOSE, notice.kind() == Notice.Kind.ALARM ? "Bestätigen" : "Schließen");
        close.getStyleClass().add("notice-close");
        close.setOnAction(event -> settled.run());
        HBox head = new HBox(6, title, clock, close);
        head.setAlignment(Pos.TOP_LEFT);

        keep(notice, text);
        lines = new NoticeLines(line -> keep(notice, line));
        VBox words = new VBox(2, head, text, lines);
        HBox.setHgrow(words, Priority.ALWAYS);
        if (!notice.actions().isEmpty()) {
            FlowPane actions = new FlowPane(6, 4);
            actions.getStyleClass().add("notice-actions");
            for (Notice.Action action : notice.actions()) actions.getChildren().add(button(action, settled));
            words.getChildren().add(actions);
        }
        getChildren().addAll(symbol(notice.kind(), 16), words);
        say(time);

        if (open != null) {
            setCursor(Cursor.HAND);
            getStyleClass().add("opens");
            setOnMouseClicked(event -> {
                if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
                settled.run();
                open.run();
            });
        }
    }

    Notice notice() {
        return notice;
    }

    /** What becomes of the user's orders, alarms and values is not shown in a problem report; what does not work is. */
    static void keep(Notice notice, Label words) {
        if (notice.kind() != Notice.Kind.PROBLEM) Confidential.mark(words);
    }

    /** More is known by now. Only the words change, so that whoever is about to press one of its buttons still does. */
    void amend(Notice later, String time) {
        notice = later;
        say(time);
    }

    private void say(String time) {
        title.setText(Ui.unitsKept(notice.title()));
        clock.setText(time);
        text.say(notice.lines().isEmpty() ? notice.text() : "");
        lines.say(notice.lines());
    }

    /** The symbol of this sort of notice, in its colour. */
    static Node symbol(Notice.Kind kind, double size) {
        Node icon = Icons.of(switch (kind) {
            case ALARM -> Icons.BELL;
            case ORDER -> Icons.TICKET;
            case NEWS -> Icons.NEWS;
            case REPORT -> Icons.CHAT;
            case PROBLEM -> Icons.ALERT;
            case INFO -> Icons.INFO;
        }, size);
        icon.getStyleClass().add("notice-symbol");
        return icon;
    }

    static String styleOf(Notice.Kind kind) {
        return "notice-" + kind.name().toLowerCase(Locale.ROOT);
    }

    private static ButtonBase button(Notice.Action action, Runnable settled) {
        ButtonBase button;
        if (action.choices().isEmpty()) {
            button = new Button(action.label());
            button.setOnAction(event -> settle(action, settled));
        } else {
            MenuButton menu = new MenuButton(action.label());
            for (Notice.Action choice : action.choices()) {
                MenuItem item = new MenuItem(choice.label());
                item.setOnAction(event -> settle(choice, settled));
                menu.getItems().add(item);
            }
            button = menu;
        }
        button.getStyleClass().add("notice-action");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }

    private static void settle(Notice.Action action, Runnable settled) {
        try {
            action.run().run();
        } finally {
            settled.run();
        }
    }
}
