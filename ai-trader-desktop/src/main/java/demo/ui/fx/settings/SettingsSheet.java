package demo.ui.fx.settings;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One sheet of a settings page: its cards, one below the other, in the scroll container every sheet has. The
 * cards take the width of the window and wrap; only the vertical scroll bar exists, and only while it is needed.
 */
final class SettingsSheet {
    /** What stays visible above a node that was scrolled to. */
    private static final double MARGIN = 40;

    private final String title;
    private final List<SettingsSection> sections = new ArrayList<>();
    private final VBox cards = new VBox();
    private final ScrollPane scroll = new ScrollPane(cards);

    SettingsSheet(String title) {
        this.title = title;
        cards.getStyleClass().add("settings-cards");
        // Never wider than the window: without this, a wide row would push the cards out to the right.
        cards.setMinWidth(0);
        scroll.getStyleClass().add("settings-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.setMinSize(0, 0);
    }

    String title() {
        return title;
    }

    SettingsSection section(String heading) {
        SettingsSection section = new SettingsSection(heading);
        sections.add(section);
        cards.getChildren().add(section.card());
        return section;
    }

    /** The cards, from top to bottom. */
    List<SettingsSection> sections() {
        return Collections.unmodifiableList(sections);
    }

    Region view() {
        return scroll;
    }

    /** The node of this sheet with the given id, or null. */
    Node find(String nodeId) {
        return cards.lookup("#" + nodeId);
    }

    /**
     * Scrolls to the node unless the whole sheet is visible anyway. While the sheet still grows, because what stands
     * on it is only being asked for, the node stays in sight; that ends as soon as the user does something here.
     */
    void reveal(Node node) {
        ChangeListener<Object> grown = (observable, before, now) -> Platform.runLater(() -> bring(node));
        cards.heightProperty().addListener(grown);
        scroll.viewportBoundsProperty().addListener(grown);
        scroll.addEventFilter(InputEvent.ANY, new EventHandler<>() {
            @Override public void handle(InputEvent event) {
                if (event.getEventType() != ScrollEvent.SCROLL && event.getEventType() != MouseEvent.MOUSE_PRESSED
                        && event.getEventType() != KeyEvent.KEY_PRESSED) return;
                cards.heightProperty().removeListener(grown);
                scroll.viewportBoundsProperty().removeListener(grown);
                scroll.removeEventFilter(InputEvent.ANY, this);
            }
        });
        bring(node);
    }

    private void bring(Node node) {
        double hidden = cards.getHeight() - scroll.getViewportBounds().getHeight();
        if (hidden <= 0) return;
        double top = cards.sceneToLocal(node.localToScene(node.getBoundsInLocal())).getMinY() - MARGIN;
        scroll.setVvalue(Math.max(0, Math.min(1, top / hidden)));
    }

    double heightFor(double width) {
        return Math.ceil(cards.prefHeight(width));
    }
}
