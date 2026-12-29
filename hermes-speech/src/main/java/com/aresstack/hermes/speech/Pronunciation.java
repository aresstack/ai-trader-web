package com.aresstack.hermes.speech;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The pronunciation list of the voice: words it would say wrongly, each with a spelling it says right, like the
 * lexicon of any speech program. A German voice reads "Trader" by German rules; written "Träider" it says the word
 * as Germans say it. The list is a text file with one {@code word=spelling} per line that the user can edit; it is
 * read again whenever it has changed, so a correction applies to the next sentence.
 */
public final class Pronunciation {
    private final Path file;
    private Map<String, String> words = new LinkedHashMap<>();
    private Pattern pattern;
    private FileTime loaded;

    public Pronunciation(Path file) {
        this.file = file;
    }

    /** The text with every listed word replaced by its spelling for the voice; whole words only, any case. */
    public synchronized String apply(String text) {
        load();
        if (pattern == null) return text;
        Matcher matcher = pattern.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(result,
                    Matcher.quoteReplacement(words.get(matcher.group().toLowerCase(Locale.ROOT))));
        }
        return matcher.appendTail(result).toString();
    }

    /** Adds or changes a word; a blank spelling removes it. */
    public synchronized void set(String word, String spelling) throws IOException {
        load();
        String key = word.strip().toLowerCase(Locale.ROOT);
        if (key.isEmpty() || key.contains("=")) throw new IllegalArgumentException("Kein Wort angegeben.");
        if (spelling == null || spelling.isBlank()) words.remove(key);
        else words.put(key, spelling.strip());
        List<String> lines = new ArrayList<>();
        lines.add("# Aussprache-Liste der Hermes-Stimme: Wort=Schreibweise, mit der die Stimme es richtig spricht.");
        words.forEach((listed, written) -> lines.add(listed + "=" + written));
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.write(file, lines, StandardCharsets.UTF_8);
        loaded = null;
        load();
    }

    /** The list as text, for the tool that shows it. */
    public synchronized String describe() {
        load();
        if (words.isEmpty()) return "Die Aussprache-Liste ist leer.";
        StringBuilder text = new StringBuilder();
        words.forEach((listed, written) -> text.append(listed).append(" → ").append(written).append('\n'));
        return text.toString().stripTrailing();
    }

    private void load() {
        try {
            if (!Files.isRegularFile(file)) {
                words = new LinkedHashMap<>();
                pattern = null;
                loaded = null;
                return;
            }
            FileTime modified = Files.getLastModifiedTime(file);
            if (modified.equals(loaded)) return;
            Map<String, String> read = new LinkedHashMap<>();
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int split = line.indexOf('=');
                if (line.isBlank() || line.strip().startsWith("#") || split < 1) continue;
                String word = line.substring(0, split).strip().toLowerCase(Locale.ROOT);
                String spelling = line.substring(split + 1).strip();
                if (!word.isEmpty() && !spelling.isEmpty()) read.put(word, spelling);
            }
            words = read;
            loaded = modified;
            if (read.isEmpty()) {
                pattern = null;
                return;
            }
            // Longest first, so that "Trading Desk" wins over "Trading".
            List<String> ordered = new ArrayList<>(read.keySet());
            ordered.sort(Comparator.comparingInt(String::length).reversed());
            StringBuilder alternatives = new StringBuilder();
            for (String word : ordered) {
                alternatives.append(alternatives.length() == 0 ? "" : "|").append(Pattern.quote(word));
            }
            pattern = Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + alternatives + ")(?![\\p{L}\\p{N}])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        } catch (IOException unreadable) {
            // An unreadable list must not silence the voice; it speaks the text as written.
            pattern = null;
        }
    }
}
