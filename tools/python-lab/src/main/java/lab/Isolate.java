package lab;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.SandboxPolicy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** GraalPy as a polyglot isolate: sandbox policy, memory and time limits, speed of pure Python. */
public final class Isolate {
    private static final String WORK = """
            import time, math, random
            random.seed(1)
            xs = [100.0]
            for _ in range(250000): xs.append(xs[-1] * (1 + random.gauss(0, 0.01)))
            times = []
            for r in range(4):
                t = time.time(); s = 0.0; out = []
                for i, x in enumerate(xs):
                    s += x
                    if i >= 20: s -= xs[i - 20]
                    out.append(s / 20)
                times.append(round(time.time() - t, 2))
            print('pure Python, moving average over 250k values, 4 rounds in s:', times)
            """;

    public static void main(String[] args) {
        for (String policy : new String[]{"ISOLATED", "UNTRUSTED"}) {
            long start = System.nanoTime();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (Context context = Context.newBuilder("python").out(out).err(out).allowExperimentalOptions(true)
                    .sandbox(SandboxPolicy.valueOf(policy))
                    .option("sandbox.MaxHeapMemory", "512MB").option("sandbox.MaxCPUTime", "20s").option("engine.MaxIsolateMemory", "768MB")
                    .option("sandbox.MaxASTDepth", "2000").option("sandbox.MaxStackFrames", "500").option("sandbox.MaxThreads", "1")
                    .option("sandbox.MaxOutputStreamSize", "1MB").option("sandbox.MaxErrorStreamSize", "1MB").build()) {
                context.eval("python", "import sys, statistics, json; print(sys.version)");
                Packages.seconds(policy + " ready", start);
                context.eval("python", WORK);
                for (String probe : new String[]{"open('C:/Windows/win.ini').read()", "import socket; socket.create_connection(('example.com', 80), 3)",
                        "import subprocess; subprocess.run(['whoami'])", "x = [list(range(1000)) for _ in range(10**6)]"}) {
                    try {
                        context.eval("python", probe);
                        System.out.println("PROBE " + probe + " -> went through");
                    } catch (PolyglotException refused) {
                        System.out.println("PROBE " + probe + " -> " + String.valueOf(refused.getMessage()).lines().findFirst().orElse("")
                                + (refused.isResourceExhausted() ? " [limit]" : ""));
                        if (refused.isCancelled()) break;
                    }
                }
                System.out.println("RESULT isolate " + policy + " OK");
            } catch (RuntimeException | Error failure) {
                System.out.println("RESULT isolate " + policy + " FAILED: " + failure);
            }
            System.out.print(out.toString(StandardCharsets.UTF_8));
        }
    }
}
