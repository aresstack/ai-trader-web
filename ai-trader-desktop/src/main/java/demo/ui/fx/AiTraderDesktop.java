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
        Application.launch(AiTraderApplication.class, args);
    }
}
