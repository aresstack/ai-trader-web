package demo.ui.fx.research.company;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.insider.InsiderChoice;
import com.aresstack.aitrader.application.insider.InsiderColumn;
import com.aresstack.aitrader.application.insider.InsiderPeriod;
import com.aresstack.aitrader.application.insider.InsiderRow;
import com.aresstack.aitrader.application.list.ListOrder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.logging.Level;
import java.util.logging.Logger;

/** How the user wants to see what insiders do: how far back, which reports and in which order. Kept on this computer, written in the background. */
public final class InsiderSettings {
    /**
     * @param period how far back
     * @param choice which reports
     */
    record View(InsiderPeriod period, InsiderChoice choice, ListOrder<InsiderRow, InsiderColumn> order) {
        static final View USUAL = new View(InsiderPeriod.QUARTER, InsiderChoice.TRADES, InsiderColumn.USUAL);

        View period(InsiderPeriod next) {
            return new View(next, choice, order);
        }

        View choice(InsiderChoice next) {
            return new View(period, next, order);
        }

        View order(ListOrder<InsiderRow, InsiderColumn> next) {
            return new View(period, choice, next);
        }
    }

    private static final Logger LOG = Logger.getLogger(InsiderSettings.class.getName());

    private final VersionedJsonFile file;
    private final Executor worker;
    private volatile View view;

    public InsiderSettings(Path folder, Executor worker) {
        this.worker = worker;
        file = new VersionedJsonFile(folder.resolve("insiders.json"), 1, "insider-deals/1", null);
        Optional<JsonNode> kept = file.read();
        view = kept.map(data -> new View(named(InsiderPeriod.values(), data.path("period"), View.USUAL.period()), named(InsiderChoice.values(), data.path("choice"), View.USUAL.choice()),
                InsiderColumn.order(data.path("order").asText("")))).orElse(View.USUAL);
    }

    private static <E extends Enum<E>> E named(E[] values, JsonNode name, E usual) {
        return Arrays.stream(values).filter(value -> value.name().equals(name.asText(""))).findFirst().orElse(usual);
    }

    View view() {
        return view;
    }

    void view(View next) {
        if (next.equals(view)) return;
        view = next;
        worker.execute(this::write);
    }

    private synchronized void write() {
        View now = view;
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.put("period", now.period().name());
        data.put("choice", now.choice().name());
        data.put("order", now.order().key());
        try {
            file.write(data);
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "How the insiders' deals are shown could not be kept.", failure);
        }
    }
}
