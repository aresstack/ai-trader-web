package com.aresstack.aitrader.adapter.local.product;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.product.ProductMemory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.Optional;

/** Keeps in one JSON file what the user has set about products. */
public final class JsonProductMemoryStore implements ProductMemory.Store {
    private final ObjectMapper mapper = VersionedJsonFile.mapper().copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final VersionedJsonFile file;

    public JsonProductMemoryStore(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public Optional<ProductMemory.State> load() {
        return file.read().map(node -> {
            try {
                return mapper.treeToValue(node, ProductMemory.State.class);
            } catch (JsonProcessingException unreadable) {
                System.getLogger(JsonProductMemoryStore.class.getName()).log(System.Logger.Level.WARNING, "Einstellungen zu Scheinen nicht lesbar", unreadable);
                return null;
            }
        });
    }

    @Override public void save(ProductMemory.State state) {
        file.write(mapper.valueToTree(state));
    }
}
