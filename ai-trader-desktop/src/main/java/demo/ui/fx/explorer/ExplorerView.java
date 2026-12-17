package demo.ui.fx.explorer;

import javafx.scene.Node;

/** Content of one market explorer mode. */
public interface ExplorerView extends AutoCloseable {
    Node node();

    /** Called when the mode becomes visible, e.g. to focus its search field. */
    default void activate() {
    }

    @Override void close();
}
