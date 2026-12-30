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
        // A run that follows another one, after "Neu starten", waits until that one has ended.
        demo.ui.fx.setup.Restart.begin(args);
        // A state put ready for bringing back takes its place now, before anything has read the data or the settings.
        boolean demoMode = DemoMode.requested(java.util.List.of(args));
        if (demoMode) DemoMode.activate();
        // Before the first file of the program lies there: a folder without anything of the user's is a new installation.
        if (!demoMode) demo.ui.fx.setup.FirstStart.look(AiTraderApplication.dataDirectory());
        DiagnosticLog.install(AiTraderApplication.dataDirectory());
        demo.ui.fx.setup.BackupDesk.open(AiTraderApplication.dataDirectory(), demoMode);
        // JavaFX takes the size everything is drawn with only now, before its toolkit starts.
        demo.ui.fx.theme.ProgramSize.begin(demo.ui.fx.window.NativeWindows::mainScreenScale);
        // Only a real start of the program offers the desk's tools over MCP; the smoke test must end by itself.
        if (!java.util.Arrays.asList(args).contains("--smoke-test")) {
            System.setProperty(demo.ui.fx.assistant.DeskServer.AUTOSTART, "true");
        }
        Application.launch(AiTraderApplication.class, args);
    }
}
