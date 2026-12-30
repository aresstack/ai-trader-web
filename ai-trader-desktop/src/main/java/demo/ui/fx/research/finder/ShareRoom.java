package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Where a window of the product search shows what it found for a share, and what stands there while it has nothing to
 * show: the question for a share, what is going on, or why there is nothing. It knows which share the window is about:
 * a product chosen elsewhere leads to what moves it, and where nobody knows that, the user is asked once.
 */
final class ShareRoom extends StackPane implements AutoCloseable {
    private static final double QUESTION_WIDTH = 360;

    private final FinderDesk desk;
    private final String question;
    private final Node content;
    private final Consumer<Instrument> onShare;
    private final EmptyState empty = new EmptyState(Icons.SEARCH, "");
    private final VBox instead = new VBox(8, empty);
    private final Subscription links;
    private Instrument selected, share;
    private ProductLink link;
    private ProductView asking;
    private Node search;
    private Runnable changed = () -> { }, product = () -> { };
    private boolean closed;

    /**
     * @param question what the window asks while it has no share
     * @param onShare  told another share to look at, null for none; the room asks its question by itself then
     */
    ShareRoom(FinderDesk desk, String question, Node content, Consumer<Instrument> onShare) {
        this.desk = desk;
        this.question = question;
        this.content = content;
        this.onShare = onShare;
        instead.setAlignment(Pos.CENTER);
        instead.setMinSize(0, 0);
        getChildren().addAll(content, instead);
        setMinSize(0, 0);
        links = desk.links().onChange(next -> Platform.runLater(() -> linked(next)));
        withoutShare();
    }

    /** What a share is chosen with while the window has none. */
    void offer(Node field) {
        search = field;
        if (share == null && selected == null) withoutShare();
    }

    /** Told whenever the window is about another share, and when it has to ask for one. */
    void setOnChange(Runnable listener) {
        changed = listener;
    }

    /** Told when there is another product to look at although the share stays the same. */
    void setOnProduct(Runnable listener) {
        product = listener;
    }

    /** What the products are about; null while the window has none. */
    Instrument share() {
        return share;
    }

    /** The product that led to the share, when the window was opened with one and its terms are known. */
    Optional<DerivativeTerms> product() {
        return link == null || !link.product() || share == null ? Optional.empty() : link.terms();
    }

    /** Whether the user has to say first which share a product belongs to. */
    boolean asks() {
        return asking != null;
    }

    // ── The share ───────────────────────────────────────────────

    /** The security the window is about; a product stands for what moves it. */
    void follow(Instrument instrument) {
        selected = instrument;
        link = null;
        if (instrument == null) turn(null);
        else linked(desk.links().focus(instrument));
    }

    /** What moves the product shown elsewhere has become known. */
    private void linked(ProductLink next) {
        if (closed || selected == null || !InstrumentRef.of(next.instrument()).sameInstrument(InstrumentRef.of(selected))) return;
        boolean more = link == null || !link.terms().equals(next.terms());
        link = next;
        if (!next.product() || next.known()) {
            boolean same = share != null && InstrumentRef.of(share).sameInstrument(InstrumentRef.of(next.subject()));
            turn(next.subject());
            if (same && more && next.product()) product.run();
            return;
        }
        // What was there before stays until it is clear what the product belongs to.
        if (next.state() == ProductLink.State.SEARCHING) {
            if (share == null) loading("Der Basiswert von " + selected.name() + " wird gesucht …");
            return;
        }
        turn(null);
        ask(next);
    }

    /** Nobody knows the underlying: the user says it once, and the whole program knows it from then on. */
    private void ask(ProductLink unknown) {
        nothing("Zu welcher Aktie gehört " + selected.name() + "?");
        ProductView small = ProductView.of(desk.context().research(), ProductView.Size.SMALL);
        small.setMaxWidth(QUESTION_WIDTH);
        small.show(unknown.instrument());
        asking = small;
        instead.getChildren().setAll(empty, small);
        changed.run();
    }

    /** The question for the underlying is over. */
    private void answered() {
        if (asking != null) asking.close();
        asking = null;
    }

    private void turn(Instrument next) {
        if (next != null && share != null && InstrumentRef.of(next).sameInstrument(InstrumentRef.of(share))) {
            share = next;
            return;
        }
        share = next;
        if (next == null) withoutShare();
        onShare.accept(next);
        changed.run();
    }

    // ── What stands there ───────────────────────────────────────

    private void withoutShare() {
        nothing(question);
        if (search != null) instead.getChildren().setAll(empty, search);
    }

    /** One sentence instead of the content; a reason and something to do about it can be added to what is returned. */
    EmptyState nothing(String text) {
        answered();
        instead.getChildren().setAll(empty);
        instead(true);
        return empty.show(Icons.SEARCH, text).reason(null).action(null, null);
    }

    void loading(String text) {
        answered();
        instead.getChildren().setAll(empty);
        instead(true);
        empty.loading(text).reason(null).action(null, null);
    }

    void content() {
        answered();
        instead(false);
    }

    boolean showsContent() {
        return content.isVisible();
    }

    private void instead(boolean shown) {
        instead.setVisible(shown);
        content.setVisible(!shown);
    }

    @Override public void close() {
        closed = true;
        answered();
        links.close();
    }
}
