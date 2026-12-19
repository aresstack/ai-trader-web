package com.aresstack.aitrader.adapter.comdirect.informer;

import org.graalvm.polyglot.Value;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Feasibility proof: the stock project's own unit tests for the collector scripts run unchanged
 * inside GraalPy on this JVM. If this test fails, the Python integration is not viable here.
 *
 * <p>The comparison tests are left out on purpose: they spawn the script through
 * {@code subprocess} with {@code sys.executable}, which an embedded interpreter does not have.
 * The comparison logic itself is covered through the bridge in {@link InformerBridgeTest}.
 */
class GraalPyCompatibilityTest {
    @Test void stockCollectorTestsPassInsideGraalPy(@TempDir Path directory) throws Exception {
        Path tests = Path.of("src/test/resources/informer/python").toAbsolutePath();
        assertTrue(Files.isDirectory(tests.resolve("tests")), "copied stock tests present");
        try (PythonRuntime python = PythonRuntime.start(directory.resolve("python"), List.of(tests))) {
            Value version = python.eval("version", "import sys\nsys.version");
            assertTrue(version.asString().contains("GraalVM") || version.asString().contains("Graal"),
                    "runs on GraalPy, was: " + version.asString());
            Value result = python.eval("stock-tests", """
                    import io, sys, unittest
                    sys.path.insert(0, r'%s')
                    loader = unittest.TestLoader()
                    suite = loader.discover(start_dir=r'%s', pattern='test_collect_*.py', top_level_dir=r'%s')  # like: python -m unittest discover -s tests
                    stream = io.StringIO()
                    outcome = unittest.TextTestRunner(stream=stream, verbosity=2).run(suite)
                    (outcome.testsRun, len(outcome.failures), len(outcome.errors), stream.getvalue())
                    """.formatted(tests, tests.resolve("tests"), tests.resolve("tests")));
            int run = result.getArrayElement(0).asInt();
            int failures = result.getArrayElement(1).asInt();
            int errors = result.getArrayElement(2).asInt();
            String report = result.getArrayElement(3).asString();
            assertTrue(run >= 28, "the collector suite ran: " + run + " tests\n" + report);
            assertEquals(0, failures, report);
            assertEquals(0, errors, report);
        }
    }
}
