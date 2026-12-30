package demo.ui.fx.notify;

import demo.ui.fx.ui.Ui;
import javafx.geometry.Orientation;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a notice says below its headline. By how much a price has moved stands out in the colour of its direction, and an
 * empty line in the text sets a paragraph apart. A label like any other for whoever asks for its words; only drawn as a
 * flow of text, because a label knows a single colour.
 */
final class NoticeText extends Label {
    private static final Pattern MOVE = Pattern.compile("[+−]\\d[\\d.,]*[ \u00a0]%");

    private final TextFlow flow = new TextFlow();

    NoticeText(String text) {
        getStyleClass().add("notice-text");
        setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        setGraphic(flow);
        setMaxWidth(Double.MAX_VALUE);
        managedProperty().bind(textProperty().isNotEmpty());
        visibleProperty().bind(managedProperty());
        say(text);
    }

    void say(String text) {
        String words = Ui.unitsKept(text);
        flow.getChildren().clear();
        for (String paragraph : words.split("\n\n")) {
            // The second line break stands alone in a line of small type: half a line between two paragraphs is enough.
            if (!flow.getChildren().isEmpty()) {
                add("\n", "notice-words");
                add("\n", "notice-gap");
            }
            Matcher move = MOVE.matcher(paragraph);
            int from = 0;
            while (move.find()) {
                add(paragraph.substring(from, move.start()), "notice-words");
                add(move.group(), move.group().startsWith("+") ? "notice-up" : "notice-down");
                from = move.end();
            }
            add(paragraph.substring(from), "notice-words");
        }
        setText(words);
        requestLayout();
    }

    private void add(String words, String style) {
        if (words.isEmpty()) return;
        Text run = new Text(words);
        run.getStyleClass().add(style);
        flow.getChildren().add(run);
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefWidth(double height) {
        return snapSizeX(flow.prefWidth(-1));
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefHeight(double width) {
        return snapSizeY(flow.prefHeight(width));
    }

    /** Never less than all of it. */
    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected void layoutChildren() {
        flow.resizeRelocate(0, 0, getWidth(), getHeight());
    }
}
