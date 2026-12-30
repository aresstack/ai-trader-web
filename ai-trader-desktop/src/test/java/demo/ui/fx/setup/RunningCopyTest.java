package demo.ui.fx.setup;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Two copies on the same data would undo each other's work, so a second start brings the first one's window up. */
class RunningCopyTest {
    private static final Duration SHORT = Duration.ofMillis(400);

    @TempDir Path home;
    private final AtomicInteger shown = new AtomicInteger();
    private final List<Long> asked = new ArrayList<>();

    @AfterEach void end() {
        RunningCopy.current().ifPresent(RunningCopy::close);
    }

    private RunningCopy firstStart() {
        assertTrue(RunningCopy.takes(home, asked::add));
        return RunningCopy.current().orElseThrow();
    }

    private boolean secondStart() {
        return RunningCopy.comesUp(home, asked::add, Duration.ofSeconds(20));
    }

    @Test void theFirstStartFindsNobody() {
        assertFalse(secondStart());
        assertFalse(RunningCopy.comesUp(home.resolve("not/there"), asked::add, SHORT));
        assertEquals(List.of(), asked);
    }

    @Test void aSecondStartBringsTheWindowUpAndIsDone() {
        RunningCopy first = firstStart();
        assertTrue(secondStart(), "the window is still on its way and comes up by itself");
        assertEquals(0, shown.get());

        first.shows(shown::incrementAndGet, Runnable::run);
        assertTrue(secondStart());
        assertFalse(RunningCopy.takes(home, asked::add), "as often as somebody tries");
        assertEquals(2, shown.get());
        assertEquals(ProcessHandle.current().pid(), asked.getLast(), "Windows has to be told who may come to the front");
    }

    /** A window that hangs is no help to somebody who wants to work. */
    @Test void aWindowThatDoesNotComeUpDoesNotStopTheStart() {
        RunningCopy.begin(home, SHORT);
        RunningCopy.current().orElseThrow().shows(shown::incrementAndGet, never -> { });
        assertFalse(secondStart());
        RunningCopy.current().orElseThrow().shows(() -> {
            throw new IllegalStateException("kein Fenster");
        }, Runnable::run);
        assertFalse(secondStart());
    }

    /** Several times, because the system still lets in who asks in the very moment of closing. */
    @RepeatedTest(20) void aCopyThatHasClosedItsWindowIsNotAskedAnyMore() {
        RunningCopy copy = firstStart();
        copy.shows(shown::incrementAndGet, Runnable::run);
        copy.close();
        assertTrue(RunningCopy.current().isEmpty());
        assertFalse(secondStart());
        assertEquals(0, shown.get());
    }

    @Test void aWindowThatIsClosedWhileItComesUpDoesNotStopTheStart() {
        RunningCopy copy = firstStart();
        copy.shows(copy::close, Runnable::run);
        assertFalse(secondStart());
    }

    /** Closed and started again at once: the former run still writes, and its databases are locked until it has ended. */
    @Test void aCopyThatIsStillWritingIsWaitedFor() throws Exception {
        Process former = program(StillWriting.class);
        note(former.pid(), former.info().startInstant().orElse(Instant.EPOCH).toEpochMilli(), closedPort());
        assertTrue(former.isAlive());
        assertFalse(secondStart());
        assertFalse(former.isAlive(), "it was given the time it needed");
        assertEquals(List.of(former.pid()), asked);

        assertFalse(secondStart(), "its note is left over and means nothing");
        assertEquals(1, asked.size());
    }

    /** After a crash the number of the process can belong to any other program. */
    @Test void aNoteOfAnEarlierRunMeansNothing() throws IOException {
        note(ProcessHandle.current().pid(), 1_000, closedPort());
        assertFalse(secondStart());
        assertEquals(List.of(), asked);
        Files.writeString(home.resolve(RunningCopy.FILE), "{ not json");
        assertFalse(secondStart());
    }

    @Test void onlyWhoHasReadTheNoteIsAnswered() throws IOException {
        firstStart().shows(shown::incrementAndGet, Runnable::run);
        String port = Files.readString(home.resolve(RunningCopy.FILE)).replaceAll(".*\"port\":(\\d+).*", "$1");
        try (Socket stranger = new Socket(InetAddress.getLoopbackAddress(), Integer.parseInt(port))) {
            stranger.getOutputStream().write("GET / HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            assertEquals(-1, stranger.getInputStream().read());
        } catch (IOException hungUp) {
            // Closed with something still unread, which some systems report like this.
        }
        assertEquals(0, shown.get());
        assertTrue(secondStart(), "it is still there for the program");
        assertEquals(1, shown.get());
    }

    /** A double click too many: neither of the two has left a note yet when the other one looks for it. */
    @Test void twoStartsAtTheSameMomentGoOneAfterTheOther() throws Exception {
        Process other;
        try (var turn = FileChannel.open(home.resolve(RunningCopy.TURN), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            turn.lock();
            other = program(TakesTheFolder.class, home.toString());
            assertEquals("begins", other.inputReader().readLine());
            assertFalse(other.waitFor(700, TimeUnit.MILLISECONDS), "it is not its turn");
            assertFalse(Files.exists(home.resolve(RunningCopy.FILE)));
        }
        assertEquals("true", other.inputReader().readLine());
        other.waitFor();
    }

    /** The note is this computer's: neither does it make the folder look used, nor does it go into a backup. */
    @Test void theNoteIsNobodysData() {
        firstStart();
        assertTrue(Files.isRegularFile(home.resolve(RunningCopy.FILE)));
        FirstStart.look(home);
        assertTrue(FirstStart.open(home).isPresent());
    }

    private void note(long process, long started, int port) throws IOException {
        Files.writeString(home.resolve(RunningCopy.FILE), "{\"process\":" + process + ",\"started\":" + started + ",\"port\":" + port + ",\"word\":\"x\"}");
    }

    private static Process program(Class<?> main, String... args) throws IOException {
        List<String> command = new ArrayList<>(List.of(ProcessHandle.current().info().command().orElseThrow(), "-cp",
                System.getProperty("java.class.path"), main.getName()));
        command.addAll(List.of(args));
        return new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }

    private static int closedPort() throws IOException {
        try (var used = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return used.getLocalPort();
        }
    }

    /** A program that has closed its window and needs a moment for its data. */
    static final class StillWriting {
        public static void main(String[] args) throws InterruptedException {
            Thread.sleep(1_500);
        }
    }

    /** Another start of the program on the same folder. */
    static final class TakesTheFolder {
        public static void main(String[] args) {
            System.out.println("begins");
            System.out.println(RunningCopy.takes(Path.of(args[0]), process -> { }));
        }
    }
}
