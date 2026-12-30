package demo.ui.fx.theme;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The style sheets name their colours, and each theme says what they are. A name that no theme knows draws nothing and
 * reports nothing: the line, the text or the shadow is simply missing.
 */
class ThemeNamesTest {
    private static final Path SOURCES = Path.of("src/main");
    private static final Pattern NAME = Pattern.compile("-at-[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final Pattern DEFINITION = Pattern.compile("(" + NAME.pattern() + ")\\s*:");
    private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);

    @Test
    void bothThemesKnowTheSameNames() throws IOException {
        assertEquals(theme("metal"), theme("dark"));
    }

    @Test
    void everyColourThatIsNamedIsDefined() throws IOException {
        Set<String> known = theme("metal");
        Map<String, Set<String>> unknown = new TreeMap<>();
        for (Path file : files()) {
            String text = text(file);
            Set<String> here = found(DEFINITION, text);
            for (String name : found(NAME, text)) {
                if (!known.contains(name) && !here.contains(name)) unknown.computeIfAbsent(name, ignored -> new TreeSet<>()).add(file.getFileName().toString());
            }
        }
        assertTrue(unknown.isEmpty(), "Named, but no theme defines it: " + unknown);
    }

    private static Set<String> theme(String name) throws IOException {
        Set<String> names = found(DEFINITION, text(SOURCES.resolve("resources/demo/ui/fx/theme-" + name + ".css")));
        assertTrue(names.size() > 30, "Read only " + names);
        return names;
    }

    /** The style sheets, and the sources, because a few places set a style by themselves. */
    private static List<Path> files() throws IOException {
        try (Stream<Path> all = Files.walk(SOURCES)) {
            return all.filter(file -> file.toString().endsWith(".css") || file.toString().endsWith(".java")).toList();
        }
    }

    private static String text(Path file) throws IOException {
        return COMMENT.matcher(Files.readString(file)).replaceAll("");
    }

    private static Set<String> found(Pattern pattern, String text) {
        return pattern.matcher(text).results().map(match -> match.group(match.groupCount())).collect(Collectors.toCollection(TreeSet::new));
    }
}
