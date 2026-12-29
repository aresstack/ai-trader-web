package com.aresstack.aitrader.launcher;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.swing.JOptionPane;

/**
 * Entry point of the executable AiTrader jar ({@code Main-Class} in the manifest).
 *
 * <p>The application is compiled for Java 21 with the preview features of that release (the
 * Foreign Function & Memory API of the native Windows window integration). This class and
 * {@link JavaRuntimeFinder} are compiled for Java 8 and depend on nothing in the application:
 * a class file carries its own version and a JVM only checks the classes it loads. Started with
 * Java 21 that already carries the flags, the launcher starts the application in this JVM.
 * Started with another Java, or with Java 21 without the flags, it finds a Java 21 on this
 * computer (exactly 21: preview class files run on no other release) and starts the same jar
 * with the same arguments and {@code --enable-preview --enable-native-access=ALL-UNNAMED}. So
 * the jar works with a plain {@code java -jar} or a double-click whatever Java the computer
 * uses for jars. Taken over from the launcher of Space Harvester (aresstack).</p>
 *
 * <p>The Java 21 to use can be named with the system property {@code ai-trader.java} or the
 * environment variable {@code AI_TRADER_JAVA} (its folder or its {@code java} executable).</p>
 */
public final class Launcher {
    /** The Java feature release the application is compiled for; preview classes need exactly it. */
    static final int REQUIRED_JAVA = 21;
    /** The application's entry class, loaded by name once the right JVM runs. */
    static final String MAIN = "demo.ui.fx.AiTraderDesktop";
    static final String RELAUNCHED_PROPERTY = "ai-trader.relaunched";
    /**
     * JVM options the application needs: preview features and native access for the FFM calls, and the vector
     * module for the speech recognition on the processor (the speech library inside the application).
     */
    static final List<String> JVM_FLAGS = Arrays.asList("--enable-preview", "--enable-native-access=ALL-UNNAMED",
            "--add-modules=jdk.incubator.vector", "--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED");

    private Launcher() {
    }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Throwable t) {
            t.printStackTrace();
            fail(t.toString(), true);
        }
    }

    private static void run(String[] args) throws Throwable {
        int java = JavaRuntimeFinder.majorOf(System.getProperty("java.specification.version"));
        boolean relaunched = Boolean.getBoolean(RELAUNCHED_PROPERTY);
        if (java != REQUIRED_JAVA) {
            if (relaunched) {
                throw new IllegalStateException("Das für den Neustart gefundene Java ist Java " + java + ", nicht Java " + REQUIRED_JAVA);
            }
            File memory = new File(new File(System.getProperty("user.home"), ".ai-trader"), "launcher.properties");
            File found = new JavaRuntimeFinder(REQUIRED_JAVA, memory).find();
            if (found == null) {
                fail("AiTrader braucht Java " + REQUIRED_JAVA + ", gestartet wurde es mit Java " + java + ",\n"
                        + "und auf diesem Rechner wurde kein Java " + REQUIRED_JAVA + " gefunden.\n\n"
                        + "Gesucht wurde in JAVA_HOME, im PATH und in den üblichen Installationsordnern.\n"
                        + "Ein Java " + REQUIRED_JAVA + " an anderer Stelle nennt die Umgebungsvariable AI_TRADER_JAVA\n"
                        + "(oder -Dai-trader.java=...).", false);
            }
            // Errors of the second JVM are reported by that JVM; only its exit code is passed on.
            System.exit(relaunch(sameKind(found), args));
        }
        if (!relaunched && !flagsPresent()) {
            String own = ownCommand();
            if (own != null) {
                System.exit(relaunch(own, args));
            }
            // Without a way to restart, the application still runs; only the native window integration stays off.
            System.err.println("AiTrader: JVM-Optionen " + JVM_FLAGS + " fehlen und ein Neustart ist nicht möglich.");
        }
        Class<?> mainClass = Class.forName(MAIN, true, Launcher.class.getClassLoader());
        Method main = mainClass.getMethod("main", String[].class);
        try {
            main.invoke(null, (Object) args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    /**
     * For the application's own entry point, started directly by an IDE run configuration or a
     * plain {@code java -cp}: when this Java 21 runs without the flags, the same JVM is started
     * again with them, this one waits, and the child's exit code comes back. {@code -1} means
     * "nothing to do, carry on in this JVM": the flags are there, this is already the restart, or
     * a debugger is attached (a restart would leave the debugger behind; the native window
     * integration then stays off and a line on stderr says why).
     */
    public static int relaunchIfFlagsMissing(String[] args) throws Exception {
        List<String> inputArguments = ManagementFactory.getRuntimeMXBean().getInputArguments();
        int java = JavaRuntimeFinder.majorOf(System.getProperty("java.specification.version"));
        if (!needsRelaunch(inputArguments, Boolean.getBoolean(RELAUNCHED_PROPERTY), java)) {
            return -1;
        }
        String own = ownCommand();
        if (debuggerAttached(inputArguments) || own == null) {
            System.err.println("AiTrader: JVM-Optionen " + JVM_FLAGS + " fehlen; die native Fensterverwaltung bleibt aus. "
                    + "Startkonfiguration: VM-Optionen " + String.join(" ", JVM_FLAGS) + " (siehe .run/AiTrader.run.xml).");
            return -1;
        }
        System.err.println("AiTrader: Neustart mit " + String.join(" ", JVM_FLAGS));
        return relaunch(own, args);
    }

    /** The flags are missing on a Java 21 that is not already the restart. */
    static boolean needsRelaunch(List<String> inputArguments, boolean relaunched, int java) {
        return !relaunched && java == REQUIRED_JAVA && !flagsPresent(inputArguments);
    }

    /** A JDWP agent means an IDE debugger holds this JVM; it must not be swapped for another. */
    static boolean debuggerAttached(List<String> inputArguments) {
        for (String argument : inputArguments) {
            if (argument.startsWith("-agentlib:jdwp") || argument.startsWith("-Xrunjdwp") || argument.contains("jdwp=")) {
                return true;
            }
        }
        return false;
    }

    /** Whether this JVM already runs with every option the application needs. */
    static boolean flagsPresent() {
        return flagsPresent(ManagementFactory.getRuntimeMXBean().getInputArguments());
    }

    static boolean flagsPresent(List<String> inputArguments) {
        for (String flag : JVM_FLAGS) {
            boolean present = false;
            for (String argument : inputArguments) {
                if (argument.equals(flag) || (flag.startsWith("--enable-native-access") && argument.startsWith("--enable-native-access"))) {
                    present = true;
                    break;
                }
            }
            if (!present) return false;
        }
        return true;
    }

    /** The command line for a restart: this jar, the same system properties and arguments, plus the flags. */
    static List<String> relaunchCommand(String executable, List<String> inputArguments, String classPath, String[] args) {
        List<String> command = new ArrayList<String>();
        command.add(executable);
        for (String jvmArg : inputArguments) {
            // Another Java may not know this one's options; system properties it always takes.
            if (jvmArg.startsWith("-D") && !jvmArg.startsWith("-D" + RELAUNCHED_PROPERTY + "=")) {
                command.add(jvmArg);
            }
        }
        command.addAll(JVM_FLAGS);
        command.add("-D" + RELAUNCHED_PROPERTY + "=true");
        command.add("-cp");
        command.add(classPath);
        command.add(Launcher.class.getName());
        command.addAll(Arrays.asList(args));
        return command;
    }

    /**
     * Reports a fatal error and exits. A jar started by double-click runs on {@code javaw} without a
     * console, so the message goes into a dialog as well.
     */
    private static void fail(String message, boolean alreadyPrinted) {
        if (!alreadyPrinted) {
            System.err.println(message);
        }
        if (windowless() && !GraphicsEnvironment.isHeadless()) {
            try {
                JOptionPane.showMessageDialog(null, message, "AiTrader", JOptionPane.ERROR_MESSAGE);
            } catch (Throwable ignored) {
                // No screen: the message on stderr has to do.
            }
        }
        System.exit(1);
    }

    /** Starts another Java with this jar and the same arguments and waits for it to end. */
    private static int relaunch(String executable, String[] args) throws Exception {
        List<String> command = relaunchCommand(executable, ManagementFactory.getRuntimeMXBean().getInputArguments(),
                System.getProperty("java.class.path"), args);
        final Process child = new ProcessBuilder(command).inheritIO().start();
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                child.destroy();
            }
        }, "ai-trader-launcher-cleanup"));
        return child.waitFor();
    }

    /** For a found Java: javaw.exe when this JVM runs without a console, so none opens. */
    private static String sameKind(File java) {
        if (windowless()) {
            File javaw = new File(java.getParentFile(), "javaw.exe");
            if (javaw.isFile()) {
                return javaw.getPath();
            }
        }
        return java.getPath();
    }

    /** Whether this JVM was started without a console, as a double-click on a jar does. */
    private static boolean windowless() {
        String command = ownCommand();
        if (command != null) {
            return command.toLowerCase(Locale.ROOT).matches(".*javaw(\\.exe)?");
        }
        // Java 8 cannot tell what started it: on Windows a missing console is the sign.
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") && System.console() == null;
    }

    /** The executable of this JVM; {@code null} on Java 8, which has no ProcessHandle. */
    private static String ownCommand() {
        try {
            Class<?> handleClass = Class.forName("java.lang.ProcessHandle");
            Object info = handleClass.getMethod("info").invoke(handleClass.getMethod("current").invoke(null));
            Object command = Class.forName("java.lang.ProcessHandle$Info").getMethod("command").invoke(info);
            Object path = command.getClass().getMethod("orElse", Object.class).invoke(command, (Object) null);
            return path == null ? null : path.toString();
        } catch (Throwable notAvailable) {
            return null;
        }
    }
}
