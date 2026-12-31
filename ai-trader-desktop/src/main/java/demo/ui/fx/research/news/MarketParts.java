package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.news.story.MarketPart;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Place;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Which companies belong to the place and the line of business the news are narrowed to. */
final class MarketParts implements AutoCloseable {
    /** The members of an index as far as they were known when it was last looked up. */
    private record Index(String isin, Set<String> members) {
    }

    /** Null where nobody knows an index. */
    private final IndexDirectory indexes;
    private final StockSectors sectors;
    private final Subscription subscription;
    private volatile Index known = new Index("", Set.of());

    /** @param changed called on any thread once the members of the index looked up last are others */
    MarketParts(IndexDirectory indexes, StockSectors sectors, Runnable changed) {
        this.indexes = indexes;
        this.sectors = sectors;
        subscription = indexes == null ? () -> { } : indexes.observe(event -> {
            if (!(event instanceof IndexDirectory.Event.CompositionUpdated updated) || !updated.composition().indexIsin().equalsIgnoreCase(known.isin())) return;
            known = new Index("", Set.of());
            changed.run();
        });
    }

    /** Reads the members of an index from disk; never to be called on the interface thread. */
    MarketPart of(MarketScope scope) {
        return new MarketPart(scope, members(scope.place()), sectors::find);
    }

    private Set<String> members(Place place) {
        if (indexes == null || place == null || !place.isIndex()) return Set.of();
        Index at = known;
        if (at.isin().equals(place.index())) return at.members();
        // A few of many members would say less than the countries they come from.
        Set<String> members = indexes.composition(place.index()).filter(list -> !list.fragment()).stream().flatMap(list -> list.members().stream())
                .map(IndexMember::isin).collect(Collectors.toUnmodifiableSet());
        known = new Index(place.index(), members);
        return members;
    }

    /** Why the news cannot be narrowed to a place; empty when they can. */
    static Optional<String> obstacle(MarketPart part) {
        Place place = part.scope().place();
        return place != null && place.countries().isEmpty() && part.members().isEmpty()
                ? Optional.of("Welche Werte zu „" + place.name() + "“ gehören, weiß das Programm gerade nicht.") : Optional.empty();
    }

    @Override public void close() {
        subscription.close();
    }
}
