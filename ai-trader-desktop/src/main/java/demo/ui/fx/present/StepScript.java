package demo.ui.fx.present;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the steps a model writes for the tool {@code view_steps}: one flat entry per step, named after the tools it
 * knows, so nothing new is to be learned.
 */
final class StepScript {
    private static final int MOST = 20;
    private static final ObjectMapper JSON = new ObjectMapper();

    /** What a step can hold, in the words the model reads. */
    static final List<DeskTool.Parameter> FIELDS = List.of(
            field("say", "What you say to this step: one or two short sentences in German, for the ear.", true),
            field("window", "The window it is about, kind or id, e.g. chart; opened if it is not. Default: that of the step before. "
                    + "programm is the main window, einstellungen the settings, where only the user enters something.", false),
            field("instrument", "Security the window shall show, name, WKN or ISIN.", false),
            field("set", "Name of a setting; it is framed and then set to value.", false),
            field("value", "The choice, text or an / aus for set.", false),
            field("press", "Name of a button to press.", false),
            field("select", "Row to select, its number or words in it.", false),
            field("point", "What to frame, as for view_point. set, press and select frame by themselves.", false),
            field("table", "Table meant by select or point when there are several.", false),
            new DeskTool.Parameter("user", "The user does it themselves (set, press, select, or opening the window): it is framed, "
                    + "and the next step waits until it is done. Without any of these it waits until they go on.", DeskTool.Kind.FLAG, false),
            field("tool", "Another of your tools to call in this step, e.g. chart_draw.", false),
            field("arguments", "Its arguments as a JSON object.", false));
    /** What the other view tools call the same thing; a model that has just used one of them writes it so here as well. */
    private static final Map<String, String> ALSO = Map.of("panel", "window", "setting", "set", "button", "press", "row", "select", "target", "point");

    private StepScript() {
    }

    private static DeskTool.Parameter field(String name, String description, boolean required) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.TEXT, required);
    }

    /**
     * @param steps a list of entries, or the same as JSON text, as some models write it
     * @throws IllegalArgumentException in words for the model when the steps cannot be understood
     */
    static Walkthrough read(String title, Object steps) {
        List<Map<String, Object>> entries = entries(steps);
        if (entries.isEmpty()) throw new IllegalArgumentException("steps ist leer. Jeder Schritt braucht mindestens say.");
        if (entries.size() > MOST) throw new IllegalArgumentException("Höchstens " + MOST + " Schritte auf einmal; teil es auf.");
        List<Step> read = new ArrayList<>();
        String window = "";
        for (Map<String, Object> entry : entries) {
            String named = text(entry, "window");
            boolean same = named.isEmpty();
            if (!same) window = named;
            read.add(step(read.size() + 1, entry, window, !same));
        }
        return new Walkthrough(title, read);
    }

    private static Step step(int number, Map<String, Object> entry, String window, boolean named) {
        for (String name : entry.keySet()) {
            if (FIELDS.stream().noneMatch(field -> field.name().equals(name))) throw wrong(number, "Das Feld " + name + " gibt es nicht. Es gibt: "
                    + String.join(", ", FIELDS.stream().map(DeskTool.Parameter::name).toList()) + ".");
        }
        String say = text(entry, "say"), set = text(entry, "set"), press = text(entry, "press"), select = text(entry, "select");
        String point = text(entry, "point"), table = text(entry, "table"), tool = text(entry, "tool"), instrument = text(entry, "instrument");
        boolean user = ViewTools.flag(entry, "user");
        if (say.isEmpty()) throw wrong(number, "say fehlt.");
        boolean inWindow = !set.isEmpty() || !press.isEmpty() || !select.isEmpty() || !point.isEmpty();
        if (inWindow && window.isEmpty()) throw wrong(number, "window fehlt.");
        if (!set.isEmpty() && !entry.containsKey("value")) throw wrong(number, "Zu set fehlt value.");
        if (set.isEmpty() && entry.containsKey("value")) throw wrong(number, "Zu value fehlt set.");

        List<Move> moves = new ArrayList<>();
        Until until = Until.said();
        // Opening it themselves is the user's part when nothing else is asked of them in it.
        boolean opensIt = user && named && !inWindow && instrument.isEmpty();
        if (opensIt) until = Until.opened(window);
        else if (named || !instrument.isEmpty()) moves.add(Move.open(window, instrument));
        else if (inWindow) moves.add(Move.open(window));
        if (!tool.isEmpty()) moves.add(Move.tool(tool, arguments(number, entry.get("arguments"))));
        if (user) {
            if (!set.isEmpty()) {
                until = Until.stands(window, set, text(entry, "value"));
                moves.add(Move.point(window, set));
            } else if (!press.isEmpty()) {
                until = Until.pressed(window, press);
                moves.add(Move.point(window, press));
            } else if (!select.isEmpty()) {
                // A number says where the row is, not what stands in it: then any row will do.
                until = Until.selected(window, select.matches("\\d+") ? "" : select);
                moves.add(Move.point(window, select, table));
            } else if (!opensIt) until = Until.click();
        } else {
            if (!set.isEmpty()) moves.add(Move.set(window, set, text(entry, "value")));
            if (!press.isEmpty()) moves.add(Move.press(window, press));
            if (!select.isEmpty()) moves.add(Move.select(window, select, table));
        }
        if (!point.isEmpty()) moves.add(Move.point(window, point, table));
        return new Step(String.valueOf(number), say, moves, until);
    }

    private static List<Map<String, Object>> entries(Object steps) {
        Object given = steps;
        if (given instanceof String json) {
            try {
                given = JSON.readValue(json, Object.class);
            } catch (JsonProcessingException broken) {
                throw new IllegalArgumentException("steps ist keine Liste: " + broken.getOriginalMessage());
            }
        }
        if (!(given instanceof List<?> list)) throw new IllegalArgumentException("steps muss eine Liste von Schritten sein.");
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?> map)) throw wrong(entries.size() + 1, "Das ist kein Schritt.");
            Map<String, Object> read = new LinkedHashMap<>();
            map.forEach((name, value) -> {
                if (value != null) read.put(String.valueOf(name), value);
            });
            ALSO.forEach((other, name) -> {
                if (read.containsKey(other) && !read.containsKey(name)) read.put(name, read.remove(other));
            });
            entries.add(read);
        }
        return entries;
    }

    private static Map<String, Object> arguments(int number, Object given) {
        if (given == null) return Map.of();
        if (given instanceof Map<?, ?> map) {
            Map<String, Object> read = new LinkedHashMap<>();
            map.forEach((name, value) -> {
                if (value != null) read.put(String.valueOf(name), value);
            });
            return read;
        }
        if (given.toString().isBlank()) return Map.of();
        try {
            Map<String, Object> read = JSON.readValue(given.toString(), new TypeReference<LinkedHashMap<String, Object>>() { });
            read.values().removeIf(java.util.Objects::isNull);
            return read;
        } catch (JsonProcessingException broken) {
            throw wrong(number, "arguments ist kein JSON-Objekt.");
        }
    }

    private static String text(Map<String, Object> entry, String name) {
        return ViewTools.text(entry, name).strip();
    }

    private static IllegalArgumentException wrong(int number, String what) {
        return new IllegalArgumentException("Schritt " + number + ": " + what);
    }
}
