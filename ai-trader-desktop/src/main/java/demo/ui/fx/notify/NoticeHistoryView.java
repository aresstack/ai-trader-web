package demo.ui.fx.notify;

import com.aresstack.aitrader.application.notify.Notice;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * What the bell opens: every notice of the last days, the newest first and each day under its own heading. What was
 * new when it opened stands out. A click goes to the place a notice is about.
 */
final class NoticeHistoryView extends BorderPane {
    static final double WIDTH = 380, HEIGHT = 460;
    /** So many at first; the older ones come with a click, they are hardly ever wanted. */
    private static final int AT_FIRST = 60;

    private final Clock clock;
    private final VBox rows = new VBox();
    private final ScrollPane scroll = new ScrollPane(rows);

    /** @param menu what the button at the right of the heading offers */
    NoticeHistoryView(Clock clock, ContextMenu menu) {
        this.clock = clock;
        getStyleClass().add("notice-history");
        setPrefSize(WIDTH, HEIGHT);
        setMaxSize(WIDTH, HEIGHT);
        Label heading = new Label("Meldungen");
        heading.getStyleClass().add("heading");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        IconButton more = demo.ui.fx.present.AdvisorMay.open(new IconButton(Icons.MORE, "Ton, Ansage und Verlauf"), menu);
        more.setOnAction(event -> menu.show(more, Side.BOTTOM, 0, 0));
        HBox head = new HBox(6, heading, gap, more);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("notice-head");
        setTop(head);
        rows.setFillWidth(true);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        setCenter(scroll);
    }

    /**
     * @param entries what there is, the newest first
     * @param open    where a click on a notice leads; null for one that leads nowhere
     * @param opened  told before a click leads away
     */
    void show(List<NoticeHistory.Entry> entries, Function<Notice, Runnable> open, Consumer<Notice> opened) {
        show(entries, open, opened, AT_FIRST);
        scroll.setVvalue(0);
    }

    private void show(List<NoticeHistory.Entry> entries, Function<Notice, Runnable> open, Consumer<Notice> opened, int most) {
        rows.getChildren().clear();
        if (entries.isEmpty()) {
            setCenter(new EmptyState(Icons.BELL, "Noch keine Meldungen."));
            return;
        }
        setCenter(scroll);
        LocalDate today = LocalDate.now(clock), day = null;
        for (NoticeHistory.Entry entry : entries.subList(0, Math.min(most, entries.size()))) {
            LocalDate when = entry.notice().time().atZone(clock.getZone()).toLocalDate();
            if (!when.equals(day)) {
                Label heading = new Label(NoticeTimes.day(when, today));
                heading.getStyleClass().add("notice-day");
                heading.setMaxWidth(Double.MAX_VALUE);
                rows.getChildren().add(heading);
                day = when;
            }
            rows.getChildren().add(row(entry, open.apply(entry.notice()), opened));
        }
        if (entries.size() > most) {
            Label older = new Label("Ältere zeigen");
            older.getStyleClass().add("notice-older");
            older.setMaxWidth(Double.MAX_VALUE);
            older.setCursor(Cursor.HAND);
            older.setOnMouseClicked(event -> show(entries, open, opened, Integer.MAX_VALUE));
            rows.getChildren().add(older);
        }
    }

    private Node row(NoticeHistory.Entry entry, Runnable open, Consumer<Notice> opened) {
        Notice notice = entry.notice();
        Label title = new Label(Ui.unitsKept(notice.title()));
        title.getStyleClass().add("notice-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        NoticeCard.keep(notice, title);
        Label time = new Label(NoticeTimes.clock(notice.time(), clock.getZone()));
        time.getStyleClass().add("notice-time");
        time.setMinWidth(Region.USE_PREF_SIZE);
        HBox head = new HBox(6, title, time);
        VBox words = new VBox(1, head);
        HBox.setHgrow(words, Priority.ALWAYS);
        if (!notice.text().isEmpty()) {
            Label text = new Label(Ui.unitsKept(notice.text()));
            text.getStyleClass().add("notice-text");
            text.setWrapText(true);
            text.setMinHeight(Region.USE_PREF_SIZE);
            NoticeCard.keep(notice, text);
            words.getChildren().add(text);
        }
        HBox row = new HBox(8, NoticeCard.symbol(notice.kind(), 14), words);
        row.getStyleClass().addAll("notice-row", NoticeCard.styleOf(notice.kind()));
        if (!entry.read()) row.getStyleClass().add("new");
        row.setMinHeight(Region.USE_PREF_SIZE);
        if (open != null) {
            row.getStyleClass().add("opens");
            row.setCursor(Cursor.HAND);
            row.setOnMouseClicked(event -> {
                if (event.getButton() != MouseButton.PRIMARY) return;
                opened.accept(notice);
                open.run();
            });
        }
        return row;
    }
}
