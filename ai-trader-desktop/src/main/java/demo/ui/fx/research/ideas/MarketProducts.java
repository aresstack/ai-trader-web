package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.ProductPrice;
import com.aresstack.aitrader.domain.ideas.TradeIdea;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the idea in front can be followed with at the prices of this moment. The search runs while the idea is looked
 * at; what it found stays for some minutes, so whoever goes back and forth between ideas asks nobody again. For the
 * JavaFX thread.
 */
final class MarketProducts implements AutoCloseable {
    private static final Duration FRESH = Duration.ofMinutes(5);

    /** @param price whether the product costs more than usual; empty when that is unknown */
    record Offer(IdeaProduct product, Optional<ProductPrice> price) {
    }

    private record Found(List<Offer> offers, long at) {
    }

    private final TradeIdeas ideas;
    private final Map<String, Found> found = new HashMap<>();
    private Search search;

    MarketProducts(TradeIdeas ideas) {
        this.ideas = ideas;
    }

    /** What is known for an idea, however old. */
    List<Offer> of(TradeIdea idea) {
        Found known = found.get(idea.id());
        return known == null ? List.of() : known.offers();
    }

    /** Looks for the products of this idea unless that was done just now, and stops looking for those of another. */
    void look(TradeIdea idea, Runnable onMore) {
        if (search != null && search.idea.id().equals(idea.id())) return;
        stop();
        Found known = found.get(idea.id());
        if (known != null && System.nanoTime() - known.at() < FRESH.toNanos()) return;
        search = new Search(idea, onMore);
        search.begin();
    }

    /** Nothing is looked for any more; what was found stays. */
    void stop() {
        if (search != null) search.end();
        search = null;
    }

    private final class Search {
        private final TradeIdea idea;
        private final Runnable onMore;
        private Subscription subscription;
        private boolean over;

        Search(TradeIdea idea, Runnable onMore) {
            this.idea = idea;
            this.onMore = onMore;
        }

        void begin() {
            IdeasDesk.aside(() -> {
                Subscription begun = ideas.products(idea, products -> {
                    List<Offer> offers = products.stream().map(product -> new Offer(product, ideas.price(idea, product))).toList();
                    IdeasDesk.ui(() -> hear(offers));
                });
                IdeasDesk.ui(() -> {
                    subscription = begun;
                    if (over) begun.close();
                });
            });
        }

        private void hear(List<Offer> offers) {
            if (over) return;
            found.put(idea.id(), new Found(offers, System.nanoTime()));
            onMore.run();
        }

        void end() {
            over = true;
            if (subscription != null) subscription.close();
        }
    }

    @Override public void close() {
        stop();
    }
}
