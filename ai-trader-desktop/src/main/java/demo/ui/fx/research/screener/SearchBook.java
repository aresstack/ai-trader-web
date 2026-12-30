package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.analysis.research.screener.Condition;
import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.ReadySearches;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The searches there are: the ready ones and the user's own, and which of them tell the user about a new hit. Everything
 * is kept on disk at once. May be used from any thread.
 */
public final class SearchBook {
    /**
     * Where a search looks for new hits by itself.
     *
     * @param on whether the user wants to be told
     */
    public record Bell(String market, boolean on) {
    }

    private record Told(LocalDate session, Set<String> isins) {
    }

    private final VersionedJsonFile file;
    private final Map<String, StockSearch> own = new LinkedHashMap<>();
    private final Map<String, Bell> bells = new LinkedHashMap<>();
    private final Map<String, Told> told = new LinkedHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** @param file where the searches are kept; null keeps them for this session only */
    public SearchBook(Path file) {
        this.file = file == null ? null : new VersionedJsonFile(file, 1, "stock-searches/1", null);
        read();
    }

    public synchronized List<StockSearch> own() {
        return List.copyOf(own.values());
    }

    /** The ready ones, then the own ones. */
    public List<StockSearch> all() {
        List<StockSearch> all = new ArrayList<>(ReadySearches.all());
        all.addAll(own());
        return all;
    }

    public synchronized Optional<StockSearch> find(String id) {
        return ReadySearches.find(id).or(() -> Optional.ofNullable(own.get(id)));
    }

    /** By name, as a person or an advisor says it; case does not matter. */
    public Optional<StockSearch> named(String name) {
        String wanted = name == null ? "" : name.strip();
        return all().stream().filter(search -> search.name().equalsIgnoreCase(wanted) || search.id().equalsIgnoreCase(wanted)).findFirst();
    }

    /** Whether the user made it, so it can be changed, renamed and deleted. */
    public synchronized boolean isOwn(String id) {
        return own.containsKey(id);
    }

    public static String newId() {
        return "own-" + UUID.randomUUID();
    }

    /**
     * Keep an own search, a new one or the changed state of a known one. A new one tells about new hits in the market it was
     * made in until the user switches that off.
     *
     * @return the search as it is kept; its name may have got a number so that no two have the same
     */
    public StockSearch save(StockSearch search, String market) {
        StockSearch kept;
        synchronized (this) {
            if (ReadySearches.find(search.id()).isPresent()) throw new IllegalArgumentException("Eine fertige Suche lässt sich nicht überschreiben.");
            if (search.conditions().isEmpty()) throw new IllegalArgumentException("Eine Suche braucht mindestens eine Bedingung.");
            kept = search.named(free(search.name().isBlank() ? "Eigene Suche" : search.name().strip(), search.id()));
            boolean fresh = !own.containsKey(kept.id());
            own.put(kept.id(), kept);
            if (fresh && market != null) bells.put(kept.id(), new Bell(market, true));
            write();
        }
        changed();
        return kept;
    }

    private String free(String name, String id) {
        String candidate = name;
        for (int number = 2; taken(candidate, id); number++) candidate = name + " " + number;
        return candidate;
    }

    private boolean taken(String name, String id) {
        return all().stream().anyMatch(search -> !search.id().equals(id) && search.name().equalsIgnoreCase(name));
    }

    public void rename(String id, String name) {
        synchronized (this) {
            StockSearch search = own.get(id);
            if (search == null || name == null || name.isBlank()) return;
            own.put(id, search.named(free(name.strip(), id)));
            write();
        }
        changed();
    }

    public void delete(String id) {
        synchronized (this) {
            if (own.remove(id) == null) return;
            bells.remove(id);
            told.remove(id);
            write();
        }
        changed();
    }

    /** Where this search looks for new hits by itself; empty when it was never asked to. */
    public synchronized Optional<Bell> bell(String id) {
        return Optional.ofNullable(bells.get(id));
    }

    public void ring(String id, String market, boolean on) {
        synchronized (this) {
            bells.put(id, new Bell(market, on));
            write();
        }
        changed();
    }

    /** The markets in which some search looks for new hits. */
    public synchronized Set<String> watched() {
        Set<String> markets = new HashSet<>();
        bells.values().stream().filter(Bell::on).forEach(bell -> markets.add(bell.market()));
        return markets;
    }

    /**
     * Notes hits as told.
     *
     * @return the ones the user has not heard of on this trading day
     */
    synchronized Set<String> tell(String id, LocalDate session, Set<String> isins) {
        Told before = told.get(id);
        boolean sameDay = before != null && before.session().equals(session);
        Set<String> news = new TreeSet<>(isins);
        if (sameDay) news.removeAll(before.isins());
        if (news.isEmpty()) return news;
        Set<String> all = new TreeSet<>(isins);
        if (sameDay) all.addAll(before.isins());
        told.put(id, new Told(session, all));
        write();
        return news;
    }

    /** Called on the thread that made the change. */
    public void onChange(Runnable listener) {
        listeners.add(listener);
    }

    public void forget(Runnable listener) {
        listeners.remove(listener);
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }

    private void write() {
        if (file == null) return;
        ObjectNode root = VersionedJsonFile.mapper().createObjectNode();
        ArrayNode searches = root.putArray("searches");
        for (StockSearch search : own.values()) {
            ObjectNode row = searches.addObject().put("id", search.id()).put("name", search.name()).put("purpose", search.purpose())
                    .put("descending", search.descending());
            if (search.order() != null) row.put("order", ConditionText.write(search.order()));
            ArrayNode conditions = row.putArray("conditions");
            search.conditions().forEach(condition -> conditions.add(ConditionText.write(condition)));
        }
        ObjectNode ringing = root.putObject("bells");
        bells.forEach((id, bell) -> ringing.putObject(id).put("market", bell.market()).put("on", bell.on()));
        ObjectNode heard = root.putObject("told");
        told.forEach((id, one) -> {
            ObjectNode row = heard.putObject(id).put("session", one.session().toString());
            ArrayNode isins = row.putArray("isins");
            one.isins().forEach(isins::add);
        });
        file.write(root);
    }

    private void read() {
        if (file == null) return;
        JsonNode root = file.read().orElse(null);
        if (root == null) return;
        for (JsonNode row : root.path("searches")) {
            try {
                List<Condition> conditions = new ArrayList<>();
                for (JsonNode condition : row.path("conditions")) conditions.add(ConditionText.read(condition.asText()));
                StockSearch search = new StockSearch(row.path("id").asText(), row.path("name").asText(), row.path("purpose").asText(), conditions,
                        row.has("order") ? ConditionText.operand(row.path("order").asText()) : null, row.path("descending").asBoolean());
                own.put(search.id(), search);
            } catch (RuntimeException unreadable) {
                // A search with a condition this version does not know is left out; the others stay.
                System.getLogger(SearchBook.class.getName()).log(System.Logger.Level.WARNING, "Suche nicht lesbar: " + unreadable.getMessage());
            }
        }
        root.path("bells").properties().forEach(bell -> bells.put(bell.getKey(),
                new Bell(bell.getValue().path("market").asText(), bell.getValue().path("on").asBoolean())));
        root.path("told").properties().forEach(one -> {
            Set<String> isins = new TreeSet<>();
            one.getValue().path("isins").forEach(isin -> isins.add(isin.asText()));
            told.put(one.getKey(), new Told(LocalDate.parse(one.getValue().path("session").asText()), isins));
        });
    }
}
