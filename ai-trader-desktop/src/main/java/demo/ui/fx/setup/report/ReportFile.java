package demo.ui.fx.setup.report;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The one file a problem report becomes: texts and pictures, packed, under a name one finds again. */
final class ReportFile {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm");

    /** One file inside. */
    record Part(String name, WindowPicture.Written content) {
        static Part text(String name, List<String> lines) {
            byte[] bytes = (String.join(System.lineSeparator(), lines) + System.lineSeparator()).getBytes(StandardCharsets.UTF_8);
            return new Part(name, out -> out.write(bytes));
        }
    }

    private ReportFile() {
    }

    /** What the picture of a window is called inside. */
    static String picture(int number) {
        return "bild-" + number + ".png";
    }

    /** Where the user looks for a file that is to be sent: the downloads, and without that folder the user's own. */
    static Path usualFolder() {
        Path home = Path.of(System.getProperty("user.home"));
        Path downloads = home.resolve("Downloads");
        return Files.isDirectory(downloads) ? downloads : home;
    }

    /** Writes everything into a new file; half of one never stays behind. */
    static Path write(Path folder, LocalDateTime now, List<Part> parts) throws IOException {
        Files.createDirectories(folder);
        Path unfinished = Files.createTempFile(folder, "AiTrader-Bericht", ".tmp");
        try {
            try (OutputStream file = Files.newOutputStream(unfinished); ZipOutputStream zip = new ZipOutputStream(file)) {
                for (Part part : parts) {
                    zip.putNextEntry(new ZipEntry(part.name()));
                    part.content().to(zip);
                    zip.closeEntry();
                }
            }
            return Files.move(unfinished, free(folder, "AiTrader-Bericht-" + TIME.format(now)), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(unfinished);
        }
    }

    private static Path free(Path folder, String name) {
        Path file = folder.resolve(name + ".zip");
        for (int again = 2; Files.exists(file); again++) file = folder.resolve(name + "-" + again + ".zip");
        return file;
    }
}
