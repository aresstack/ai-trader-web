package com.aresstack.aitrader.adapter.local.product;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.product.ProductDirectory;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Keeps in one JSON file which security moves which product. A link this version cannot read is left out and looked
 * up again; the others stay.
 */
public final class JsonProductLinkStore implements ProductDirectory.Store {
    private final ObjectMapper mapper = VersionedJsonFile.mapper().copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final VersionedJsonFile file;

    public JsonProductLinkStore(Path file) {
        // Write amounts and prices as text: a number in JSON would come back as 90.0 for 90 or 2.5 for 2.50.
        mapper.configOverride(BigDecimal.class).setFormat(JsonFormat.Value.forShape(JsonFormat.Shape.STRING));
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public List<ProductLink> load() {
        List<ProductLink> links = new ArrayList<>();
        for (JsonNode node : file.read().orElseGet(mapper::createArrayNode)) {
            try {
                links.add(mapper.treeToValue(node, ProductLink.class));
            } catch (JsonProcessingException unreadable) {
                System.getLogger(JsonProductLinkStore.class.getName()).log(System.Logger.Level.DEBUG, "Basiswert nicht gelesen: {0}", unreadable.getOriginalMessage());
            }
        }
        return links;
    }

    @Override public void save(List<ProductLink> links) {
        ArrayNode nodes = mapper.createArrayNode();
        links.forEach(link -> nodes.add(mapper.valueToTree(link)));
        file.write(nodes);
    }
}
