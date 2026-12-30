package demo.ui.fx.setup;

import com.aresstack.aitrader.launcher.Launcher;
import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.scene.Cursor;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Lets the program start itself again, the way it was started this time. The new run is started first and waits
 * until the present one has ended, so that the two never work on the same data; when it cannot be started, the
 * present one simply goes on.
 */
public final class Restart {
    private static final Logger LOG = Logger.getLogger(Restart.class.getName());
    /** Tells the new run for which process it has to wait. */
    private static final String AFTER = "ai-trader.after";
    /** Names a file the new run creates as soon as it is there. */
    private static final String SIGN = "ai-trader.sign";
    private static final long COMES_UP_SECONDS = 40;
    private static final long ENDS_SECONDS = 60;
    /** Windows takes no longer command line; a class path from an IDE can be longer. */
    private static final int LONGEST_COMMAND = 30_000;

    private static volatile String[] arguments;
    private static volatile boolean ending;

    private Restart() {
    }

    /** The first thing the program does: remembers how it was started and waits for the run it follows. */
    public static void begin(String[] args) {
        arguments = args.clone();
        String sign = System.clearProperty(SIGN);
        String after = System.clearProperty(AFTER);
        if (sign != null) {
            try {
                Files.writeString(Path.of(sign), "here");
            } catch (IOException | RuntimeException unwritable) {
                System.err.println("AiTrader: " + unwritable);
            }
        }
        if (after != null) await(after);
    }

    private static void await(String process) {
        try {
            ProcessHandle former = ProcessHandle.of(Long.parseLong(process)).orElse(null);
            if (former != null) former.onExit().get(ENDS_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | NumberFormatException still) {
            // Whoever needs the former run to be gone checks that again.
            System.err.println("AiTrader: the former run has not ended: " + still);
        }
    }

    /**
     * Starts the new run and returns once it is there and waits; {@link #end} then makes room for it. Takes some
     * seconds and must not be called on the thread of the user interface.
     *
     * @throws IOException when it did not start; nothing has changed then
     */
    public static void launch() throws IOException {
        String[] args = arguments;
        Optional<String> java = ProcessHandle.current().info().command();
        if (args == null || java.isEmpty()) throw new IOException("Das Programm kann sich hier nicht selbst neu starten.");
        Path sign = Files.createTempFile("aitrader-", ".sign");
        Files.delete(sign);
        List<String> command = command(java.get(), ManagementFactory.getRuntimeMXBean().getInputArguments(),
                System.getProperty("java.class.path"),
                List.of("-D" + AFTER + "=" + ProcessHandle.current().pid(), "-D" + SIGN + "=" + sign), args);
        Path file = null;
        try {
            if (command.stream().mapToInt(part -> part.length() + 3).sum() > LONGEST_COMMAND) {
                file = Files.createTempFile("aitrader-", ".args");
                Files.write(file, command.subList(1, command.size()).stream().map(Restart::quoted).toList(), nativeEncoding());
                command = List.of(command.getFirst(), "@" + file);
            }
            Process next = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(COMES_UP_SECONDS);
            while (!Files.exists(sign)) {
                if (!next.isAlive()) throw new IOException("Der neue Start ist fehlgeschlagen (Code " + next.exitValue() + ").");
                if (System.nanoTime() > until) {
                    next.destroy();
                    throw new IOException("Der neue Start hat sich nicht gemeldet.");
                }
                Thread.sleep(50);
            }
            LOG.info("The program starts again as process " + next.pid());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IOException("Der neue Start wurde abgebrochen.", stopped);
        } finally {
            for (Path temporary : new Path[]{file, sign}) {
                try {
                    if (temporary != null) Files.deleteIfExists(temporary);
                } catch (IOException left) {
                    LOG.log(Level.FINE, "Left behind: " + temporary, left);
                }
            }
        }
    }

    /**
     * Starts the program again, from the user interface: the new run comes up in the background, then the present
     * one ends. When it does not come up the user is asked to start it, and nothing else happens.
     */
    public static void again() {
        cursor(Cursor.WAIT);
        Thread starter = new Thread(() -> {
            try {
                launch();
                Platform.runLater(Restart::end);
            } catch (IOException | RuntimeException impossible) {
                LOG.log(Level.WARNING, "No restart.", impossible);
                Platform.runLater(() -> {
                    cursor(null);
                    Dialogs.decorate(impossible()).show();
                });
            }
        }, "restart");
        starter.setDaemon(true);
        starter.start();
    }

    private static Alert impossible() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, "Bitte beende das Programm und starte es wieder.", ButtonType.OK);
        alert.setTitle("Neu starten");
        alert.setHeaderText(null);
        Window owner = Window.getWindows().stream().filter(Window::isFocused).findFirst().orElse(null);
        if (owner != null) alert.initOwner(owner);
        return alert;
    }

    private static void cursor(Cursor cursor) {
        for (Window window : Window.getWindows()) {
            if (window.getScene() != null) window.getScene().setCursor(cursor);
        }
    }

    /**
     * Ends the program. Windows that somebody waits for are closed first, the last one opened first: the toolkit
     * cannot end while one of them is open. To be called on the thread of the user interface.
     */
    public static void end() {
        ending = true;
        List<Window> open = new ArrayList<>(Window.getWindows());
        for (Window window : open.reversed()) {
            if (window instanceof Stage stage && stage.getModality() != Modality.NONE) stage.close();
        }
        // Their callers go on in between.
        Platform.runLater(() -> Platform.runLater(Platform::exit));
    }

    /** Whether the program closes only to start again. */
    public static boolean ending() {
        return ending;
    }

    /**
     * The command line of the new run: the same Java with the same options and class path. Only what ties this
     * run to an IDE or a debugger is left out, since those do not know the new one.
     */
    static List<String> command(String java, List<String> options, String classPath, List<String> added, String[] args) {
        List<String> command = new ArrayList<>();
        command.add(java);
        for (String option : options) {
            boolean tied = option.startsWith("-javaagent:") || option.startsWith("-agentlib:") || option.startsWith("-agentpath:")
                    || option.startsWith("-Xrunjdwp") || option.equals("-Xdebug")
                    || option.startsWith("-D" + AFTER + "=") || option.startsWith("-D" + SIGN + "=");
            if (!tied) command.add(option);
        }
        command.addAll(added);
        command.add("-cp");
        command.add(absolute(classPath));
        command.add(Launcher.class.getName());
        command.addAll(List.of(args));
        return command;
    }

    private static String absolute(String classPath) {
        List<String> places = new ArrayList<>();
        for (String place : classPath.split(File.pathSeparator)) {
            if (!place.isEmpty()) places.add(new File(place).getAbsolutePath());
        }
        return String.join(File.pathSeparator, places);
    }

    /** One line of an argument file, in which a backslash inside quotes stands for itself only when doubled. */
    static String quoted(String part) {
        return '"' + part.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /** The java command reads argument files in the encoding of the operating system. */
    private static Charset nativeEncoding() {
        try {
            return Charset.forName(System.getProperty("sun.jnu.encoding", System.getProperty("native.encoding", "UTF-8")));
        } catch (IllegalArgumentException unknown) {
            return Charset.defaultCharset();
        }
    }
}
