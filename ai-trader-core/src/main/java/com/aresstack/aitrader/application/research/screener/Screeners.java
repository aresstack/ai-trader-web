package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.application.research.screener.ScreenerPort;
import com.aresstack.aitrader.application.research.screener.ScreenerPort.ScreenerException;
import com.aresstack.aitrader.application.research.screener.ScreenerStore;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Stored screener profiles and their runs. A run becomes the new state only when it is complete:
 * a table that misses a page, shows fewer rows than the provider announced or is empty although
 * hits were announced is rejected and the last valid run stays. The screener's own hit list and
 * order are taken over as they are; nothing is filtered or re-sorted locally.
 */
public final class Screeners {
    private final ScreenerPort port;
    private final ScreenerStore store;
    private final Clock clock;
    private List<ScreenerProfile> profiles;
    private Map<String, SymbolLink> links;
    private final List<java.util.function.BiConsumer<ScreenerProfile, ScreenerRun>> listeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    public Screeners(ScreenerPort port, ScreenerStore store, Clock clock) {
        this.port = port;
        this.store = store;
        this.clock = clock;
    }

    /**
     * Result of a run.
     *
     * @param accepted true when the run became the new state
     * @param current  the valid state after the attempt: the new run, or the last valid one
     * @param message  what happened, for the status line
     */
    public record Outcome(boolean accepted, Optional<ScreenerRun> current, String message) {
    }

    /** Be told about every run that became the new state. A failing listener never undoes the run. */
    public void onAccepted(java.util.function.BiConsumer<ScreenerProfile, ScreenerRun> listener) {
        listeners.add(listener);
    }

    public ScreenerPort port() {
        return port;
    }

    // -------------------------------------------------------------------------------- profiles

    public synchronized List<ScreenerProfile> profiles() {
        if (profiles == null) {
            Optional<List<ScreenerProfile>> stored = store.profiles();
            profiles = new ArrayList<>(stored.orElseGet(port::presets));
            if (stored.isEmpty()) store.saveProfiles(profiles);
        }
        return List.copyOf(profiles);
    }

    public synchronized Optional<ScreenerProfile> profile(String id) {
        return profiles().stream().filter(profile -> profile.id().equals(id)).findFirst();
    }

    /** Add a profile or replace the one with the same id. */
    public synchronized ScreenerProfile save(ScreenerProfile profile) {
        List<ScreenerProfile> updated = new ArrayList<>(profiles());
        int index = -1;
        for (int i = 0; i < updated.size(); i++) if (updated.get(i).id().equals(profile.id())) index = i;
        if (index < 0) updated.add(profile);
        else updated.set(index, profile);
        profiles = updated;
        store.saveProfiles(updated);
        return profile;
    }

    /** A new profile from a screener link of the provider. */
    public synchronized ScreenerProfile createFromLink(String name, String link) {
        return save(port.profileFromLink(UUID.randomUUID().toString(), name, link));
    }

    /** A new profile with the filters of an existing one, e.g. to try another threshold. */
    public synchronized ScreenerProfile createFrom(ScreenerProfile template, String name, List<String> filters) {
        return save(template.copy(UUID.randomUUID().toString(), name).withFilters(filters));
    }

    public synchronized void delete(String profileId) {
        List<ScreenerProfile> updated = new ArrayList<>(profiles());
        updated.removeIf(profile -> profile.id().equals(profileId));
        profiles = updated;
        store.saveProfiles(updated);
    }

    // ------------------------------------------------------------------------------------ runs

    public Optional<ScreenerRun> latest(String profileId) {
        return store.latestRun(profileId);
    }

    /** Run the profile through the provider's direct access. */
    public Outcome refresh(ScreenerProfile profile) {
        try {
            return accept(profile, port.fetch(profile));
        } catch (RuntimeException failure) {
            return rejected(profile, text(failure, "Der Screener konnte nicht abgerufen werden."));
        }
    }

    /**
     * Take over result tables the user copied from the provider's page.
     *
     * @param confirmedEmpty the user states that the screener currently shows no hits
     */
    public Outcome importTable(ScreenerProfile profile, String copiedText, boolean confirmedEmpty) {
        try {
            if (confirmedEmpty && (copiedText == null || copiedText.isBlank())) {
                return accept(profile, new ScreenerTable(List.of(), List.of(), 0, true, true, ScreenerTable.Access.MANUAL, "", List.of()));
            }
            ScreenerTable table = port.read(profile, copiedText);
            return accept(profile, confirmedEmpty ? table.confirmEmpty() : table);
        } catch (RuntimeException failure) {
            return rejected(profile, text(failure, "Die eingefügte Tabelle konnte nicht gelesen werden."));
        }
    }

    /** Check a delivered table and make it the new state when it is complete. */
    public Outcome accept(ScreenerProfile profile, ScreenerTable table) {
        List<ScreenerRow> rows = distinct(table.rows());
        Integer total = table.reportedTotal();
        if (rows.isEmpty()) {
            if (total != null && total > 0) {
                return rejected(profile, "Lesefehler: " + port.providerName() + " meldet " + total
                        + " Treffer, die Tabelle ist aber leer.");
            }
            if (!table.confirmedEmpty() && total == null) {
                return rejected(profile, "Die Tabelle enthält keine Zeilen. Null Treffer gelten nur, wenn sie bestätigt sind.");
            }
        }
        if (total != null && rows.size() < total) {
            return rejected(profile, rows.size() + " von " + total + " übernommen: Es fehlen Ergebnisseiten.");
        }
        if (!table.pagesComplete()) {
            return rejected(profile, "Unvollständig: Eine Ergebnisseite konnte nicht gelesen werden"
                    + (rows.isEmpty() ? "." : " (" + rows.size() + " Zeilen gelesen)."));
        }
        ScreenerRun run = new ScreenerRun(profile.id(), profile.filters(), table.columns(), rows, total, table.mode(),
                clock.instant(), table.dataAsOf(), table.notes());
        store.appendRun(run);
        for (java.util.function.BiConsumer<ScreenerProfile, ScreenerRun> listener : listeners) {
            try {
                listener.accept(profile, run);
            } catch (RuntimeException ignored) {
                // the run is stored; passing it on is an extra
            }
        }
        String message = rows.isEmpty() ? "Keine Treffer." : rows.size() + (rows.size() == 1 ? " Treffer" : " Treffer") + " übernommen.";
        if (!table.notes().isEmpty()) message += " " + String.join(" ", table.notes());
        return new Outcome(true, Optional.of(run), message);
    }

    private Outcome rejected(ScreenerProfile profile, String reason) {
        Optional<ScreenerRun> last = store.latestRun(profile.id());
        return new Outcome(false, last, reason + (last.isPresent() ? " Der letzte gültige Stand bleibt erhalten." : ""));
    }

    /** One row per listing; the first occurrence keeps its place, ranks follow the provider's order. */
    private static List<ScreenerRow> distinct(List<ScreenerRow> rows) {
        Map<String, ScreenerRow> unique = new LinkedHashMap<>();
        for (ScreenerRow row : rows) unique.putIfAbsent(row.listingKey(), row);
        List<ScreenerRow> ranked = new ArrayList<>();
        for (ScreenerRow row : unique.values()) ranked.add(row.withRank(ranked.size() + 1));
        return ranked;
    }

    private static String text(RuntimeException failure, String fallback) {
        if (failure instanceof ScreenerException || failure instanceof IllegalArgumentException) {
            return failure.getMessage() == null ? fallback : failure.getMessage();
        }
        return fallback + (failure.getMessage() == null ? "" : " (" + failure.getMessage() + ")");
    }

    // ----------------------------------------------------------------------------------- links

    public synchronized Optional<SymbolLink> link(ScreenerRow row) {
        return Optional.ofNullable(linkMap().get(row.listingKey().toUpperCase(Locale.ROOT)));
    }

    /** Remember an assignment; a manual one replaces an automatic one, never the other way round. */
    public synchronized void assign(SymbolLink link) {
        SymbolLink existing = linkMap().get(link.listingKey());
        if (existing != null && existing.origin() == SymbolLink.Origin.MANUAL && link.origin() != SymbolLink.Origin.MANUAL) return;
        linkMap().put(link.listingKey(), link);
        store.saveLinks(linkMap().values());
    }

    public synchronized void unassign(ScreenerRow row) {
        if (linkMap().remove(row.listingKey().toUpperCase(Locale.ROOT)) != null) store.saveLinks(linkMap().values());
    }

    /**
     * The screener symbol assigned to a broker instrument, e.g. to look up provider data for the
     * selected instrument; empty while no hit of a run was assigned to it.
     */
    public synchronized Optional<String> symbolOf(String instrumentId, String isin) {
        for (SymbolLink link : linkMap().values()) {
            boolean same = link.instrumentId().equals(instrumentId) || (isin != null && !isin.isBlank() && isin.equalsIgnoreCase(link.isin()));
            if (same) return Optional.of(link.listingKey().substring(0, link.listingKey().indexOf('|')));
        }
        return Optional.empty();
    }

    private Map<String, SymbolLink> linkMap() {
        if (links == null) {
            links = new LinkedHashMap<>();
            for (SymbolLink link : store.links()) links.put(link.listingKey(), link);
        }
        return links;
    }
}
