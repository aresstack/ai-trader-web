package demo.ui.fx.research.today;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * What the very first start shows above the cards: the ways to begin, next to each other. Each one goes once it has been
 * taken or closed, the one to sign in as soon as somebody has signed in.
 */
final class WelcomeView extends Region {
    static final double HEIGHT = 84;
    private static final double CORNER = 6;

    /**
     * @param title  what the user does, e.g. "Bei comdirect anmelden"
     * @param gain   what they get for it, in a few words
     * @param signIn leads to the login; it stays until that has worked
     */
    record Invitation(String icon, String title, String gain, boolean signIn, Runnable accept) {
    }

    private record Card(Invitation invitation, Button button, IconButton close) {
    }

    private final List<Card> open = new ArrayList<>();

    /** @param changed called when the user has taken or closed an invitation */
    WelcomeView(List<Invitation> invitations, Runnable changed) {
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
            IconButton close = new IconButton(Icons.CLOSE, "Nicht mehr zeigen");
            Card card = new Card(invitation, button, close);
            button.setOnAction(event -> {
                if (!invitation.signIn()) {
                    remove(card);
                    changed.run();
                }
                invitation.accept().run();
            });
            close.setOnAction(event -> {
                remove(card);
                changed.run();
            });
            open.add(card);
            getChildren().addAll(button, close);
        }
    }

    /** Whether an invitation is left. */
    boolean any() {
        return !open.isEmpty();
    }

    /** Whether the user is invited to sign in here. */
    boolean offersSignIn() {
        return open.stream().anyMatch(card -> card.invitation().signIn());
    }

    /** Somebody has signed in, here or during the setup. */
    void signedIn() {
        for (Card card : List.copyOf(open)) if (card.invitation().signIn()) remove(card);
    }

    private void remove(Card card) {
        open.remove(card);
        getChildren().removeAll(card.button(), card.close());
    }

    @Override protected double computePrefHeight(double width) {
        int rows = rows(width);
        return rows * HEIGHT + (rows - 1) * PageFit.GAP;
    }

    private int rows(double width) {
        int columns = Math.max(1, Math.min(open.size(), (int) (width / 300)));
        return (open.size() + columns - 1) / columns;
    }

    @Override protected void layoutChildren() {
        if (open.isEmpty()) return;
        int columns = (int) Math.ceil(open.size() / (double) rows(getWidth()));
        double each = Math.floor((getWidth() - (columns - 1) * PageFit.GAP) / columns);
        for (int i = 0; i < open.size(); i++) {
            double x = i % columns * (each + PageFit.GAP);
            double y = i / columns * (HEIGHT + PageFit.GAP);
            open.get(i).button().resizeRelocate(x, y, each, HEIGHT);
            IconButton close = open.get(i).close();
            double size = close.prefWidth(-1);
            close.resizeRelocate(x + each - size - CORNER, y + CORNER, size, size);
        }
    }
}
