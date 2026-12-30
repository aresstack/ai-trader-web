package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.many.ValueText;
import javafx.scene.input.Clipboard;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * What somebody brings along to take values from: a text, or a file with one.
 *
 * @param text the text; empty as long as the file is not read
 * @param file where it comes from; null for a text that was copied
 */
record Pasted(String text, Path file) {
    /** The usual names of files with a table or a list in them. */
    static final List<String> FILES = List.of("*.csv", "*.tsv", "*.txt", "*.CSV", "*.TSV", "*.TXT");
    /** A list of securities is small; whatever is larger is something else. */
    private static final long LARGEST = 4_000_000;

    /** What lies in the clipboard or is dragged from another program; empty when neither text nor file. */
    static Optional<Pasted> of(Clipboard board) {
        if (board.hasFiles() && !board.getFiles().isEmpty()) return Optional.of(new Pasted("", board.getFiles().getFirst().toPath()));
        String text = board.hasString() ? board.getString() : null;
        return text == null || text.isBlank() ? Optional.empty() : Optional.of(new Pasted(text, null));
    }

    ValueText.Content values() {
        return ValueText.read(text);
    }

    /** What a list made of it is called, by the name of the file; empty for a copied text. */
    String title() {
        if (file == null) return "";
        String name = file.getFileName().toString();
        int end = name.lastIndexOf('.');
        return (end > 0 ? name.substring(0, end) : name).replace('_', ' ').strip();
    }

    /**
     * With the text of the file. Blocking.
     *
     * @throws IOException with a sentence for the user when there is no text to be had
     */
    Pasted read() throws IOException {
        if (file == null) return this;
        String name = "„" + file.getFileName() + "“";
        try {
            if (Files.isDirectory(file)) throw new IOException(name + " ist ein Ordner. Gebraucht wird eine CSV- oder Textdatei.");
            if (Files.size(file) > LARGEST) throw new IOException(name + " ist zu groß für eine Liste von Wertpapieren.");
            byte[] content = Files.readAllBytes(file);
            String text = ValueText.decode(content);
            // Spreadsheets in their own format and pictures are full of signs that no text has.
            if (text.indexOf('\0') >= 0 || text.startsWith("PK\u0003\u0004")) {
                throw new IOException(name + " ist keine Textdatei. Aus Excel heraus geht es auch so: die Zellen kopieren und hier einfügen.");
            }
            return new Pasted(text, file);
        } catch (java.nio.file.FileSystemException unreachable) {
            throw new IOException(name + " lässt sich nicht öffnen.", unreachable);
        }
    }
}
