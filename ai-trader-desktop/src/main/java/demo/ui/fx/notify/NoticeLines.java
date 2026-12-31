package demo.ui.fx.notify;

import com.aresstack.aitrader.application.notify.Notice;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/**
 * The things a notice is about, one below the other, where they are several: a click on one goes there and leaves the
 * others. When there are other things by then the lines stay where they are and only say something else, so that a click
 * already begun does not go past them onto the card.
 */
final class NoticeLines extends VBox {
    private final Consumer<NoticeText> prepare;

    /** @param prepare is given every line before it is shown */
    NoticeLines(Consumer<NoticeText> prepare) {
        super(1);
        this.prepare = prepare;
        getStyleClass().add("notice-lines");
        managedProperty().bind(visibleProperty());
        setVisible(false);
    }

    void say(List<Notice.Line> lines) {
        while (getChildren().size() > lines.size()) getChildren().removeLast();
        while (getChildren().size() < lines.size()) {
            NoticeText text = new NoticeText("");
            prepare.accept(text);
            getChildren().add(text);
        }
        for (int i = 0; i < lines.size(); i++) {
            NoticeText text = (NoticeText) getChildren().get(i);
            text.say(lines.get(i).text());
            lead(text, lines.get(i).open());
        }
        setVisible(!lines.isEmpty());
    }

    private static void lead(Node line, Runnable open) {
        line.getStyleClass().remove("opens");
        line.setCursor(open == null ? null : Cursor.HAND);
        line.setOnMouseClicked(open == null ? null : event -> {
            if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
            // The card itself is not meant: it would put the others away as well.
            event.consume();
            open.run();
        });
        if (open != null) line.getStyleClass().add("opens");
    }
}
