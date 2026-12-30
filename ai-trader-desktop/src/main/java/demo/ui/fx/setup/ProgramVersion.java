package demo.ui.fx.setup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** Which version of the program runs: the one its jar names, or the commit when it is started from its sources. */
public final class ProgramVersion {
    private ProgramVersion() {
    }

    public static String text() {
        String packed = demo.ui.fx.AiTraderDesktop.class.getPackage().getImplementationVersion();
        Optional<String> commit = commit(Path.of("").toAbsolutePath());
        if (packed != null) return packed;
        return commit.map(id -> "Quelltext " + id).orElse("Quelltext");
    }

    /** The commit the working copy around this folder stands on, short, with the name of its branch. */
    static Optional<String> commit(Path folder) {
        for (Path place = folder; place != null; place = place.getParent()) {
            Path git = place.resolve(".git");
            if (!Files.isDirectory(git)) continue;
            try {
                String head = Files.readString(git.resolve("HEAD")).strip();
                if (!head.startsWith("ref: ")) return Optional.of(shortened(head));
                String branch = head.substring("ref: ".length());
                String name = branch.replaceFirst("^refs/heads/", "");
                Path loose = git.resolve(branch);
                if (Files.isRegularFile(loose)) return Optional.of(shortened(Files.readString(loose).strip()) + " (" + name + ")");
                for (String line : Files.readAllLines(git.resolve("packed-refs"))) {
                    if (line.endsWith(" " + branch)) return Optional.of(shortened(line) + " (" + name + ")");
                }
            } catch (IOException | RuntimeException unreadable) {
                return Optional.empty();
            }
            return Optional.empty();
        }
        return Optional.empty();
    }

    private static String shortened(String commit) {
        return commit.substring(0, Math.min(8, commit.length()));
    }
}
