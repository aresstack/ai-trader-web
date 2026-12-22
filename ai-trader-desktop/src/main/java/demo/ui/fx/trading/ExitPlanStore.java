package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Keeps what the user entered in exit previews, per plan and product, on the user's machine, so
 * a restart shows the same sales, stress price and personal rules again. Only inputs are stored;
 * every figure is calculated anew from them.
 */
public final class ExitPlanStore {
    private static final int SCHEMA = 1;
    private final VersionedJsonFile file;
    private final Map<String, ExitPlanInput> inputs = new LinkedHashMap<>();
    private boolean loaded;

    /** @param file the document; {@code null} keeps everything in memory only */
    public ExitPlanStore(Path file) {
        this.file = file == null ? null : new VersionedJsonFile(file, SCHEMA, TradingContracts.VERSION, null);
    }

    public static ExitPlanStore inMemory() {
        return new ExitPlanStore(null);
    }

    public synchronized Optional<ExitPlanInput> load(String key) {
        ensureLoaded();
        return Optional.ofNullable(inputs.get(key));
    }

    public synchronized void save(String key, ExitPlanInput input) {
        ensureLoaded();
        if (input.equals(inputs.get(key))) return;
        inputs.put(key, input);
        if (file == null) return;
        ObjectNode root = VersionedJsonFile.mapper().createObjectNode();
        inputs.forEach((id, value) -> root.set(id, write(value)));
        file.write(root);
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (file == null) return;
        file.read().ifPresent(data -> data.fields().forEachRemaining(entry -> {
            try {
                inputs.put(entry.getKey(), read(entry.getValue()));
            } catch (RuntimeException damaged) {
                // One unreadable entry must not cost the others.
            }
        }));
    }

    private static ObjectNode write(ExitPlanInput input) {
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode();
        put(node, "quantity", input.quantity());
        put(node, "entryPrice", input.entryPrice());
        put(node, "purchaseCosts", input.purchaseCosts());
        node.put("manualPosition", input.manualPosition());
        node.set("executed", write(input.executed()));
        node.set("planned", write(input.planned()));
        put(node, "stressPrice", input.stressPrice());
        put(node, "manualBid", input.manualBid());
        put(node, "personalThreshold", input.personalThreshold());
        node.put("personalOperator", input.personalOperator().name());
        put(node, "safetyBuffer", input.safetyBuffer());
        put(node, "netTarget", input.netTarget());
        return node;
    }

    private static ArrayNode write(List<ExitPlanInput.Sale> sales) {
        ArrayNode array = VersionedJsonFile.mapper().createArrayNode();
        for (ExitPlanInput.Sale sale : sales) {
            ObjectNode node = array.addObject();
            put(node, "quantity", sale.quantity());
            put(node, "price", sale.price());
            node.put("intent", sale.intent().name());
        }
        return array;
    }

    private static void put(ObjectNode node, String name, BigDecimal value) {
        if (value != null) node.put(name, value.toPlainString());
    }

    private static ExitPlanInput read(JsonNode node) {
        return new ExitPlanInput(number(node, "quantity"), number(node, "entryPrice"), number(node, "purchaseCosts"),
                node.path("manualPosition").asBoolean(true), sales(node.path("executed")), sales(node.path("planned")),
                number(node, "stressPrice"), number(node, "manualBid"), number(node, "personalThreshold"),
                VolumeOperator.valueOf(node.path("personalOperator").asText(VolumeOperator.GT.name())),
                number(node, "safetyBuffer"), number(node, "netTarget"));
    }

    private static List<ExitPlanInput.Sale> sales(JsonNode array) {
        List<ExitPlanInput.Sale> sales = new ArrayList<>();
        for (JsonNode node : array) {
            sales.add(new ExitPlanInput.Sale(number(node, "quantity"), number(node, "price"),
                    OrderIntent.valueOf(node.path("intent").asText(OrderIntent.PARTIAL_PROFIT.name()))));
        }
        return sales;
    }

    private static BigDecimal number(JsonNode node, String name) {
        return node.hasNonNull(name) ? new BigDecimal(node.get(name).asText()) : null;
    }
}
