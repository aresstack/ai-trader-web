package demo.ui.fx.research.alerts;

import demo.ui.fx.DemoDesk;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import java.util.List;
import java.util.stream.Collectors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;

/** The cards at the lower right of the running program, read and used as the user does. */
final class Cards {
    private final DemoDesk program;

    Cards(DemoDesk program) {
        this.program = program;
    }

    /** What each card says, the oldest first: "Demo Industrie AG unter 98,50 € | 11:30 | 98,42 €, −1,8 % heute". */
    List<String> all() throws Exception {
        return onFx(() -> nodes().stream().map(Cards::words).toList());
    }

    /** Waits for the card that says this. */
    String saying(String words) throws Exception {
        await("a card says: " + words, () -> all().stream().anyMatch(card -> card.contains(words)));
        return all().stream().filter(card -> card.contains(words)).findFirst().orElseThrow();
    }

    boolean any(String words) throws Exception {
        return all().stream().anyMatch(card -> card.contains(words));
    }

    /** Presses a button of the card that says this. */
    void press(String words, String button) throws Exception {
        saying(words);
        onFx(() -> {
            node(words).lookupAll(".notice-action").stream().filter(node -> node instanceof ButtonBase action && button.equals(action.getText()))
                    .map(ButtonBase.class::cast).findFirst().orElseThrow().fire();
            return null;
        });
    }

    /** Clicks the card that says this. */
    void click(String words) throws Exception {
        saying(words);
        onFx(() -> {
            click(node(words));
            return null;
        });
    }

    /** Clicks this one line of a card that is about several things. */
    void follow(String line) throws Exception {
        saying(line);
        onFx(() -> {
            click(node(line).lookupAll(".notice-lines .notice-text").stream().filter(one -> plain(((Labeled) one).getText()).contains(line)).findFirst().orElseThrow());
            return null;
        });
    }

    private static void click(Node node) {
        node.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false, false, false, false,
                true, false, false, true, false, true, null));
    }

    /** A picture once the cards have come in. */
    void shot(String name) throws Exception {
        Thread.sleep(450);
        program.shot(name);
    }

    private List<Node> nodes() {
        return List.copyOf(program.stage().getScene().getRoot().lookupAll(".notice-card"));
    }

    private Node node(String words) {
        return nodes().stream().filter(card -> words(card).contains(words)).findFirst().orElseThrow();
    }

    private static String words(Node card) {
        return card.lookupAll(".label").stream().filter(Labeled.class::isInstance).map(label -> ((Labeled) label).getText())
                .filter(text -> text != null && !text.isBlank()).map(Cards::plain).collect(Collectors.joining(" | "));
    }

    /** A number and its unit are kept on one line by a space of their own. */
    private static String plain(String text) {
        return text.replace('\u00a0', ' ');
    }
}
