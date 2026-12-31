package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.SchoolContent;
import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import com.aresstack.aitrader.domain.school.PathQuestion;
import com.aresstack.aitrader.domain.school.Source;
import com.aresstack.aitrader.domain.school.WindowHelp;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Reads the school's files from the program ({@code /school/**}); their format is described in
 * {@code docs/architecture/trading-schule.md}. A field nobody knows is reported, because it is a slip of the
 * keyboard; what cannot be read is reported and left out, and everything else is there.
 */
public final class SchoolFiles {
    private static final String ROOT = "/school/";
    private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

    /** @param problems what could not be read, each with its file; empty when everything is fine */
    public record Loaded(SchoolContent content, List<String> problems) {
    }

    private final Function<String, InputStream> files;
    private final List<String> problems = new ArrayList<>();

    /** @param files opens a file by its path below {@code school/}; null from it when there is none */
    SchoolFiles(Function<String, InputStream> files) {
        this.files = files;
    }

    /** The files that come with the program. */
    public static Loaded bundled() {
        return new SchoolFiles(path -> SchoolFiles.class.getResourceAsStream(ROOT + path)).load();
    }

    /** An explaining picture as SVG text, or null when there is none of this name. */
    static String picture(String name) {
        try (InputStream in = SchoolFiles.class.getResourceAsStream(ROOT + "pictures/" + name)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            return null;
        }
    }

    Loaded load() {
        List<Course> courses = list("courses.json", true, this::course);
        List<Lesson> lessons = new ArrayList<>();
        for (Course course : courses) {
            for (String id : new LinkedHashSet<>(course.lessons())) {
                String path = "lessons/" + id + ".json";
                JsonNode node = read(path, true);
                if (node == null) continue;
                Lesson lesson = each(path, node, this::lesson);
                if (lesson == null) continue;
                if (lesson.id().equals(id)) lessons.add(lesson);
                else problems.add(path + ": Die Datei nennt sich „" + lesson.id() + "“, der Kurs erwartet „" + id + "“.");
            }
        }
        List<GlossaryTerm> terms = folder("terms", this::term);
        List<HowTo> howTos = folder("howto", this::howTo);
        List<WindowHelp> windows = list("windows.json", false, this::window);
        List<PathQuestion> path = list("path.json", false, this::pathQuestion);
        SchoolContent content = new SchoolContent(courses, lessons, terms, howTos, windows, new LinkedHashSet<>(index("pictures")), path);
        return new Loaded(content, List.copyOf(problems));
    }

    // ── Files ──────────────────────────────────────────────────

    private List<String> index(String folder) {
        String path = folder + "/index.json";
        JsonNode node = read(path, false);
        if (node == null) return List.of();
        List<String> names = new ArrayList<>();
        if (!node.isArray()) problems.add(path + ": Hier steht eine Liste mit Dateinamen.");
        else node.forEach(name -> names.add(name.asText()));
        return names;
    }

    private <T> List<T> folder(String folder, Function<Fields, T> reader) {
        List<T> all = new ArrayList<>();
        for (String name : index(folder)) all.addAll(list(folder + "/" + name, true, reader));
        return all;
    }

    private <T> List<T> list(String path, boolean required, Function<Fields, T> reader) {
        JsonNode node = read(path, required);
        if (node == null) return List.of();
        if (!node.isArray()) {
            problems.add(path + ": Hier steht eine Liste, also eckige Klammern außen herum.");
            return List.of();
        }
        List<T> all = new ArrayList<>();
        int number = 0;
        for (JsonNode entry : node) {
            number++;
            T read = each(path + ", Eintrag " + number, entry, reader);
            if (read != null) all.add(read);
        }
        return all;
    }

    private JsonNode read(String path, boolean required) {
        try (InputStream in = files.apply(path)) {
            if (in == null) {
                if (required) problems.add(path + ": Diese Datei gibt es nicht.");
                return null;
            }
            return JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (JsonProcessingException malformed) {
            var at = malformed.getLocation();
            problems.add(path + (at == null ? "" : ", Zeile " + at.getLineNr()) + ": Das ist kein gültiges JSON: " + malformed.getOriginalMessage());
            return null;
        } catch (IOException unreadable) {
            problems.add(path + ": Die Datei lässt sich nicht lesen: " + unreadable.getMessage());
            return null;
        }
    }

    private <T> T each(String where, JsonNode node, Function<Fields, T> reader) {
        Fields fields = new Fields(where, node);
        try {
            T read = reader.apply(fields);
            fields.done();
            return read;
        } catch (RuntimeException wrong) {
            problems.add(wrong instanceof Unreadable ? wrong.getMessage() : where + ": " + wrong.getMessage());
            return null;
        }
    }

    // ── Entries ────────────────────────────────────────────────

    private Course course(Fields fields) {
        return new Course(fields.text("id"), fields.text("title"), fields.optional("for"), fields.texts("lessons"));
    }

    private PathQuestion pathQuestion(Fields fields) {
        List<PathQuestion.Choice> choices = new ArrayList<>();
        for (Fields choice : fields.objects("choices")) {
            choices.add(new PathQuestion.Choice(choice.text("text"), choice.texts("means"), choice.texts("courses")));
            choice.done();
        }
        String about = fields.text("about");
        return new PathQuestion(Arrays.stream(PathQuestion.About.values()).filter(each -> each.word().equals(about)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("about kennt „" + about + "“ nicht. Zur Wahl: ziel, erfahrung, produkte.")),
                fields.text("ask"), choices);
    }

    private Lesson lesson(Fields fields) {
        String advisor = fields.optional("advisor");
        return new Lesson(fields.text("id"), fields.text("title"), fields.number("minutes"), advisor(advisor), fields.texts("needs"),
                fields.text("opening"), steps(fields), fields.text("remember"), fields.texts("next"), fields.texts("terms"),
                sources(fields), fields.date("asOf", true));
    }

    /** The advisors go by the ids the program gives them; the English words of the first draft mean the same. */
    private static String advisor(String word) {
        return switch (word) {
            case "", "market", "trade" -> "handel";
            case "politics" -> "politik";
            case "research" -> "forschung";
            default -> word;
        };
    }

    private List<Source> sources(Fields fields) {
        List<Source> sources = new ArrayList<>();
        for (Fields each : fields.objects("sources")) {
            sources.add(new Source(each.text("title"), each.text("url")));
            each.done();
        }
        return sources;
    }

    private List<LessonStep> steps(Fields fields) {
        List<LessonStep> steps = new ArrayList<>();
        int number = 0;
        for (Fields step : fields.objects("steps")) {
            number++;
            step.where = fields.where + ", Schritt " + number;
            steps.add(step(step));
            step.done();
        }
        return steps;
    }

    private LessonStep step(Fields fields) {
        if (fields.has("task")) {
            Fields until = fields.object("until");
            Goal goal = until == null ? null : goal(until);
            return new LessonStep.Task(fields.text("task"), goal, fields.optional("hint"), acts(fields, "show"));
        }
        if (fields.has("ask")) {
            JsonNode because = fields.node("because");
            List<String> reasons = because != null && because.isArray() ? fields.texts("because") : List.of(fields.text("because"));
            return new LessonStep.Question(fields.text("ask"), fields.texts("choices"), fields.number("right"), reasons);
        }
        if (fields.has("replay")) {
            return new LessonStep.Replay(fields.text("replay"), fields.has("cases") ? fields.number("cases") : LessonStep.Replay.USUAL_CASES,
                    fields.optional("say"));
        }
        if (fields.has("say")) return new LessonStep.Say(fields.text("say"), acts(fields, "do"), fields.optional("picture"));
        throw fields.wrong("Ein Schritt braucht „say“, „task“, „ask“ oder „replay“.");
    }

    private List<Act> acts(Fields fields, String name) {
        List<Act> acts = new ArrayList<>();
        for (Fields act : fields.objects(name)) {
            Map.Entry<String, Fields> one = act.only("Ein Handgriff");
            Fields inner = one.getValue();
            acts.add(switch (one.getKey()) {
                case "open" -> new Act.Open(inner.text("window"), example(inner));
                case "close" -> new Act.Close(inner.text("window"));
                case "set" -> new Act.Put(inner.text("window"), inner.text("setting"), inner.text("value"));
                case "point" -> new Act.Point(inner.text("window"), inner.text("target"), inner.optional("table"));
                case "select" -> new Act.Select(inner.text("window"), inner.text("row"), inner.optional("table"));
                case "press" -> new Act.Press(inner.text("window"), inner.text("button"));
                case "search" -> search(inner);
                case "draw" -> new Act.Draw(inner.optional("window", "chart"), figure(inner), inner.optional("text"));
                case "indicator" -> new Act.Indicator(inner.optional("window", "chart"), inner.text("name"), inner.flag("show", true));
                default -> throw inner.wrong("Einen Handgriff „" + one.getKey() + "“ gibt es nicht. Zur Wahl: open, close, set, point, select, press, search, draw, indicator.");
            });
            inner.done();
        }
        return acts;
    }

    private static Act.Example example(Fields fields) {
        String word = fields.optional("instrument");
        return word.isEmpty() ? null : Act.Example.of(word).orElseThrow(() -> fields.wrong("„instrument“ ist aktie, us-aktie oder index, nicht „" + word + "“."));
    }

    private static Act.Search search(Fields fields) {
        Act.Example example = example(fields);
        String text = fields.optional("text");
        if ((example == null) == text.isEmpty()) throw fields.wrong("Gesucht wird entweder nach „instrument“ oder nach „text“.");
        String by = fields.optional("by", "name");
        return new Act.Search(example, Act.By.of(by).orElseThrow(() -> fields.wrong("„by“ ist name, symbol, wkn oder isin, nicht „" + by + "“.")), text);
    }

    private static Act.Figure figure(Fields fields) {
        String word = fields.text("what");
        return Act.Figure.of(word).orElseThrow(() -> fields.wrong("„what“ ist unterstuetzung, widerstand, trendlinie, letzter-kurs, "
                + "letzte-kerze, groesste-kerze oder hoechster-umsatz, nicht „" + word + "“."));
    }

    private Goal goal(Fields fields) {
        Map.Entry<String, Fields> one = fields.only("„until“");
        Fields inner = one.getValue();
        Goal goal = switch (one.getKey()) {
            case "opened" -> new Goal.Opened(inner.text("window"));
            case "setting" -> new Goal.Setting(inner.text("window"), inner.text("setting"), inner.optional("value"));
            case "selected" -> new Goal.Selected(inner.text("window"), inner.optional("row"), inner.optional("table"));
            case "indicator" -> new Goal.IndicatorShown(inner.text("name"));
            case "drawn" -> new Goal.Drawn(inner.optional("tool"));
            case "watched" -> new Goal.Watched();
            case "alarm" -> new Goal.AlarmSet();
            case "practiceOrder" -> new Goal.PracticeOrder(side(inner), type(inner));
            default -> throw inner.wrong("Eine Bedingung „" + one.getKey() + "“ gibt es nicht. Zur Wahl: opened, setting, selected, "
                    + "indicator, drawn, watched, alarm, practiceOrder.");
        };
        inner.done();
        return goal;
    }

    private static Goal.PracticeOrder.Side side(Fields fields) {
        String word = fields.optional("side");
        return word.isEmpty() ? null : Goal.PracticeOrder.Side.of(word).orElseThrow(() -> fields.wrong("„side“ ist kauf oder verkauf, nicht „" + word + "“."));
    }

    private static Goal.PracticeOrder.Type type(Fields fields) {
        String word = fields.optional("type");
        return word.isEmpty() ? null : Goal.PracticeOrder.Type.of(word).orElseThrow(() ->
                fields.wrong("„type“ ist market, limit, stop, stop-limit oder trailing, nicht „" + word + "“."));
    }

    private GlossaryTerm term(Fields fields) {
        Fields show = fields.object("show");
        Act.Point place = null;
        Act.Put with = null;
        Act.Example about = null;
        if (show != null) {
            place = new Act.Point(show.text("window"), show.text("target"), show.optional("table"));
            Fields set = show.object("set");
            if (set != null) {
                with = new Act.Put(place.window(), set.text("setting"), set.text("value"));
                set.done();
            }
            about = example(show);
            show.done();
        }
        return new GlossaryTerm(fields.text("term"), fields.texts("also"), fields.text("short"), fields.optional("example"),
                fields.optional("watch"), place, with, about, fields.texts("evidence"), fields.texts("related"), fields.optional("lesson"), sources(fields),
                fields.date("asOf", false));
    }

    private HowTo howTo(Fields fields) {
        return new HowTo(fields.text("id"), fields.text("question"), fields.texts("also"), fields.optional("window"),
                fields.text("answer"), steps(fields), fields.optional("lesson"));
    }

    private WindowHelp window(Fields fields) {
        return new WindowHelp(fields.text("window"), fields.text("purpose"), fields.texts("howto"), fields.optional("lesson"), fields.texts("terms"));
    }

    /** Says what is wrong and where, for whoever writes the files. */
    private static final class Unreadable extends IllegalArgumentException {
        Unreadable(String message) {
            super(message);
        }
    }

    /** The fields of one JSON object. Remembers which were asked for, so that one nobody knows is noticed. */
    private static final class Fields {
        private final JsonNode node;
        private final Set<String> asked = new LinkedHashSet<>();
        private String where;

        Fields(String where, JsonNode node) {
            this.where = where;
            this.node = node;
            if (node == null || !node.isObject()) throw wrong("Hier steht ein Objekt, also geschweifte Klammern.");
        }

        boolean has(String name) {
            return node.hasNonNull(name);
        }

        JsonNode node(String name) {
            asked.add(name);
            return node.hasNonNull(name) ? node.get(name) : null;
        }

        String text(String name) {
            String text = optional(name);
            if (text.isEmpty()) throw wrong("„" + name + "“ fehlt.");
            return text;
        }

        String optional(String name) {
            return optional(name, "");
        }

        String optional(String name, String otherwise) {
            JsonNode value = node(name);
            if (value == null) return otherwise;
            if (!value.isValueNode()) throw wrong("„" + name + "“ ist ein Text.");
            String text = value.asText().strip();
            return text.isEmpty() ? otherwise : text;
        }

        int number(String name) {
            JsonNode value = node(name);
            if (value == null) throw wrong("„" + name + "“ fehlt.");
            if (!value.isInt()) throw wrong("„" + name + "“ ist eine ganze Zahl ohne Anführungszeichen.");
            return value.intValue();
        }

        boolean flag(String name, boolean otherwise) {
            JsonNode value = node(name);
            if (value == null) return otherwise;
            if (!value.isBoolean()) throw wrong("„" + name + "“ ist true oder false.");
            return value.booleanValue();
        }

        LocalDate date(String name, boolean required) {
            String text = required ? text(name) : optional(name);
            if (text.isEmpty()) return null;
            try {
                return LocalDate.parse(text);
            } catch (DateTimeParseException wrong) {
                throw wrong("„" + name + "“ ist ein Datum wie 2026-12-30.");
            }
        }

        List<String> texts(String name) {
            JsonNode value = node(name);
            if (value == null) return List.of();
            if (!value.isArray()) throw wrong("„" + name + "“ ist eine Liste.");
            List<String> texts = new ArrayList<>();
            for (JsonNode entry : value) {
                if (!entry.isValueNode() || entry.asText().isBlank()) throw wrong("„" + name + "“ enthält einen leeren Eintrag.");
                texts.add(entry.asText().strip());
            }
            return texts;
        }

        Fields object(String name) {
            JsonNode value = node(name);
            return value == null ? null : new Fields(where + ", " + name, value);
        }

        List<Fields> objects(String name) {
            JsonNode value = node(name);
            if (value == null) return List.of();
            if (!value.isArray()) throw wrong("„" + name + "“ ist eine Liste.");
            List<Fields> objects = new ArrayList<>();
            for (JsonNode entry : value) objects.add(new Fields(where + ", " + name, entry));
            return objects;
        }

        /** The one field this object may have, with the object in it. */
        Map.Entry<String, Fields> only(String what) {
            if (node.size() != 1) throw wrong(what + " nennt genau eine Sache, hier sind es " + node.size() + ".");
            String name = node.fieldNames().next();
            asked.add(name);
            return new LinkedHashMap<>(Map.of(name, new Fields(where + ", " + name, node.get(name)))).firstEntry();
        }

        void done() {
            List<String> unknown = new ArrayList<>();
            node.fieldNames().forEachRemaining(name -> {
                if (!asked.contains(name)) unknown.add("„" + name + "“");
            });
            if (!unknown.isEmpty()) throw wrong((unknown.size() == 1 ? "Das Feld " : "Die Felder ") + String.join(", ", unknown)
                    + (unknown.size() == 1 ? " kennt die Schule nicht." : " kennt die Schule nicht."));
        }

        Unreadable wrong(String what) {
            return new Unreadable(where + ": " + what);
        }
    }
}
