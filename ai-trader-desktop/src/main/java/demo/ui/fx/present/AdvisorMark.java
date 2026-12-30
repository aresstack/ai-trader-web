package demo.ui.fx.present;

import javafx.scene.Node;

/** What an advisor puts over the windows itself: its frame and the card of a step. It is no part of any window. */
final class AdvisorMark {
    private static final String MARK = "aitrader.advisor.mark";

    private AdvisorMark() {
    }

    static <N extends Node> N of(N node) {
        node.getProperties().put(MARK, Boolean.TRUE);
        return node;
    }

    static boolean is(Node node) {
        return node.hasProperties() && Boolean.TRUE.equals(node.getProperties().get(MARK));
    }
}
