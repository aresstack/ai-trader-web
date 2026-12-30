package demo.ui.fx.settings;

import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * One sheet of a settings page: its cards, one below the other, in the scroll container every sheet has. The
 * cards take the width of the window and wrap; only the vertical scroll bar exists, and only while it is needed.
 */
final class SettingsSheet {
    private final String title;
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
        cards.getChildren().add(section.card());
        return section;
    }

    Region view() {
        return scroll;
    }

    double heightFor(double width) {
        return Math.ceil(cards.prefHeight(width));
    }
}
