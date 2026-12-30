package demo.ui.fx.research.company;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.analysts.RatingColumn;
import com.aresstack.aitrader.application.analysts.RatingLimits;
import com.aresstack.aitrader.application.analysts.RatingRow;
import com.aresstack.aitrader.application.analysts.RatingWeight;
import com.aresstack.aitrader.application.list.ListOrder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * How the user wants the ratings of analysts: in which order, and from when on one says little. Kept on this computer,
 * written in the background. The limits themselves are changed through {@link RatingWeight}, wherever that happens.
 */
public final class RatingSettings {
    private static final Logger LOG = Logger.getLogger(RatingSettings.class.getName());

    private final VersionedJsonFile file;
    private final Executor worker;
    private final RatingWeight weight;
    private volatile ListOrder<RatingRow, RatingColumn> order;

    public RatingSettings(Path folder, Executor worker) {
        this.worker = worker;
        file = new VersionedJsonFile(folder.resolve("ratings.json"), 1, "analyst-ratings/1", null);
        Optional<JsonNode> kept = file.read();
        order = RatingColumn.order(kept.map(data -> data.path("order").asText("")).orElse(""));
        weight = new RatingWeight(kept.map(data -> new RatingLimits(data.path("months").asInt(RatingLimits.USUAL.months()),
                data.path("forecasts").asInt(RatingLimits.USUAL.forecasts()))).orElse(RatingLimits.USUAL));
        weight.onChange(this::keep);
    }

    public RatingWeight weight() {
        return weight;
    }

    ListOrder<RatingRow, RatingColumn> order() {
        return order;
    }

    void order(ListOrder<RatingRow, RatingColumn> next) {
        if (next.equals(order)) return;
        order = next;
        keep();
    }

    private void keep() {
        worker.execute(this::write);
    }

    private synchronized void write() {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.put("order", order.key());
        data.put("months", weight.limits().months());
        data.put("forecasts", weight.limits().forecasts());
        try {
            file.write(data);
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "How the ratings are sorted could not be kept.", failure);
        }
    }
}
