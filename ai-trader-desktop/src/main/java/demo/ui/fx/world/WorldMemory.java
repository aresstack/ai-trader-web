package demo.ui.fx.world;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

/**
 * What the user has set in the window: the filters, the chosen event, the map and the borders. Read once, written on a
 * worker after every change; of several open windows the last change counts.
 */
final class WorldMemory {
    /**
     * @param place  name of the chosen region or country; empty for the whole world
     * @param industry name of the chosen industry; empty for all
     * @param share  ISIN of the share the list is about when one was chosen here
     * @param event  the chosen line of the list
     * @param since  id of the moment prices are compared with; empty for the sensible one
     * @param look   what of the window is to be seen
     */
    record State(Set<String> themes, String place, String industry, WorldSubject.Kind subject, String share, String event, GlobePane.Mode map,
                 WorldLayout.Borders borders, String since, Look look) {
        static final State STANDARD = new State(Set.of(), "", "", WorldSubject.Kind.ALL, "", "", GlobePane.Mode.CASES, WorldLayout.Borders.STANDARD, "", Look.STANDARD);

        State withFilter(Set<String> themes, String place, String industry, WorldSubject.Kind subject, String share) {
            return new State(Set.copyOf(themes), place, industry, subject, share, event, map, borders, since, look);
        }

        State withEvent(String value) {
            return new State(themes, place, industry, subject, share, value, map, borders, since, look);
        }

        State withMap(GlobePane.Mode value) {
            return new State(themes, place, industry, subject, share, event, value, borders, since, look);
        }

        State withBorders(WorldLayout.Borders value) {
            return new State(themes, place, industry, subject, share, event, map, value, since, look);
        }

        State withSince(String value) {
            return new State(themes, place, industry, subject, share, event, map, borders, value, look);
        }

        State withLook(UnaryOperator<Look> change) {
            return new State(themes, place, industry, subject, share, event, map, borders, since, change.apply(look));
        }
    }

    /**
     * Which parts of the window the user wants to see.
     *
     * @param globe  the globe is there at all
     * @param alone  the globe has the window to itself where there would be room for the events beside it
     * @param list   in a window with room for one part only: the events instead of the globe
     * @param folded the card of a country is folded up to its name
     * @param ticker the headlines run along the top
     */
    record Look(boolean globe, boolean alone, boolean list, boolean folded, boolean ticker) {
        static final Look STANDARD = new Look(true, false, false, false, true);

        Look withGlobe(boolean value) {
            return new Look(value, alone, list, folded, ticker);
        }

        Look withAlone(boolean value) {
            return new Look(globe, value, list, folded, ticker);
        }

        Look withList(boolean value) {
            return new Look(globe, alone, value, folded, ticker);
        }

        Look withFolded(boolean value) {
            return new Look(globe, alone, list, value, ticker);
        }

        Look withTicker(boolean value) {
            return new Look(globe, alone, list, folded, value);
        }
    }

    private final VersionedJsonFile file;
    private final Executor worker;
    private final AtomicReference<State> unsaved = new AtomicReference<>();
    private volatile State state;

    /** @param file null keeps everything only as long as the program runs */
    WorldMemory(Path file, Executor worker) {
        this.file = file == null ? null : new VersionedJsonFile(file, 1, "1.0.0", null);
        this.worker = worker;
        state = this.file == null ? State.STANDARD : this.file.read().map(WorldMemory::state).orElse(State.STANDARD);
    }

    State state() {
        return state;
    }

    synchronized void change(UnaryOperator<State> change) {
        State next = change.apply(state);
        if (next.equals(state)) return;
        state = next;
        if (file != null && unsaved.getAndSet(next) == null) worker.execute(this::write);
    }

    private void write() {
        synchronized (unsaved) {
            State next = unsaved.getAndSet(null);
            if (next == null) return;
            ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
            next.themes().stream().sorted().forEach(data.putArray("themes")::add);
            data.put("place", next.place());
            data.put("industry", next.industry());
            data.put("subject", next.subject().name().toLowerCase(Locale.ROOT));
            data.put("share", next.share());
            data.put("event", next.event());
            data.put("map", next.map().name().toLowerCase(Locale.ROOT));
            data.put("since", next.since());
            data.put("globe", next.look().globe());
            data.put("alone", next.look().alone());
            data.put("list", next.look().list());
            data.put("folded", next.look().folded());
            data.put("ticker", next.look().ticker());
            ObjectNode borders = data.putObject("borders");
            borders.put("list", next.borders().list());
            borders.put("detail", next.borders().detail());
            borders.put("top", next.borders().top());
            borders.put("below", next.borders().below());
            try {
                file.write(data);
            } catch (RuntimeException unwritable) {
                // The settings hold until the program ends; the next change tries again.
            }
        }
    }

    private static State state(JsonNode data) {
        State usual = State.STANDARD;
        Set<String> themes = new LinkedHashSet<>();
        data.path("themes").forEach(theme -> themes.add(theme.asText()));
        JsonNode borders = data.path("borders");
        WorldLayout.Borders standard = usual.borders();
        return new State(Set.copyOf(themes), data.path("place").asText(""), data.path("industry").asText(""), value(WorldSubject.Kind.class, data.path("subject"), usual.subject()),
                data.path("share").asText(""), data.path("event").asText(""), value(GlobePane.Mode.class, data.path("map"), usual.map()),
                new WorldLayout.Borders(size(borders.path("list"), 100, 1000, standard.list()), size(borders.path("detail"), 0.1, 0.9, standard.detail()),
                        size(borders.path("top"), 0.1, 0.9, standard.top()), size(borders.path("below"), 0.1, 0.9, standard.below())),
                data.path("since").asText(""), new Look(data.path("globe").asBoolean(true), data.path("alone").asBoolean(false), data.path("list").asBoolean(false),
                        data.path("folded").asBoolean(false), data.path("ticker").asBoolean(true)));
    }

    private static double size(JsonNode value, double least, double most, double usual) {
        double size = value.asDouble(usual);
        return size >= least && size <= most ? size : usual;
    }

    private static <E extends Enum<E>> E value(Class<E> type, JsonNode name, E usual) {
        for (E value : type.getEnumConstants()) if (value.name().equalsIgnoreCase(name.asText())) return value;
        return usual;
    }
}
