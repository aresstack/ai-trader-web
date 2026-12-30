package demo.ui.fx.panel;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.workspace.DesktopContext;

/**
 * The price of the share or index behind a warrant, for a window about the warrant. It is followed at a venue of its own, so it
 * stays the same at every venue of the warrant, and at the next warrant on the same share. Everything here is called on the
 * screen's thread.
 */
final class ShareBehind implements AutoCloseable {
    private final DesktopContext context;
    private final Runnable changed;
    private final LiveFeeds feeds;
    private ProductLink link;
    /** The venue that is followed right now. */
    private Listing followed;
    private MarketDataSnapshot price;

    /** @param changed there is a new price */
    ShareBehind(DesktopContext context, Runnable changed) {
        this.context = context;
        this.changed = changed;
        feeds = new LiveFeeds(context.worker(), failure -> followed = null);
    }

    /** @param now the window's security and what it follows; null without one */
    void about(ProductLink now) {
        if (now == null || link == null || !now.subject().id().equals(link.subject().id())) price = null;
        link = now;
        follow();
    }

    /** Listens where there is something to listen to; to be called again whenever the connection has changed. The last price stays meanwhile. */
    void follow() {
        Listing venue = link == null || !link.product() || Offline.is(context.connection()) ? null : link.listing().orElse(null);
        if (venue != null && followed != null && venue.id().equals(followed.id())) return;
        feeds.end();
        followed = venue;
        if (venue != null) feeds.<MarketDataSnapshot>follow((value, failure) -> context.overview().subscribeMarketData(venue, value, failure), now -> {
            price = now;
            changed.run();
        });
    }

    /** The last price; null while there is none, and for a security that follows no other. */
    MarketDataSnapshot price() {
        return price;
    }

    @Override public void close() {
        feeds.close();
    }
}
