package demo.ui.fx.ui;

import javafx.scene.Node;
import javafx.scene.control.Control;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Explains a technical term where it stands. A window names the term at the field that shows it
 * ({@code Terms.explain(label, "Omega")}); the glossary supplies the words, so every window explains the same
 * term the same way and none carries explanatory text of its own. Resting the mouse on the field shows the
 * explanation in a small card, whose "Mehr" leads to the whole entry.
 *
 * <p>Without a glossary, or for a term it does not know, nothing happens.
 */
public final class Terms {
    private static final String KEY = Terms.class.getName();
    private static volatile Function<String, Optional<String>> glossary = term -> Optional.empty();
    private static volatile Consumer<String> more;

    private Terms() {
    }

    /** @param source the short explanation of a term in one or two sentences, empty when unknown */
    public static void setGlossary(Function<String, Optional<String>> source) {
        glossary = source == null ? term -> Optional.empty() : source;
    }

    /** @param opens shows the whole entry of a term; null when there is nothing to open */
    public static void setMore(Consumer<String> opens) {
        more = opens;
    }

    /** The short explanation of a term, if the glossary knows it. */
    public static Optional<String> of(String term) {
        return term == null || term.isBlank() ? Optional.empty() : glossary.apply(term.strip());
    }

    /** Names the term this node shows and explains it on hover; a tooltip the node already has stays. */
    public static <N extends Node> N explain(N node, String term) {
        boolean known = node.getProperties().put(KEY, term) != null;
        if (!known) TermCard.watch(node);
        // Named only now that the mouse is there already, as a table does with its titles.
        if (!known && node.isHover()) TermCard.entered(node);
        return node;
    }

    /** The term named at this node, e.g. for "What does this mean?" in a right-click menu. */
    public static Optional<String> termOf(Node node) {
        return Optional.ofNullable(node == null || !node.hasProperties() ? null : (String) node.getProperties().get(KEY));
    }

    /** What the card of this node says now; empty when the node explains itself or nobody knows the term. */
    static Optional<String> explanation(Node node) {
        if (node instanceof Control control && control.getTooltip() != null) return Optional.empty();
        return termOf(node).flatMap(Terms::of);
    }

    static Consumer<String> more() {
        return more;
    }
}
