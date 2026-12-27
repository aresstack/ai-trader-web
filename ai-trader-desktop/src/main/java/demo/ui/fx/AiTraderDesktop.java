package demo.ui.fx;

import com.aresstack.aitrader.launcher.Launcher;
import javafx.application.Application;

public final class AiTraderDesktop {
    private AiTraderDesktop() {
    }

    public static void main(String[] args) throws Exception {
        // Started without the JVM flags of the native window integration (an IDE run configuration,
        // a plain java -cp): the launcher starts this Java again with them and this JVM waits.
        int exit = Launcher.relaunchIfFlagsMissing(args);
        if (exit >= 0) {
            System.exit(exit);
        }
        // Only a real start of the program offers the desk's tools over MCP; the smoke test must end by itself.
        if (!java.util.Arrays.asList(args).contains("--smoke-test")) {
            System.setProperty(demo.ui.fx.assistant.DeskServer.AUTOSTART, "true");
        }
        Application.launch(AiTraderApplication.class, args);
    }
}
