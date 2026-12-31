package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.domain.Instrument;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The broker names a share's instrument only after a while; whoever is quicker still gets that one. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WorldDeskTest {
    private final Company share = new Company("US0000000001", "Beispiel Corp", List.of("autos"), "US", Company.Market.US, 1);
    private final List<Runnable> work = new ArrayList<>();
    private final List<String> found = new ArrayList<>();

    @Test void aDoubleClickRightAfterTheFirstOneWaitsForTheBroker() throws Exception {
        WorldDesk desk = desk(Optional.of(new Instrument("4711", share.name(), "", "")));
        onFx(() -> {
            desk.prepare(share);
            desk.find(share, instrument -> found.add(instrument.id()));
            assertEquals(List.of(), found, "nobody is sent to a chart without prices");
        });
        assertEquals(1, work.size(), "the broker is asked once");
        work.getFirst().run();
        onFx(() -> assertEquals(List.of("4711"), found));
        onFx(() -> desk.find(share, instrument -> found.add(instrument.id())));
        assertEquals(List.of("4711", "4711"), found, "at once from now on");
    }

    @Test void withoutAnAnswerTheShareKeepsItsIsin() throws Exception {
        WorldDesk desk = desk(null);
        onFx(() -> {
            desk.prepare(share);
            desk.find(share, instrument -> found.add(instrument.id()));
        });
        work.getFirst().run();
        onFx(() -> desk.find(share, instrument -> found.add(instrument.id())));
        assertEquals(List.of(share.isin(), share.isin()), found);
        assertEquals(1, work.size(), "not asked again right away");
    }

    /** @param answer the broker's; null when it cannot be reached */
    private WorldDesk desk(Optional<Instrument> answer) {
        return new WorldDesk(null, null, null, null, null, isin -> {
            if (answer == null) throw new IllegalStateException("not reachable");
            return answer;
        }, () -> {
        }, work::add);
    }

    private static void onFx(Runnable steps) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        FutureTask<Void> task = new FutureTask<>(steps, null);
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }
}
