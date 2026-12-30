package demo.ui.fx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Rotating diagnostic log in the data directory. The connection loggers (TBMX session and
 * desktop connection state) are verbose there, everything else stays at INFO, so a dropped
 * session can be traced after the fact without reading the console.
 */
public final class DiagnosticLog {
    private static final String[] VERBOSE = {
            "com.aresstack.aitrader.adapter.tbmx.connection",
            "com.aresstack.aitrader.adapter.comdirect.session",
            "demo.ui.fx.connection"
    };

    /** The folder written to; naming it again changes nothing. */
    private static Path installed;

    private DiagnosticLog() {
    }

    /** @return the log file, or null when the directory is not writable */
    public static synchronized Path install(Path home) {
        try {
            Path directory = home.resolve("logs");
            if (directory.equals(installed)) return directory.resolve("aitrader-0.log");
            Files.createDirectories(directory);
            System.setProperty("java.util.logging.SimpleFormatter.format", "%1$tF %1$tT.%1$tL %4$-7s %3$s: %5$s%6$s%n");
            Handler file = new FileHandler(directory.resolve("aitrader-%g.log").toString(), 2_000_000, 3, true);
            file.setFormatter(new SimpleFormatter());
            file.setLevel(Level.ALL);
            file.setEncoding("UTF-8");
            Logger root = LogManager.getLogManager().getLogger("");
            root.addHandler(file);
            for (String name : VERBOSE) Logger.getLogger(name).setLevel(Level.FINE);
            installed = directory;
            Logger.getLogger(DiagnosticLog.class.getName()).info("Diagnostic log started");
            return directory.resolve("aitrader-0.log");
        } catch (IOException | RuntimeException failure) {
            System.getLogger(DiagnosticLog.class.getName()).log(System.Logger.Level.WARNING,
                    "Diagnostic log unavailable: " + failure.getMessage());
            return null;
        }
    }
}
