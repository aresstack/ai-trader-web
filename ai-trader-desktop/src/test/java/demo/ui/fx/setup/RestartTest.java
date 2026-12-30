package demo.ui.fx.setup;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** How the program starts itself again: as it was started, without what ties it to an IDE. */
class RestartTest {
    @Test void theNewRunIsStartedLikeThisOne() {
        String jar = new File("lib/a.jar").getAbsolutePath();
        List<String> command = Restart.command("/java/bin/java", List.of("--enable-preview", "-Xmx2g", "-Daitrader.home=/data",
                "-javaagent:/idea/lib/idea_rt.jar=5005:/idea/bin", "-agentlib:jdwp=transport=dt_socket,address=5005",
                "-Dai-trader.after=1", "-Dai-trader.sign=/tmp/old"), "lib/a.jar" + File.pathSeparator, List.of("-Dai-trader.after=77"),
                new String[]{"--demo"});
        assertEquals(List.of("/java/bin/java", "--enable-preview", "-Xmx2g", "-Daitrader.home=/data", "-Dai-trader.after=77",
                "-cp", jar, "com.aresstack.aitrader.launcher.Launcher", "--demo"), command);
    }

    @Test void anArgumentFileKeepsWindowsPaths() {
        assertEquals("\"C:\\\\Users\\\\A B\\\\x.jar\"", Restart.quoted("C:\\Users\\A B\\x.jar"));
        assertEquals("\"-Dname=\\\"x\\\"\"", Restart.quoted("-Dname=\"x\""));
    }

    @Test void whoeverWasNotStartedByTheEntryPointDoesNotRestart() {
        assertThrows(java.io.IOException.class, Restart::launch);
    }
}
