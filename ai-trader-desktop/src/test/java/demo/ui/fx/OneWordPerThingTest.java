package demo.ui.fx;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * On screen a thing has one name, in every window and in the trading school. The words, and why these, are in
 * docs/oberflaeche/woerter.md. This reads the texts in the sources of all modules and in the files of the school.
 */
class OneWordPerThingTest {
    /** @param instead what the user reads in its place */
    private record Word(Pattern pattern, String instead) {
        static Word of(String pattern, String instead) {
            return new Word(Pattern.compile(pattern, Pattern.UNICODE_CHARACTER_CLASS), instead);
        }
    }

    private static final List<Word> WORDS = List.of(
            Word.of("\\bInstrument(e|en|s|es)?\\b|\\bInstrumenten\\w+|\\bInstrumentdetails\\b", "Wertpapier"),
            Word.of("\\bSpreads?\\b", "Spanne"),
            Word.of("\\bBreak-?[Ee]ven\\b", "Gewinnschwelle"),
            Word.of("\\bPanels?\\b", "Fenster"),
            Word.of("\\bIndikator-?[Pp]rofil(e|en|s)?\\b", "Vorlage"),
            Word.of("\\bFinders?\\b", "Suche"),
            Word.of("(?<!omdirect )\\bInformers?\\b", "comdirect"),
            Word.of("\\bRückrechnung(en)?\\b", "Rücktest"),
            Word.of("\\bGebührentarif\\w*|\\bTarifgebühr\\w*|\\bPreisverzeichnis\\w*|\\blaut Tarif\\b", "Preisliste"),
            Word.of("(?<![-\\w])Stops?(?![-\\w])", "Stopp"),
            Word.of("^Verbinden$|\\b[Mm]it (comdirect|dem Broker) verb[iu]nden\\b|\\bnach dem Verbinden\\b", "Anmelden"),
            Word.of("\\bTrailing Stop\\b|\\bTrailing-Stopp|\\bStopp-(Limit|Order)\\b", "Trailing-Stop, Stop-Limit, Stop-Order"));
    /** Most texts hold none of them; this finds out fast. */
    private static final Pattern WORTH_A_LOOK = Pattern.compile("Instrument|Spread|Break|Panel|Finder|Informer|Rückrechnung|Tarif|tarif|Preisverzeichnis|Stop|rofil|Verbinden|verb[iu]nden");

    /**
     * Where a word stands for something else, or where the user may type it: every file with the texts it may hold. A
     * single word is the whole text, a sentence may be a part of it.
     */
    private static final Map<String, Set<String>> ALLOWED = Map.ofEntries(
            // Words by which the search finds a window, a page or a calculator, also in the language of other programs.
            Map.entry("PanelAbout.java", Set.of("Instrument", "Spread")),
            Map.entry("SettingsTopic.java", Set.of("Finder")),
            Map.entry("Calculators.java", Set.of("Gewinnschwelle Gebühren Kosten Break-even")),
            // The name of the title of a window from before, for models and lessons that still use it.
            Map.entry("Setting.java", Set.of("Instrument")),
            Map.entry("DeskEntries.java", Set.of("Verbinden")),
            // The kind of an order, as every bank calls it.
            Map.entry("OrderReviewText.java", Set.of("Stop")),
            Map.entry("TradeMarkerText.java", Set.of("Stop")),
            Map.entry("PracticeBroker.java", Set.of("Stop")),
            Map.entry("OrderDraft.java", Set.of("Stop")),
            Map.entry("DemoOrderBroker.java", Set.of("Stop")),
            // What the pages of comdirect call it, and where something was read.
            Map.entry("DemoDerivativeFinder.java", Set.of("Spread")),
            Map.entry("TermsReader.java", Set.of("Finder")),
            // Musical instruments.
            Map.entry("Composer.java", Set.of("Instrument der Melodie")),
            Map.entry("HistoricalChartView.java", Set.of("der langfristige Verlauf gibt ihr das Instrument")),
            Map.entry("nachrichten.json", Set.of("fliegt dann ohne Instrumente")));
    /** For developers: the register of what was read from where, and how sure that is. Not shown. */
    private static final Set<String> NOT_SHOWN = Set.of("ComdirectDataPaths.java", "ProviderRegister.java", "DesignPreviewApp.java");

    /** A text, a text block, or what may look like one and is none: a comment, a character. */
    private static final Pattern LITERAL = Pattern.compile("\"\"\"(.*?)\"\"\"|\"((?:[^\"\\\\\\n]|\\\\.)*)\"|//[^\\n]*|/\\*.*?\\*/|'(?:[^'\\\\]|\\\\.)'", Pattern.DOTALL);
    /** What is said to developers and models is English and may use the words of the source. */
    private static final Pattern ENGLISH = Pattern.compile("\\b(the|is|are|must|and|or|not|of|to|for)\\b");
    /** Other names of a term, by which it is found, and the pages it comes from. */
    private static final Pattern NOT_READ = Pattern.compile("\\s*\"(also|url)\":");

    @Test
    void everyWindowUsesTheSameWords() throws IOException {
        List<String> wrong = new ArrayList<>();
        int[] texts = {0};
        try (Stream<Path> modules = Files.list(Path.of(".."))) {
            for (Path module : modules.filter(folder -> folder.getFileName().toString().startsWith("ai-trader-")).toList()) {
                Path sources = module.resolve("src/main/java");
                if (!Files.isDirectory(sources)) continue;
                files(sources, ".java", (file, source) -> {
                    Matcher literal = LITERAL.matcher(source);
                    while (literal.find()) {
                        String text = literal.group(1) == null ? literal.group(2) : literal.group(1);
                        if (text == null || ENGLISH.matcher(text).find()) continue;
                        texts[0]++;
                        int start = literal.start();
                        check(file, () -> 1 + (int) source.substring(0, start).chars().filter(sign -> sign == '\n').count(), text, wrong);
                    }
                });
            }
        }
        assertTrue(texts[0] > 10_000, "Read only " + texts[0] + " texts");
        assertEquals(List.of(), wrong, "The words of the program are in docs/oberflaeche/woerter.md");
    }

    @Test
    void theSchoolUsesTheWordsOfTheWindows() throws IOException {
        List<String> wrong = new ArrayList<>();
        int[] texts = {0};
        files(Path.of("src/main/resources/school"), ".json", (file, source) -> {
            List<String> lines = source.lines().toList();
            for (int line = 0; line < lines.size(); line++) {
                if (NOT_READ.matcher(lines.get(line)).lookingAt()) continue;
                texts[0]++;
                int number = line + 1;
                check(file, () -> number, lines.get(line), wrong);
            }
        });
        assertTrue(texts[0] > 3_000, "Read only " + texts[0] + " lines");
        assertEquals(List.of(), wrong, "The words of the program are in docs/oberflaeche/woerter.md");
    }

    private static void check(String file, IntSupplier line, String text, List<String> wrong) {
        if (NOT_SHOWN.contains(file) || !WORTH_A_LOOK.matcher(text).find()) return;
        for (Word word : WORDS) {
            Matcher found = word.pattern().matcher(text);
            if (!found.find()) continue;
            if (ALLOWED.getOrDefault(file, Set.of()).stream().anyMatch(fine -> fine.contains(" ") ? text.contains(fine) : text.equals(fine))) continue;
            wrong.add(file + ":" + line.getAsInt() + " says „" + found.group() + "“, everywhere else it is „" + word.instead() + "“: " + text.strip());
        }
    }

    private static void files(Path folder, String ending, BiConsumer<String, String> read) throws IOException {
        try (Stream<Path> all = Files.walk(folder)) {
            for (Path file : all.filter(path -> path.toString().endsWith(ending)).sorted().toList()) {
                read.accept(file.getFileName().toString(), Files.readString(file));
            }
        }
    }
}
