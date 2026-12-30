package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

/**
 * How the user reads the news: where the article stands beside the list, how much room it has and how large its text
 * is. It holds for every news window and over a restart. Used on the interface thread; the file is written in the
 * background.
 */
public final class NewsWindowMemory {
    /** Where the article is read. */
    enum Reading {
        SELF("Von selbst"), RIGHT("Rechts"), BELOW("Unten");

        private final String label;

        Reading(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    /**
     * @param closed   true when the user closed the article beside the list, which then has the whole width
     * @param right    the part of the width the list has when the article stands on its right
     * @param below    the part of the height the list has when the article stands below it
     * @param textSize size of the article's text in pixels
     */
    record State(Reading reading, boolean closed, double right, double below, double textSize) {
        static final State FIRST = new State(Reading.SELF, false, 0.5, 0.48, 13);

        State {
            reading = reading == null ? Reading.SELF : reading;
            right = part(right, 0.5);
            below = part(below, 0.48);
            textSize = textSize >= StoryReader.SMALLEST && textSize <= StoryReader.LARGEST ? textSize : 13;
        }

        private static double part(double value, double usual) {
            return value >= 0.1 && value <= 0.9 ? value : usual;
        }

        State reading(Reading value) {
            return new State(value, false, right, below, textSize);
        }

        State closed(boolean value) {
            return new State(reading, value, right, below, textSize);
        }

        State right(double value) {
            return new State(reading, closed, value, below, textSize);
        }

        State below(double value) {
            return new State(reading, closed, right, value, textSize);
        }

        State textSize(double value) {
            return new State(reading, closed, right, below, value);
        }
    }

    private final VersionedJsonFile file;
    private final AtomicReference<State> waiting = new AtomicReference<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private State state;

    NewsWindowMemory(Path file) {
        this.file = file == null ? null : new VersionedJsonFile(file, 1, "1.0.0", null);
        this.state = this.file == null ? State.FIRST : this.file.read().map(NewsWindowMemory::read).orElse(State.FIRST);
    }

    /** Remembers for this run only. */
    public static NewsWindowMemory none() {
        return new NewsWindowMemory(null);
    }

    State state() {
        return state;
    }

    void change(UnaryOperator<State> how) {
        State next = how.apply(state);
        if (next.equals(state)) return;
        state = next;
        if (file != null && waiting.getAndSet(next) == null) Thread.ofVirtual().name("news-window").start(this::write);
        listeners.forEach(Runnable::run);
    }

    /** Told on the interface thread whenever something changed, so that every open window follows. */
    com.aresstack.aitrader.application.port.Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private synchronized void write() {
        State newest = waiting.getAndSet(null);
        if (newest == null) return;
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.put("reading", newest.reading().name());
        data.put("closed", newest.closed());
        data.put("right", newest.right());
        data.put("below", newest.below());
        data.put("textSize", newest.textSize());
        try {
            file.write(data);
        } catch (RuntimeException failure) {
            System.getLogger(NewsWindowMemory.class.getName()).log(System.Logger.Level.WARNING, "Aufteilung der Nachrichten nicht gemerkt", failure);
        }
    }

    private static State read(JsonNode data) {
        Reading reading = Reading.SELF;
        for (Reading value : Reading.values()) if (value.name().equals(data.path("reading").asText())) reading = value;
        return new State(reading, data.path("closed").asBoolean(false), data.path("right").asDouble(0), data.path("below").asDouble(0),
                data.path("textSize").asDouble(0));
    }
}
