package demo.ui.fx.research.today;

import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** What the very first start shows instead of empty cards: the ways to begin, next to each other. */
final class WelcomeView extends Region {
    static final double HEIGHT = 84;

    /**
     * @param title what the user does, e.g. "Bei comdirect anmelden"
     * @param gain  what they get for it, in a few words
     */
    record Invitation(String icon, String title, String gain, Runnable accept) {
    }

    private final List<Button> buttons = new ArrayList<>();

    WelcomeView(List<Invitation> invitations) {
        getStyleClass().add("today-welcome");
        for (Invitation invitation : invitations) {
            Label title = new Label(invitation.title());
            title.getStyleClass().add("title");
            Label gain = new Label(invitation.gain());
            gain.getStyleClass().add("gain");
            VBox words = new VBox(2, title, gain);
            words.setAlignment(Pos.CENTER_LEFT);
            HBox content = new HBox(14, Icons.of(invitation.icon(), 30), words);
            content.setAlignment(Pos.CENTER_LEFT);
            // The text belongs to the button too, so that a reader of the screen and an advisor can name it.
            Button button = new Button(invitation.title(), content);
            button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            button.getStyleClass().add("invitation");
            button.setAlignment(Pos.CENTER_LEFT);
            button.setMinSize(0, 0);
            button.setOnAction(event -> invitation.accept().run());
            buttons.add(button);
            getChildren().add(button);
        }
    }

    @Override protected double computePrefHeight(double width) {
        int rows = rows(width);
        return rows * HEIGHT + (rows - 1) * PageFit.GAP;
    }

    private int rows(double width) {
        int columns = Math.max(1, Math.min(buttons.size(), (int) (width / 300)));
        return (buttons.size() + columns - 1) / columns;
    }

    @Override protected void layoutChildren() {
        int columns = (int) Math.ceil(buttons.size() / (double) rows(getWidth()));
        double each = Math.floor((getWidth() - (columns - 1) * PageFit.GAP) / columns);
        for (int i = 0; i < buttons.size(); i++) {
            buttons.get(i).resizeRelocate(i % columns * (each + PageFit.GAP), i / columns * (HEIGHT + PageFit.GAP), each, HEIGHT);
        }
    }
}
