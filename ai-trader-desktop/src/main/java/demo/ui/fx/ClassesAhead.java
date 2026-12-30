package demo.ui.fx;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Reads the classes a start needs ahead, on threads of its own. Java reads and checks a class when it is used for the first
 * time, and a start uses some thousand of them, one after the other on a single thread. This way most of them are there
 * already when the window and the desk are put together.
 *
 * <p>The list comes from real starts ({@code gradlew :ai-trader-desktop:startClasses}). It may be out of date: a class that
 * has another name by now is passed over, and a new one is read when it is used, as ever.
 */
final class ClassesAhead {
    static final String LIST = "start-classes.txt";
    /** Set while the list is made anew: what the old one names must not find its way into the new one by itself. */
    private static final String OFF = "aitrader.classes-ahead.off";
    /** More threads would only wait for each other and take the processor from the start itself. */
    private static final int MOST = 4;

    private ClassesAhead() {
    }

    static void begin() {
        int processors = Runtime.getRuntime().availableProcessors();
        if (Boolean.getBoolean(OFF) || processors < 3) return;
        FutureTask<List<String>> names = new FutureTask<>(ClassesAhead::names);
        AtomicInteger next = new AtomicInteger();
        for (int i = 0; i < Math.min(MOST, processors / 2); i++) {
            Thread thread = new Thread(() -> {
                // The first one reads the list, the others wait for it.
                names.run();
                read(names, next);
            }, "classes-ahead-" + i);
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** The names in the order a start uses them. In the list a name that begins with a dot is in the package of the one before. */
    static List<String> names() throws IOException {
        try (InputStream list = ClassesAhead.class.getResourceAsStream(LIST)) {
            if (list == null) return List.of();
            List<String> names = new ArrayList<>();
            String within = "";
            for (String line : new String(list.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                String name = line.startsWith(".") ? within + line : line;
                within = name.substring(0, Math.max(0, name.lastIndexOf('.')));
                names.add(name);
            }
            return names;
        }
    }

    private static void read(FutureTask<List<String>> list, AtomicInteger next) {
        try {
            List<String> names = list.get();
            for (int at = next.getAndIncrement(); at < names.size(); at = next.getAndIncrement()) read(names.get(at));
        } catch (ExecutionException | InterruptedException without) {
            Logger.getLogger(ClassesAhead.class.getName()).log(Level.FINE, "The start reads its classes by itself", without);
        }
    }

    private static void read(String name) {
        try {
            // Asking for the constructors has Java check the class, too, which is the larger part of the work. Nothing of it runs.
            Class.forName(name, false, ClassesAhead.class.getClassLoader()).getDeclaredConstructors();
        } catch (ClassNotFoundException | LinkageError gone) {
            // Renamed or removed since the list was made.
        }
    }
}
