package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductLink.State;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import javafx.application.Platform;

import java.util.function.Consumer;

/**
 * What a window tells about while an instrument is chosen in it. That is the instrument itself, except in a window that
 * shows the share or index behind a warrant or a certificate ({@link PanelState#showsUnderlying()}). While nobody knows
 * yet what is behind the product such a window waits. Where only the user can tell, it asks; a chart shows the prices
 * of the product meanwhile, a window about the company has nothing to tell without the answer.
 *
 * <p>A trade plan is about both, what is bought and what it moves with: it gets the product and names the share as well.
 *
 * <p>The window's instrument stays the one that was chosen: its title, its star and the windows linked to it name the
 * product. Everything here happens on the JavaFX thread.
 */
final class ShownInstrument implements AutoCloseable {
    private final ProductLinks links;
    private final Consumer<Selection> content;
    private final Runnable told;
    /** Whether the kind of window has any use for the underlying; the others never ask for it. */
    private final boolean asks;
    /** Whether the product has something to show in the window by itself. */
    private final boolean either;
    /** Whether the window gets the product and tells about the share behind it as well. */
    private final boolean both;
    /** Whether the window sets the figures of the share against its price and is told where it is traded; a chart finds the best venue by itself. */
    private final boolean venue;
    private final Subscription news;
    private boolean underlying;
    private boolean closed;
    private Selection chosen, shown;
    private ProductLink link;

    /**
     * @param content gets what the window is to show, null for nothing
     * @param told    runs whenever something else is known about the instrument chosen
     */
    ShownInstrument(PanelState state, ProductLinks links, Consumer<Selection> content, Runnable told) {
        this.links = links;
        this.content = content;
        this.told = told;
        either = state.kind().choosesUnderlying();
        both = state.kind() == PanelKind.TRADE_PLAN;
        asks = either || both || state.showsUnderlying();
        venue = state.kind() == PanelKind.COMPANY;
        underlying = state.showsUnderlying();
        news = asks ? links.onChange(changed -> Platform.runLater(() -> changed(changed))) : () -> { };
    }

    /** The user, or the window this one follows, chose an instrument; null for none. */
    void choose(Selection selection) {
        chosen = selection;
        link = asks && selection != null ? links.focus(selection.instrument()) : null;
        Selection next = next();
        // The very instrument chosen is handed on every time; the share behind two warrants stays on screen.
        if (next == chosen || !shows(next)) show(next);
    }

    /** The window waits for this instrument, e.g. before the login: what is behind it may be known from the last time. */
    void expect(Instrument instrument) {
        if (chosen == null) link = asks && instrument != null ? links.find(instrument) : null;
    }

    /** The window's settings have changed. */
    void apply(PanelState state) {
        if (underlying == state.showsUnderlying()) return;
        underlying = state.showsUnderlying();
        update();
    }

    private void changed(ProductLink changed) {
        if (closed || chosen == null || !InstrumentRef.of(changed.instrument()).sameInstrument(InstrumentRef.of(chosen.instrument()))) return;
        link = links.find(chosen.instrument());
        update();
        told.run();
    }

    private void update() {
        Selection next = next();
        if (!shows(next)) show(next);
    }

    private void show(Selection next) {
        shown = next;
        content.accept(next);
    }

    private Selection next() {
        if (chosen == null || !underlying || !product()) return chosen;
        if (link.known()) return new Selection(link.subject(), venue ? link.listing().filter(this::ofSubject).orElse(null) : null);
        return either && open() ? chosen : null;
    }

    private boolean ofSubject(Listing listing) {
        return listing.instrumentId().equals(link.subject().id());
    }

    /** Whether the window shows this already. At which venue it has the share behind a product makes no difference, as long as it has one. */
    private boolean shows(Selection next) {
        if (next == null || shown == null) return next == shown;
        return next.instrument().id().equals(shown.instrument().id()) && next.instrument().isin().equals(shown.instrument().isin())
                && (next.listing() == null || shown.listing() != null);
    }

    /** Whether the instrument chosen follows another one. */
    boolean product() {
        return link != null && link.product();
    }

    /** What is known about the instrument chosen; null in a window that never asks. */
    ProductLink link() {
        return link;
    }

    /** The share or index the window tells about besides the product chosen, or instead of it; null while it has only that one. */
    Instrument behind() {
        return (underlying || both) && product() && link.known() ? link.subject() : null;
    }

    /** Whether the window waits for the answer what is behind the product. */
    boolean waiting() {
        return chosen != null && underlying && product() && link.state() == State.SEARCHING;
    }

    /** Whether it takes the user to say what is behind the product. */
    boolean open() {
        return chosen != null && underlying && product() && (link.state() == State.AMBIGUOUS || link.state() == State.UNKNOWN);
    }

    @Override public void close() {
        closed = true;
        news.close();
    }
}
