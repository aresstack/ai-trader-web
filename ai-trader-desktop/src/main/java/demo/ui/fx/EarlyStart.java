package demo.ui.fx;

import com.fasterxml.jackson.databind.ObjectMapper;
import demo.ui.fx.research.insight.InsightFeature;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What the start of the program needs in any case and what takes its time, begun on other threads before the first
 * window is built: the encryption for web addresses, the reading and writing of JSON, and the database of the
 * investment analysis. The start comes to each of them a little later and finds it ready, or waits for the rest only.
 */
final class EarlyStart {
    private EarlyStart() {
    }

    /** @param home the data directory, whose state is final by now: a backup to bring back has taken its place */
    static void begin(Path home, Executor worker) {
        worker.execute(EarlyStart::encryption);
        worker.execute(EarlyStart::json);
        InsightFeature.prepare(home.resolve("research"), worker);
    }

    /** The first client of a Java process reads the certificates the computer trusts; every further one is quick. */
    private static void encryption() {
        try (HttpClient first = HttpClient.newHttpClient()) {
            Logger.getLogger(EarlyStart.class.getName()).log(Level.FINE, "Ready for {0}", first.version());
        } catch (RuntimeException failure) {
            // Whoever needs a connection reports it with its own words.
            Logger.getLogger(EarlyStart.class.getName()).log(Level.FINE, "No web client yet", failure);
        }
    }

    private static void json() {
        try {
            ObjectMapper mapper = new ObjectMapper();
            mapper.readTree(mapper.writeValueAsString(Map.of("start", List.of(1, "a", true))));
        } catch (IOException failure) {
            Logger.getLogger(EarlyStart.class.getName()).log(Level.FINE, "No JSON yet", failure);
        }
    }
}
