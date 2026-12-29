package com.aresstack.aitrader.launcher;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LauncherTest {
    @Test void recognisesTheFlagsTheApplicationNeeds() {
        assertFalse(Launcher.flagsPresent(List.of()));
        assertFalse(Launcher.flagsPresent(List.of("--enable-preview")), "native access is needed as well");
        assertFalse(Launcher.flagsPresent(List.of("--enable-preview", "--enable-native-access=ALL-UNNAMED")),
                "the vector module is needed as well, for the speech recognition");
        assertFalse(Launcher.flagsPresent(List.of("--enable-preview", "--enable-native-access=ALL-UNNAMED",
                "--add-modules=jdk.incubator.vector")), "the synthesizer's sound is needed as well, for the market music");
        assertTrue(Launcher.flagsPresent(List.of("-Xmx2g", "--enable-preview", "--enable-native-access=ALL-UNNAMED",
                "--add-modules=jdk.incubator.vector", "--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED")));
        assertTrue(Launcher.flagsPresent(List.of("--enable-native-access=ALL-UNNAMED,javafx.graphics", "--enable-preview",
                "--add-modules=jdk.incubator.vector", "--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED")), "any native access setting counts");
    }

    @Test void restartCommandCarriesPropertiesFlagsClasspathAndArguments() {
        List<String> command = Launcher.relaunchCommand("C:\\java21\\bin\\javaw.exe",
                List.of("-Dfile.encoding=UTF-8", "-Xmx1g", "-Dai-trader.relaunched=true", "--add-modules=x"),
                "C:\\apps\\AiTrader.jar", new String[] {"--smoke-test"});
        assertEquals("C:\\java21\\bin\\javaw.exe", command.get(0));
        assertTrue(command.contains("-Dfile.encoding=UTF-8"), "system properties travel");
        assertFalse(command.contains("-Xmx1g"), "other JVM options of the old JVM do not");
        assertFalse(command.contains("--add-modules=x"));
        assertEquals(1, command.stream().filter(part -> part.equals("-Dai-trader.relaunched=true")).count(), "the marker is set once");
        assertTrue(command.contains("--enable-preview"));
        assertTrue(command.contains("--enable-native-access=ALL-UNNAMED"));
        assertTrue(command.contains("--add-modules=jdk.incubator.vector"));
        assertTrue(command.contains("--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED"));
        int classpath = command.indexOf("-cp");
        assertEquals("C:\\apps\\AiTrader.jar", command.get(classpath + 1));
        assertEquals(Launcher.class.getName(), command.get(classpath + 2));
        assertEquals("--smoke-test", command.get(command.size() - 1));
    }

    @Test void entryPointRestartsOnlyWhenTheFlagsAreMissingAndNoDebuggerHolds() throws Exception {
        List<String> flags = List.of("--enable-preview", "--enable-native-access=ALL-UNNAMED",
                "--add-modules=jdk.incubator.vector", "--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED");
        assertTrue(Launcher.needsRelaunch(List.of("-Dfile.encoding=UTF-8"), false, 21), "an IDE start without the flags");
        assertFalse(Launcher.needsRelaunch(flags, false, 21), "the flags are there");
        assertFalse(Launcher.needsRelaunch(List.of(), true, 21), "already the restart: never a loop");
        assertFalse(Launcher.needsRelaunch(List.of(), false, 17), "another Java cannot run the entry class anyway");
        assertFalse(Launcher.debuggerAttached(List.of("--enable-preview", "-Dx=y")));
        assertTrue(Launcher.debuggerAttached(List.of("-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=5005")));
        assertTrue(Launcher.debuggerAttached(List.of("-Xrunjdwp:transport=dt_socket")));
    }

    @Test void versionParsingAndExecutableLookup() {
        assertEquals(8, JavaRuntimeFinder.majorOf("1.8.0_481"));
        assertEquals(21, JavaRuntimeFinder.majorOf("21.0.5"));
        assertEquals(22, JavaRuntimeFinder.majorOf("22-ea"));
        assertEquals(-1, JavaRuntimeFinder.majorOf("x"));
        assertEquals(21, JavaRuntimeFinder.parse("    java.version = 21.0.1" + System.lineSeparator()));
        assertEquals(17, JavaRuntimeFinder.parse("openjdk version \"17.0.2\" 2022-01-18"));
        assertEquals(-1, JavaRuntimeFinder.parse("nothing"));
        assertNull(JavaRuntimeFinder.executable(new File("does-not-exist")));
        assertEquals(21, Launcher.REQUIRED_JAVA);
    }

    @Test void findsTheJavaThisTestRunsOn() {
        // The test JVM is a Java 21; its own installation must be among the candidates and be accepted.
        File home = new File(System.getProperty("java.home"));
        JavaRuntimeFinder finder = new JavaRuntimeFinder(21, null);
        File executable = JavaRuntimeFinder.executable(home);
        assertNotNull(executable, "java executable under java.home");
        assertEquals(21, finder.majorVersion(executable));
    }
}
