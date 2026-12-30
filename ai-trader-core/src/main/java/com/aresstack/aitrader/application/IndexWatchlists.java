package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.IndexMemberResolver;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Watchlists that mirror an index: created from the collected members and brought in line with
 * every newer snapshot, so members that joined appear and members that left disappear. Manual
 * watchlists are never touched.
 *
 * <p>Blocking and UI independent: callers run it on a worker. Members are resolved to listings
 * through the {@link IndexMemberResolver}; unresolved members are reported, not invented.
 */
public final class IndexWatchlists {
    private final IndexDirectory directory;
    private final Watchlists watchlists;
    private final List<IndexPreset> presets;
    private final Clock clock;

    /** Where a preset stands: catalog entry, latest member snapshot and the list that follows it. */
    public record PresetState(IndexPreset preset, Optional<MarketIndex> index, Optional<IndexComposition> composition,
                              Optional<Watchlist> watchlist) {
        public String name() {
            return index.map(MarketIndex::name).orElse(preset.name());
        }
    }

    /**
     * Outcome of one synchronisation.
     *
     * @param created    true when the watchlist was created by this call
     * @param complete   false when the snapshot was incomplete, so no member was removed
     * @param unresolved members the broker could not resolve; they are missing from the list
     */
    public record SyncResult(Watchlist watchlist, boolean created, boolean complete, List<String> added,
                             List<String> removed, List<String> unresolved) {
        public SyncResult {
            added = List.copyOf(added);
            removed = List.copyOf(removed);
            unresolved = List.copyOf(unresolved);
        }

        public String summary() {
            String text = watchlist.name() + ": " + (created ? watchlist.entries().size() + " Werte übernommen"
                    : added.size() + " neu, " + removed.size() + " entfernt");
            if (!unresolved.isEmpty()) text += ", " + unresolved.size() + " nicht beim Broker gefunden";
            if (!complete) text += " (Mitgliederliste unvollständig, nichts entfernt)";
            return text;
        }
    }

    public IndexWatchlists(IndexDirectory directory, Watchlists watchlists) {
        this(directory, watchlists, IndexPreset.GERMAN_BENCHMARKS, Clock.systemUTC());
    }

    public IndexWatchlists(IndexDirectory directory, Watchlists watchlists, List<IndexPreset> presets, Clock clock) {
        this.directory = Objects.requireNonNull(directory, "directory");
        this.watchlists = Objects.requireNonNull(watchlists, "watchlists");
        this.presets = List.copyOf(presets);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public List<IndexPreset> presets() {
        return presets;
    }

    /** Every preset resolved against the stored catalog; missing data stays empty. */
    public List<PresetState> states() {
        IndexCatalog catalog = directory.catalog();
        List<PresetState> result = new ArrayList<>();
        for (IndexPreset preset : presets) {
            Optional<MarketIndex> index = preset.resolve(catalog);
            String isin = index.map(MarketIndex::isin).orElse(preset.isin());
            result.add(new PresetState(preset, index, directory.composition(isin), linked(isin)));
        }
        return result;
    }

    /** The watchlist that follows the index, if one exists. */
    public Optional<Watchlist> linked(String indexIsin) {
        return watchlists.all().stream()
                .filter(list -> list.index().map(link -> link.indexIsin().equalsIgnoreCase(indexIsin)).orElse(false))
                .findFirst();
    }

    /**
     * Index memberships for display: member ISIN (upper case) to the names of the preset and
     * linked indexes whose latest snapshot lists it. Read once per view, not per row.
     */
    public Map<String, List<String>> memberships() {
        IndexCatalog catalog = directory.catalog();
        Set<String> indexIsins = new LinkedHashSet<>();
        for (IndexPreset preset : presets) indexIsins.add(preset.resolve(catalog).map(MarketIndex::isin).orElse(preset.isin()));
        for (Watchlist list : watchlists.all()) list.index().ifPresent(link -> indexIsins.add(link.indexIsin()));
        Map<String, List<String>> result = new HashMap<>();
        for (String indexIsin : indexIsins) {
            directory.composition(indexIsin).ifPresent(composition -> composition.members().forEach(member ->
                    result.computeIfAbsent(key(member.isin()), ignored -> new ArrayList<>()).add(composition.indexName())));
        }
        result.replaceAll((isin, names) -> List.copyOf(names));
        return Map.copyOf(result);
    }

    /**
     * Collect the index's members from the provider (the catalog first when it lacks the index)
     * and bring its watchlist in line, creating the list when there is none.
     */
    public SyncResult refreshAndSynchronize(IndexPreset preset, IndexMemberResolver resolver) {
        Optional<MarketIndex> index = preset.resolve(directory.catalog());
        if (index.isEmpty()) index = preset.resolve(directory.refreshCatalog());
        MarketIndex resolved = index.orElseThrow(() ->
                new IllegalStateException(preset.name() + " ist im Indexkatalog des Anbieters nicht enthalten."));
        return refreshAndSynchronize(resolved.isin(), resolver);
    }

    public SyncResult refreshAndSynchronize(String indexIsin, IndexMemberResolver resolver) {
        directory.refreshComposition(indexIsin);
        return synchronize(indexIsin, resolver);
    }

    /**
     * Bring the index's watchlist in line with the latest stored snapshot, creating it at the end
     * when there is none. Members are matched by ISIN; entries the user added without an ISIN stay.
     * Removals are only taken from complete snapshots.
     *
     * @throws IllegalStateException when no members were collected yet, or a new list would be empty
     */
    public SyncResult synchronize(String indexIsin, IndexMemberResolver resolver) {
        return synchronize(indexIsin, resolver, Integer.MAX_VALUE);
    }

    /**
     * For an untouched installation (no index watchlist, no entry in any list) create the watchlists
     * of every preset whose members are already collected, ahead of the empty default list.
     * Afterwards, or as soon as the user has entries of their own, this does nothing.
     */
    public List<SyncResult> provisionDefaults(IndexMemberResolver resolver) {
        if (!untouched()) return List.of();
        List<SyncResult> results = new ArrayList<>();
        int position = 0;
        for (PresetState state : states()) {
            if (state.composition().map(composition -> composition.members().isEmpty()).orElse(true)) continue;
            try {
                results.add(synchronize(state.composition().get().indexIsin(), resolver, position));
                position++;
            } catch (RuntimeException failure) {
                // Not resolvable now (e.g. broker offline); the next trigger tries again while untouched.
            }
        }
        return results;
    }

    /** No index watchlist exists and no list has entries: the state of a fresh installation. */
    public boolean untouched() {
        return watchlists.all().stream().allMatch(list -> list.index().isEmpty() && list.entries().isEmpty());
    }

    private SyncResult synchronize(String indexIsin, IndexMemberResolver resolver, int position) {
        Objects.requireNonNull(resolver, "resolver");
        Optional<Watchlist> existing = linked(indexIsin);
        // A new list starts from the best list that is known, an existing one also takes in what an incomplete reading names.
        IndexComposition composition = existing.flatMap(list -> directory.lastReading(indexIsin))
                .filter(snapshot -> !snapshot.members().isEmpty())
                .or(() -> directory.composition(indexIsin))
                .filter(snapshot -> !snapshot.members().isEmpty())
                .orElseThrow(() -> new IllegalStateException("Mitglieder von " + name(indexIsin) + " sind noch nicht erfasst."));
        Set<String> present = new HashSet<>();
        existing.ifPresent(list -> list.entries().forEach(entry -> { if (!entry.isin().isEmpty()) present.add(key(entry.isin())); }));

        // Resolve outside any lock: one broker search per new member.
        List<WatchlistEntry> resolved = new ArrayList<>();
        List<String> unresolved = new ArrayList<>();
        for (IndexMember member : composition.members()) {
            if (present.contains(key(member.isin()))) continue;
            try {
                Optional<WatchlistEntry> entry = resolver.resolve(member);
                if (entry.isPresent()) resolved.add(withIsin(entry.get(), member.isin()));
                else unresolved.add(member.name());
            } catch (RuntimeException failure) {
                unresolved.add(member.name());
            }
        }

        IndexWatchlistLink link = new IndexWatchlistLink(composition.indexIsin(), composition.indexName(),
                composition.collectedAt(), clock.instant());
        synchronized (watchlists) {
            Optional<Watchlist> current = linked(indexIsin);
            // An overlapping synchronisation may already have applied a newer snapshot: never go back.
            boolean stale = current.flatMap(Watchlist::index)
                    .map(applied -> applied.compositionAt().isAfter(composition.collectedAt())).orElse(false);
            if (stale) return new SyncResult(current.get(), false, composition.complete(), List.of(), List.of(), List.of());
            Set<String> members = new HashSet<>();
            composition.members().forEach(member -> members.add(key(member.isin())));
            List<WatchlistEntry> entries = new ArrayList<>();
            List<String> removed = new ArrayList<>();
            for (WatchlistEntry entry : current.map(Watchlist::entries).orElse(List.of())) {
                boolean left = !entry.isin().isEmpty() && !members.contains(key(entry.isin()));
                if (left && composition.complete()) removed.add(entry.instrumentName());
                else entries.add(entry);
            }
            List<String> added = new ArrayList<>();
            for (WatchlistEntry entry : resolved) {
                boolean duplicate = entries.stream().anyMatch(kept -> kept.listing().id().equals(entry.listing().id())
                        || (!kept.isin().isEmpty() && key(kept.isin()).equals(key(entry.isin()))));
                if (duplicate) continue;
                entries.add(entry);
                added.add(entry.instrumentName());
            }
            if (current.isPresent()) {
                Watchlist updated = watchlists.replace(current.get().withEntries(entries).withIndex(link));
                return new SyncResult(updated, false, composition.complete(), added, removed, unresolved);
            }
            if (entries.isEmpty()) {
                throw new IllegalStateException("Kein Mitglied von " + composition.indexName() + " beim Broker gefunden.");
            }
            Watchlist created = watchlists.insert(new Watchlist(UUID.randomUUID().toString(),
                    uniqueName(composition.indexName()), entries, link), position);
            return new SyncResult(created, true, composition.complete(), added, removed, unresolved);
        }
    }

    private String uniqueName(String base) {
        Set<String> taken = new HashSet<>();
        watchlists.all().forEach(list -> taken.add(list.name()));
        if (!taken.contains(base)) return base;
        String candidate = base + " (Index)";
        int counter = 2;
        while (taken.contains(candidate)) candidate = base + " (Index " + counter++ + ")";
        return candidate;
    }

    private String name(String indexIsin) {
        return directory.catalog().byIsin(indexIsin).map(MarketIndex::name).orElse(indexIsin);
    }

    private static WatchlistEntry withIsin(WatchlistEntry entry, String isin) {
        return entry.isin().isEmpty() ? new WatchlistEntry(entry.instrumentName(), entry.listing(), entry.group(), isin, entry.wkn()) : entry;
    }

    private static String key(String isin) {
        return isin.strip().toUpperCase(Locale.ROOT);
    }
}
