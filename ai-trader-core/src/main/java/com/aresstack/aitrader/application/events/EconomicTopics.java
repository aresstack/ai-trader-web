package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventKind;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the dates of the economic calendar mean, in plain German. The sources list one release as many
 * rows with English names; a topic gathers the rows, names them and says what is measured, why it counts
 * and what a surprise means. The texts live in {@code economic-topics.txt}, not in code.
 */
public final class EconomicTopics {
    /** How much a date moves share prices in general. */
    public enum Weight {
        HIGH, MEDIUM, LOW;

        Weight less() {
            return this == HIGH ? MEDIUM : LOW;
        }
    }

    /** The part of the economy a topic belongs to; decides its symbol and nothing else. */
    public enum Field {
        CENTRAL_BANK("Notenbank"), PRICES("Preise"), JOBS("Arbeitsmarkt"), GROWTH("Wachstum"), MOOD("Stimmung"), SPENDING("Konsum"),
        INDUSTRY("Industrie"), HOUSING("Immobilien"), ENERGY("Energie"), BONDS("Anleihen"), TRADE("Außenhandel"), POLITICS("Politik"),
        HOLIDAY("Feiertag"), OTHER("Konjunktur");

        private final String label;

        Field(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Stage words the sources append to a title, and what they mean. */
    private static final Map<String, String> STAGES = Map.ofEntries(Map.entry(" prel", "vorläufig"), Map.entry(" flash", "erste Schätzung"),
            Map.entry(" adv", "erste Schätzung"), Map.entry(" 2nd est", "zweite Schätzung"), Map.entry(" 3rd est", "dritte Schätzung"),
            Map.entry(" final", "endgültig"));

    private static final EconomicTopics STANDARD = read();

    private final List<Topic> topics;

    private EconomicTopics(List<Topic> topics) {
        this.topics = List.copyOf(topics);
    }

    /** The topics that come with the program. */
    public static EconomicTopics standard() {
        return STANDARD;
    }

    /** One row name; {@code *} on the left is carried over to the right. */
    private record Row(Pattern title, String german) {
    }

    /** A gathered release with everything the calendar says about it. */
    public static final class Topic {
        private final String id;
        private final Map<String, String> values;
        private final List<Pattern> match;
        private final List<Pattern> not;
        private final List<Pattern> main;
        private final List<Pattern> high;
        private final List<Pattern> low;
        private final List<Row> rows;
        private final Field field;

        private Topic(String id, Map<String, String> values, List<Row> rows) {
            this.id = id;
            this.values = Map.copyOf(values);
            this.rows = List.copyOf(rows);
            match = patterns(values.get("match"));
            not = patterns(values.get("not"));
            main = patterns(values.get("main"));
            high = patterns(values.get("high"));
            low = patterns(values.get("low"));
            field = Field.valueOf(value("kind", "other").toUpperCase(Locale.ROOT).replace('-', '_'));
        }

        public String id() {
            return id;
        }

        public Field field() {
            return field;
        }

        private String value(String key, String otherwise) {
            return values.getOrDefault(key, otherwise);
        }

        /** Name of the entry in a country, e.g. "US-Inflation" or "Inflation Deutschland". */
        public String name(String country) {
            String land = EventCountries.name(country);
            String own = values.get("name in " + land);
            if (own != null) return own;
            String name = value("name", id);
            if (EventCountries.USA.equals(land)) return "US-" + name;
            return land.isEmpty() || values.containsKey("only") ? name : name + " " + land;
        }

        /** The entry is called like its row, because the topic alone says too little, e.g. for speeches. */
        public boolean namedByRow() {
            return "yes".equals(value("own", ""));
        }

        /** What is measured, in one or two sentences. */
        public String what() {
            return value("what", "");
        }

        /** Why it matters to share prices. */
        public String why() {
            return value("why", "");
        }

        /** What a figure above the expectation means; empty when nothing general can be said. */
        public String higher() {
            return value("higher", "");
        }

        /** What a figure below the expectation means; empty when nothing general can be said. */
        public String lower() {
            return value("lower", "");
        }

        /** How much this row moves prices when it comes from that country. */
        public Weight weight(String title, String country) {
            String land = EventCountries.name(country);
            String own = values.get("weight in " + land);
            Weight weight = Weight.valueOf((own != null ? own : value("weight", "low")).toUpperCase(Locale.ROOT));
            if (own == null && !EventCountries.near(land)) weight = weight.less();
            String plain = plain(title);
            if (matches(low, title) || matches(low, plain)) return weight.less();
            if (matches(high, title) || matches(high, plain)) return EventCountries.near(land) ? Weight.HIGH : Weight.MEDIUM;
            return weight;
        }

        /** Place of a row as key figure, 0 for the best; rows that never carry it come last. */
        public int rank(String title) {
            String plain = plain(title);
            for (int index = 0; index < main.size(); index++) {
                if (main.get(index).matcher(plain).matches() || main.get(index).matcher(small(title)).matches()) return index;
            }
            return main.size();
        }

        /** True when the row can carry the key figure of the topic. */
        public boolean keyRow(String title) {
            return main.isEmpty() || rank(title) < main.size();
        }

        /** The German name of a row with its stage, e.g. "Wachstum zum Vorquartal (endgültig)"; unknown rows keep the source's words. */
        public String rowName(String title) {
            String text = title == null ? "" : title.strip();
            String lower = small(text);
            String stage = stage(lower);
            String plain = stage.isEmpty() ? text : text.substring(0, text.length() - stage.length());
            for (Row row : rows) {
                Matcher found = row.title().matcher(plain);
                if (!found.matches()) continue;
                String german = found.groupCount() == 0 ? row.german() : row.german().replace("*", found.group(1).strip());
                return stage.isEmpty() ? german : german + " (" + STAGES.get(stage) + ")";
            }
            return text;
        }

        private boolean fits(String title, String country) {
            String only = values.get("only");
            if (only != null && !only.equals(EventCountries.name(country))) return false;
            return (matches(match, title) || matches(match, plain(title))) && !matches(not, title);
        }

        @Override public String toString() {
            return id;
        }
    }

    /** The topic a row belongs to; empty for a title no topic knows. */
    public Optional<Topic> of(String title, String country) {
        if (title == null || title.isBlank()) return Optional.empty();
        return topics.stream().filter(topic -> topic.fits(title, country)).findFirst();
    }

    /** The topic of a calendar date; one without a known title still has the texts of its kind. */
    public Optional<Topic> of(EventKind kind, String title, String country) {
        Optional<Topic> known = of(title, country);
        if (known.isPresent()) return known;
        return kind == EventKind.POLITICS ? topic("politik") : kind == EventKind.CENTRAL_BANK ? topic("zinsentscheid") : Optional.empty();
    }

    public Optional<Topic> topic(String id) {
        return topics.stream().filter(topic -> topic.id().equals(id)).findFirst();
    }

    public List<Topic> topics() {
        return topics;
    }

    // --- Reading -------------------------------------------------------------------------------

    private static String small(String text) {
        return text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
    }

    private static String stage(String lower) {
        return STAGES.keySet().stream().filter(lower::endsWith).findFirst().orElse("");
    }

    /** The title in lower case without the word for its stage. */
    private static String plain(String title) {
        String lower = small(title);
        return lower.substring(0, lower.length() - stage(lower).length());
    }

    private static boolean matches(List<Pattern> patterns, String title) {
        String text = small(title);
        return patterns.stream().anyMatch(pattern -> pattern.matcher(text).matches());
    }

    private static List<Pattern> patterns(String line) {
        if (line == null) return List.of();
        return Arrays.stream(line.split(";")).map(String::strip).filter(text -> !text.isEmpty()).map(text -> pattern(text, false)).toList();
    }

    private static Pattern pattern(String text, boolean capture) {
        StringBuilder expression = new StringBuilder();
        for (String part : text.split("\\*", -1)) {
            if (!expression.isEmpty()) expression.append(capture ? "(.*)" : ".*");
            else expression.append("\\A");
            expression.append(Pattern.quote(part));
        }
        return Pattern.compile(expression.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL);
    }

    private static EconomicTopics read() {
        try (InputStream stream = Objects.requireNonNull(EconomicTopics.class.getResourceAsStream("economic-topics.txt"), "economic-topics.txt");
             BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            List<Topic> topics = new ArrayList<>();
            String id = "";
            Map<String, String> values = new LinkedHashMap<>();
            List<Row> rows = new ArrayList<>();
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                String text = line.strip();
                if (text.isEmpty() || text.startsWith("#")) continue;
                if (text.startsWith("[") && text.endsWith("]")) {
                    if (!id.isEmpty()) topics.add(new Topic(id, values, rows));
                    id = text.substring(1, text.length() - 1);
                    values = new LinkedHashMap<>();
                    rows = new ArrayList<>();
                    continue;
                }
                int split = text.indexOf('=');
                String key = text.substring(0, split).strip();
                String value = text.substring(split + 1).strip();
                if (key.equals("row")) {
                    int arrow = value.indexOf('>');
                    rows.add(new Row(pattern(value.substring(0, arrow).strip(), true), value.substring(arrow + 1).strip()));
                } else {
                    values.put(key, value);
                }
            }
            if (!id.isEmpty()) topics.add(new Topic(id, values, rows));
            return new EconomicTopics(topics);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
