package demo.ui.fx.ui;

import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.MenuItem;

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
    private static final String KEY = Terms.class.getName(), LIST = KEY + ".list";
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

    /** The same for an entry of a list: the card opens beside the list, so that it covers none of the other entries. */
    public static <N extends Node> N explain(N entry, String term, Node list) {
        entry.getProperties().put(LIST, list);
        return explain(entry, term);
    }

    /** "Was ist das?" for the right-click menu of something that carries a name but has no room to explain it: opens the whole entry. */
    public static MenuItem question(String term) {
        MenuItem question = new MenuItem("Was ist das?");
        question.setId("term-question");
        question.setDisable(more == null);
        question.setOnAction(event -> more.accept(term));
        return question;
    }

    /** The term named at this node. */
    public static Optional<String> termOf(Node node) {
        return Optional.ofNullable(node == null || !node.hasProperties() ? null : (String) node.getProperties().get(KEY));
    }

    /** What the card of this node says now; empty when the node explains itself or nobody knows the term. */
    static Optional<String> explanation(Node node) {
        if (node instanceof Control control && control.getTooltip() != null) return Optional.empty();
        return termOf(node).flatMap(Terms::of);
    }

    /** The list this node is an entry of; empty when it stands by itself. */
    static Optional<Node> listOf(Node node) {
        return Optional.ofNullable(node.hasProperties() ? (Node) node.getProperties().get(LIST) : null);
    }

    static Consumer<String> more() {
        return more;
    }
}
