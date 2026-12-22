package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The observations of all plans on the user's machine. The store only appends: a new observation,
 * or a change to an existing one. Nothing recorded is ever altered or removed.
 */
public final class PlanObservationStore {
    private static final int SCHEMA = 1;
    private final VersionedJsonFile file;
    private final List<PlanObservation> all = new ArrayList<>();
    private boolean loaded;

    /** @param file the document; {@code null} keeps everything in memory only */
    public PlanObservationStore(Path file) {
        this.file = file == null ? null : new VersionedJsonFile(file, SCHEMA, TradingContracts.VERSION, null);
    }

    public static PlanObservationStore inMemory() {
        return new PlanObservationStore(null);
    }

    public synchronized List<PlanObservation> of(String planId) {
        ensureLoaded();
        return all.stream().filter(observation -> observation.planId().equals(planId)).toList();
    }

    /** Record what was observed now; the same thing of the same source is recorded only once per plan. */
    public synchronized PlanObservation record(String planId, int planVersion, PlanObservation.Candidate candidate, Instant now) {
        ensureLoaded();
        if (!candidate.key().isEmpty()) {
            for (PlanObservation known : all) {
                if (known.planId().equals(planId) && known.kind() == candidate.kind() && known.key().equals(candidate.key())) return known;
            }
        }
        PlanObservation created = new PlanObservation(UUID.randomUUID().toString(), planId, planVersion, candidate.kind(), candidate.key(),
                candidate.text(), candidate.source(), candidate.dataAsOf(), candidate.knownDate(), candidate.state(), now, List.of());
        all.add(created);
        save();
        return created;
    }

    /**
     * Note that the observed thing now looks different. Appends a change unless this state was
     * already noted; the original entry stays as it was.
     *
     * @return true when a change was appended
     */
    public synchronized boolean noteChange(String observationId, String text, String state, Instant now) {
        ensureLoaded();
        for (int index = 0; index < all.size(); index++) {
            PlanObservation known = all.get(index);
            if (!known.id().equals(observationId)) continue;
            if (known.latestState().equals(state == null ? "" : state)) return false;
            List<PlanObservation.Change> changes = new ArrayList<>(known.changes());
            changes.add(new PlanObservation.Change(now, text, state));
            all.set(index, new PlanObservation(known.id(), known.planId(), known.planVersion(), known.kind(), known.key(), known.text(),
                    known.source(), known.dataAsOf(), known.knownDate(), known.state(), known.recordedAt(), changes));
            save();
            return true;
        }
        return false;
    }

    private void save() {
        if (file == null) return;
        ObjectNode root = VersionedJsonFile.mapper().createObjectNode();
        ArrayNode list = root.putArray("observations");
        for (PlanObservation observation : all) {
            ObjectNode node = list.addObject();
            node.put("id", observation.id());
            node.put("planId", observation.planId());
            node.put("planVersion", observation.planVersion());
            node.put("kind", observation.kind().name());
            node.put("key", observation.key());
            node.put("text", observation.text());
            node.put("source", observation.source());
            if (observation.dataAsOf() != null) node.put("dataAsOf", observation.dataAsOf().toString());
            node.put("knownDate", observation.knownDate());
            node.put("state", observation.state());
            node.put("recordedAt", observation.recordedAt().toString());
            ArrayNode changes = node.putArray("changes");
            for (PlanObservation.Change change : observation.changes()) {
                ObjectNode entry = changes.addObject();
                entry.put("notedAt", change.notedAt().toString());
                entry.put("text", change.text());
                entry.put("state", change.state());
            }
        }
        file.write(root);
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (file == null) return;
        file.read().ifPresent(data -> {
            for (JsonNode node : data.path("observations")) {
                try {
                    List<PlanObservation.Change> changes = new ArrayList<>();
                    for (JsonNode entry : node.path("changes")) {
                        changes.add(new PlanObservation.Change(Instant.parse(entry.path("notedAt").asText()), entry.path("text").asText(),
                                entry.path("state").asText()));
                    }
                    all.add(new PlanObservation(node.path("id").asText(), node.path("planId").asText(), node.path("planVersion").asInt(1),
                            PlanObservation.Kind.valueOf(node.path("kind").asText()), node.path("key").asText(), node.path("text").asText(),
                            node.path("source").asText(), node.hasNonNull("dataAsOf") ? Instant.parse(node.path("dataAsOf").asText()) : null,
                            node.path("knownDate").asText(), node.path("state").asText(), Instant.parse(node.path("recordedAt").asText()),
                            changes));
                } catch (RuntimeException damaged) {
                    // One unreadable entry must not cost the others.
                }
            }
        });
    }
}
