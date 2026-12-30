package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The one opening between a script and the program: a question for data comes in, a table goes out. Questions are
 * looked up beside the browser's thread, so that a slow source never holds up the wish to stop.
 */
final class DataDoor implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(DataDoor.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper();

    private final PythonData data;
    private final Duration patience;
    private final Set<String> origins = Collections.synchronizedSet(new LinkedHashSet<>());
    private ExecutorService helpers;

    /** @param found whether the text is the data, or says why there are none */
    record Reply(boolean found, String text) {
    }

    DataDoor(PythonData data, Duration patience) {
        this.data = data;
        this.patience = patience;
    }

    /** A new script: nothing has been handed out yet. */
    void begin() {
        origins.clear();
    }

    /** Where everything came from that was handed out since {@link #begin}. */
    List<String> origins() {
        synchronized (origins) {
            return List.copyOf(origins);
        }
    }

    Answer ask(String source, byte[] question) {
        if (helpers == null) {
            helpers = Executors.newCachedThreadPool(task -> {
                Thread thread = new Thread(task, "python-data");
                thread.setDaemon(true);
                return thread;
            });
        }
        return new Answer(helpers.submit(() -> look(source, question)), System.nanoTime() + patience.toNanos());
    }

    private Reply look(String source, byte[] question) {
        try {
            Map<String, Object> asked = question.length == 0 ? Map.of() : JSON.readValue(question, new TypeReference<>() {
            });
            PythonFrame frame = data.answer(source, asked);
            String text = write(frame);
            if (!frame.origin().isBlank()) origins.add(frame.origin());
            return new Reply(true, text);
        } catch (PythonData.Missing missing) {
            return new Reply(false, missing.getMessage());
        } catch (IOException | RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Python: Daten zu " + source + " nicht lesbar.", failure);
            String reason = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            return new Reply(false, "Die Daten konnten nicht gelesen werden: " + reason);
        }
    }

    /** Times travel as milliseconds of the local wall clock; the other side turns them into time stamps again. */
    static String write(PythonFrame frame) throws IOException {
        Map<String, List<Object>> columns = new LinkedHashMap<>();
        List<String> times = new ArrayList<>();
        frame.columns().forEach((name, values) -> {
            List<Object> plain = new ArrayList<>(values.size());
            for (Object value : values) plain.add(plain(value));
            columns.put(name, plain);
            if (values.stream().anyMatch(value -> value instanceof LocalDate || value instanceof LocalDateTime)) times.add(name);
        });
        return JSON.writeValueAsString(Map.of("columns", columns, "times", times, "about", frame.about()));
    }

    private static Object plain(Object value) {
        if (value instanceof LocalDateTime time) return time.toInstant(ZoneOffset.UTC).toEpochMilli();
        if (value instanceof LocalDate day) return day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
        // JSON knows neither "not a number" nor infinity; pandas reads an empty entry as missing.
        if (value instanceof Double number && !Double.isFinite(number)) return null;
        if (value instanceof Float number && !Float.isFinite(number)) return null;
        if (value == null || value instanceof Number || value instanceof Boolean) return value;
        return value.toString();
    }

    @Override public void close() {
        if (helpers != null) helpers.shutdownNow();
        helpers = null;
    }

    /** An answer that is on its way. */
    static final class Answer {
        private final Future<Reply> coming;
        private final long until;

        private Answer(Future<Reply> coming, long until) {
            this.coming = coming;
            this.until = until;
        }

        /** What came, or null while it is still worth waiting. */
        Reply reply(boolean ending) {
            if (!coming.isDone()) {
                if (ending) {
                    coming.cancel(true);
                    return new Reply(false, "Abgebrochen.");
                }
                if (System.nanoTime() < until) return null;
                coming.cancel(true);
                return new Reply(false, "Die Daten kamen nicht rechtzeitig. Frag nach weniger oder versuch es später noch einmal.");
            }
            try {
                return coming.get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return new Reply(false, "Abgebrochen.");
            } catch (ExecutionException | java.util.concurrent.CancellationException failure) {
                return new Reply(false, "Die Daten konnten nicht gelesen werden.");
            }
        }
    }
}
