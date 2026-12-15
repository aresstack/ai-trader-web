package demo.ui.fx.header;

/**
 * Minimal registry to update the FX status bar from background tasks.
 */
public final class FxStatusBarRegistry {

    private static volatile FxStatusBar statusBar;

    private FxStatusBarRegistry() {
    }

    public static void register(FxStatusBar bar) {
        statusBar = bar;
    }

    public static FxStatusBar get() {
        return statusBar;
    }
}
