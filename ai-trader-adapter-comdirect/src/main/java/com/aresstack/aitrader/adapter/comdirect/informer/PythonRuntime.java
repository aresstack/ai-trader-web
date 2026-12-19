package com.aresstack.aitrader.adapter.comdirect.informer;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.PolyglotAccess;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.io.IOAccess;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * GraalPy embedded in the JVM. The Python sources taken over from the stock project live on the
 * classpath; they are unpacked once into a working directory so Python's import system can see
 * them as the {@code scripts} package exactly as in the original repository. No CPython needs to
 * be installed.
 */
public final class PythonRuntime implements AutoCloseable {
    /** Resource folder with the Python files and the file list that drives unpacking. */
    public static final String RESOURCE_ROOT = "informer/python/";
    private static final String INDEX = RESOURCE_ROOT + "files.txt";

    private final Context context;
    private final Path home;

    private PythonRuntime(Context context, Path home) {
        this.context = context;
        this.home = home;
    }

    /**
     * Unpack the Python sources listed in {@code files.txt} into {@code home} and start a context
     * whose module path points there; extra directories (e.g. test sources) are appended.
     */
    public static PythonRuntime start(Path home, List<Path> extraPaths) throws IOException {
        unpack(home);
        StringBuilder pythonPath = new StringBuilder(home.toAbsolutePath().toString());
        for (Path extra : extraPaths) pythonPath.append(java.io.File.pathSeparator).append(extra.toAbsolutePath());
        Context context = Context.newBuilder("python")
                .allowHostAccess(HostAccess.ALL)
                .allowHostClassLookup(className -> false)
                .allowIO(IOAccess.ALL)
                .allowCreateThread(true)
                .allowNativeAccess(false)
                .allowPolyglotAccess(PolyglotAccess.NONE)
                .option("python.PythonPath", pythonPath.toString())
                .option("python.ForceImportSite", "false")
                .option("engine.WarnInterpreterOnly", "false")
                .build();
        return new PythonRuntime(context, home);
    }

    public static PythonRuntime start(Path home) throws IOException {
        return start(home, List.of());
    }

    public Path home() {
        return home;
    }

    /** Evaluate Python source text and return its value. */
    public synchronized Value eval(String name, String source) {
        return context.eval(Source.newBuilder("python", source, name).buildLiteral());
    }

    /** Import a module and return it, so Java can call its functions. */
    public synchronized Value module(String name) {
        return context.eval("python", "import " + name + "\n" + name);
    }

    /** Hand a Java object to Python under a global name. */
    public synchronized void bind(String name, Object value) {
        context.getBindings("python").putMember(name, value);
    }

    @Override public synchronized void close() {
        context.close(true);
    }

    static void unpack(Path home) throws IOException {
        Files.createDirectories(home);
        for (String relative : readIndex()) {
            Path target = home.resolve(relative);
            Files.createDirectories(target.getParent());
            try (InputStream in = resource(RESOURCE_ROOT + relative)) {
                Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        // Package markers keep the original relative imports working on every interpreter.
        Path marker = home.resolve("scripts").resolve("__init__.py");
        if (!Files.exists(marker)) Files.writeString(marker, "");
    }

    private static List<String> readIndex() throws IOException {
        try (InputStream in = resource(INDEX)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
        }
    }

    private static InputStream resource(String name) throws IOException {
        InputStream in = PythonRuntime.class.getClassLoader().getResourceAsStream(name);
        if (in == null) throw new IOException("Missing Python resource " + name);
        return in;
    }
}
