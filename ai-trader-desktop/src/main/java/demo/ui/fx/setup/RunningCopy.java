package demo.ui.fx.setup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps two copies of the program from working on the same data folder. Each of them holds in memory what it has read
 * and writes whole files, so the one that saves last would undo what the other one saved, and a database opens only
 * for the first. A second start therefore asks the first one to come to the front, and ends.
 *
 * <p>The running copy leaves a note in the data folder: its process, and a port on this computer where it can be
 * asked. When nobody answers there the start goes on as if there were no note. Better two copies than none.
 */
public final class RunningCopy implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(RunningCopy.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper();
    /** The ending keeps both out of every backup: they say something about this computer only. */
    static final String FILE = "running.lock", TURN = "starting.lock";
    private static final String PROCESS = "process", STARTED = "started", PORT = "port", WORD = "word";
    private static final String HERE = "here";
    /** How long a start waits for a copy that has closed its window and is still writing. */
    private static final Duration PATIENCE = Duration.ofSeconds(10);
    /** How long the window may take to come up, longer than the interface is busy while the program starts. */
    private static final Duration COMES_UP = Duration.ofSeconds(5);
    private static final int CONNECTS_MILLIS = 1_000;
    /** Two programs read the time a process began a little differently. */
    private static final Duration SAME_START = Duration.ofSeconds(5);

    private static volatile RunningCopy current;

    private final Path file;
    private final Duration comesUp;
    private final String word;
    private final ServerSocket server;
    /** What brings the window up; null while there is none yet. */
    private volatile Runnable show;
    private volatile Executor ui;

    private RunningCopy(Path file, Duration comesUp) throws IOException {
        this.file = file;
        this.comesUp = comesUp;
        byte[] random = new byte[16];
        new SecureRandom().nextBytes(random);
        word = HexFormat.of().formatHex(random);
        server = new ServerSocket(0, 4, InetAddress.getLoopbackAddress());
    }

    // ── The start ─────────────────────────────────────────────

    /**
     * To be called before anything of the data folder is read. A copy that has just been closed is waited for. From
     * now on a second start finds this one; until {@link #shows} it is told that the window is on its way.
     *
     * @param comes told the process that is about to bring its window up; Windows wants to be asked for that
     * @return whether this start goes on; not when another copy works on the folder and has shown its window
     */
    public static boolean takes(Path home, LongConsumer comes) {
        try (FileChannel turn = turn(home)) {
            if (comesUp(home, comes, PATIENCE)) return false;
            begin(home, COMES_UP);
        } catch (IOException closing) {
            LOG.log(Level.FINE, "The turn is over all the same.", closing);
        }
        return true;
    }

    /** Two starts at the same moment, a double click too many, go one after the other: the second finds the first. */
    private static FileChannel turn(Path home) {
        FileChannel turn = null;
        try {
            Files.createDirectories(home);
            turn = FileChannel.open(home.resolve(TURN), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            turn.lock();
        } catch (IOException | RuntimeException without) {
            LOG.log(Level.FINE, "This folder knows no turns.", without);
        }
        return turn;
    }

    static boolean comesUp(Path home, LongConsumer comes, Duration patience) {
        long until = System.nanoTime() + patience.toNanos();
        Note note = read(home.resolve(FILE)).orElse(null);
        ProcessHandle other = note == null ? null : note.alive().orElse(null);
        if (other == null) return false;
        comes.accept(other.pid());
        if (ask(note)) return true;
        // Its window is closed and it is still writing, or it hangs.
        try {
            if (!other.equals(ProcessHandle.current())) other.onExit().get(until - System.nanoTime(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException still) {
            LOG.warning("Another copy, process " + other.pid() + ", neither answers nor ends.");
        }
        return false;
    }

    static void begin(Path home, Duration comesUp) {
        try {
            RunningCopy copy = new RunningCopy(home.resolve(FILE), comesUp);
            copy.leaveNote();
            copy.listen();
            current = copy;
        } catch (IOException | RuntimeException impossible) {
            LOG.log(Level.WARNING, "A second start will not be noticed.", impossible);
        }
    }

    /** This run as others can find it; empty when it does not keep watch, as in a test. */
    public static Optional<RunningCopy> current() {
        return Optional.ofNullable(current);
    }

    /** How the window is brought up. */
    public void shows(Runnable show, Executor ui) {
        this.ui = ui;
        this.show = show;
    }

    /**
     * Whoever starts the program from now on does not get this window any more, but waits until this process has
     * ended. The note goes only then.
     */
    @Override public void close() {
        if (current == this) current = null;
        try {
            server.close();
        } catch (IOException closing) {
            LOG.log(Level.FINE, "Still open.", closing);
        }
    }

    // ── The running copy ──────────────────────────────────────

    private void leaveNote() throws IOException {
        ProcessHandle self = ProcessHandle.current();
        Path temporary = file.resolveSibling(FILE + ".tmp");
        JSON.writeValue(temporary.toFile(), JSON.createObjectNode().put(PROCESS, self.pid())
                .put(STARTED, self.info().startInstant().map(Instant::toEpochMilli).orElse(0L))
                .put(PORT, server.getLocalPort()).put(WORD, word));
        AtomicFiles.replace(temporary, file);
        Runtime.getRuntime().addShutdownHook(new Thread(this::takeNoteAway, "running-copy-end"));
    }

    private void takeNoteAway() {
        try {
            if (read(file).filter(note -> note.word().equals(word)).isPresent()) Files.deleteIfExists(file);
        } catch (IOException left) {
            // Whoever reads it finds that the process has ended.
        }
    }

    private void listen() {
        Thread.ofPlatform().daemon().name("running-copy").start(() -> {
            while (!server.isClosed()) {
                try (Socket asking = server.accept()) {
                    answer(asking);
                } catch (IOException gone) {
                    // Closed, or somebody who hung up again.
                }
            }
        });
    }

    private void answer(Socket asking) throws IOException {
        asking.setSoTimeout(CONNECTS_MILLIS);
        String said = new String(asking.getInputStream().readNBytes(word.length()), StandardCharsets.US_ASCII);
        // Who asks in the very moment of closing is still let in by the system, and the user may close the window right now.
        if (!said.equals(word) || server.isClosed() || !up() || server.isClosed()) return;
        asking.getOutputStream().write(HERE.getBytes(StandardCharsets.US_ASCII));
        LOG.info("The program was started a second time; this window came up instead.");
    }

    /** Brings the window up and says whether it did; a window that hangs does not. */
    private boolean up() {
        Runnable show = this.show;
        if (show == null) return true;
        try {
            CompletableFuture.runAsync(show, ui).get(comesUp.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | RuntimeException hangs) {
            LOG.log(Level.WARNING, "The window did not come up.", hangs);
            return false;
        }
    }

    // ── Asking it ─────────────────────────────────────────────

    private static boolean ask(Note note) {
        try (Socket socket = new Socket(Proxy.NO_PROXY)) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), note.port()), CONNECTS_MILLIS);
            socket.setSoTimeout((int) COMES_UP.toMillis() + CONNECTS_MILLIS);
            socket.getOutputStream().write(note.word().getBytes(StandardCharsets.US_ASCII));
            InputStream answer = socket.getInputStream();
            return HERE.equals(new String(answer.readNBytes(HERE.length()), StandardCharsets.US_ASCII));
        } catch (IOException | IllegalArgumentException silent) {
            return false;
        }
    }

    private static Optional<Note> read(Path file) {
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            JsonNode kept = JSON.readTree(file.toFile());
            return Optional.of(new Note(kept.path(PROCESS).asLong(), kept.path(STARTED).asLong(), kept.path(PORT).asInt(), kept.path(WORD).asText("")));
        } catch (IOException unreadable) {
            return Optional.empty();
        }
    }

    /** What a running copy has left in the data folder. */
    private record Note(long process, long started, int port, String word) {
        /** The process, unless it has ended and its number was given to another program since. */
        Optional<ProcessHandle> alive() {
            return ProcessHandle.of(process).filter(ProcessHandle::isAlive).filter(handle -> started == 0
                    || handle.info().startInstant().map(begun -> Math.abs(begun.toEpochMilli() - started) < SAME_START.toMillis()).orElse(true));
        }
    }
}
