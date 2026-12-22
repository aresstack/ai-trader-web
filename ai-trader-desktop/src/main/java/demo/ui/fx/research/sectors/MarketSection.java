package demo.ui.fx.research.sectors;

import javafx.scene.Node;

/** One switchable view of the market overview, e.g. the event calendar or the screener. */
public interface MarketSection extends AutoCloseable {
    Node node();

    /** Called each time the user switches to the section. */
    default void shown() {
    }

    @Override default void close() {
    }

    static MarketSection of(Node node, Runnable close) {
        return new MarketSection() {
            @Override public Node node() {
                return node;
            }

            @Override public void close() {
                close.run();
            }
        };
    }
}
