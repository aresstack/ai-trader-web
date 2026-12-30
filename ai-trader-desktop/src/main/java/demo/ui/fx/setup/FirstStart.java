package demo.ui.fx.setup;

import com.aresstack.aitrader.adapter.local.backup.DataFolder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Whether the program was just installed, and how far its setup got. A data folder without anything of the user's is
 * new; that is decided once, before the program writes files of its own there, and remembered until the user is through
 * with the setup. It belongs to this computer, not to the user's data: brought to another one, the data finds the setup
 * there still open, because KeePass has to be coupled on every computer anew.
 */
public final class FirstStart {
    private static final Logger LOG = Logger.getLogger(FirstStart.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FILE = "setup.json", OPEN = "open", STEP = "step";

    private final Path file;
    private volatile String step;

    private FirstStart(Path file, String step) {
        this.file = file;
        this.step = step;
    }

    /** To be called before anything is written into the data folder. A folder that cannot be looked at counts as used. */
    public static void look(Path home) {
        Path file = home.resolve(FILE);
        if (Files.exists(file)) return;
        try {
            write(file, DataFolder.unused(home), "");
        } catch (IOException | RuntimeException unreadable) {
            LOG.log(Level.WARNING, "Not known whether this is the first start.", unreadable);
        }
    }

    /** The setup that is still to be offered; empty once the user is through with it, and for everybody who had the program before. */
    public static Optional<FirstStart> open(Path home) {
        Path file = home.resolve(FILE);
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            JsonNode kept = JSON.readTree(file.toFile());
            return kept.path(OPEN).asBoolean(false) ? Optional.of(new FirstStart(file, kept.path(STEP).asText(""))) : Optional.empty();
        } catch (IOException unreadable) {
            LOG.log(Level.WARNING, "The setup is not offered.", unreadable);
            return Optional.empty();
        }
    }

    /** The step the user got to; empty at the beginning. */
    public String step() {
        return step;
    }

    /** Remembers the step, so that the setup goes on there after a restart. */
    public void at(String id) {
        if (id.equals(step)) return;
        step = id;
        keep(true);
    }

    /** The user is through with it; it is never offered again by itself. */
    public void done() {
        keep(false);
    }

    private void keep(boolean open) {
        try {
            write(file, open, step);
        } catch (IOException unwritable) {
            LOG.log(Level.WARNING, "The step of the setup is not remembered.", unwritable);
        }
    }

    private static void write(Path file, boolean open, String step) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(FILE + ".tmp");
        JSON.writeValue(temporary.toFile(), JSON.createObjectNode().put(OPEN, open).put(STEP, step));
        AtomicFiles.replace(temporary, file);
    }
}
