package demo.ui.fx.setup;

import com.aresstack.aitrader.application.notify.Notice;
import demo.ui.fx.notify.NoticeCenter;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.time.Clock;
import java.util.Optional;

/**
 * What somebody finds who starts the program although it is running: the window they have already, and a card that
 * says why there is no second one. After an update they wanted the new version, and the card starts the program again.
 */
public final class SecondStart {
    private SecondStart() {
    }

    /** Has the window of this run come up whenever the program is started again on the same data. */
    public static void watch(Stage stage, Optional<NoticeCenter> notices, Clock clock) {
        RunningCopy.current().ifPresent(copy -> copy.shows(() -> {
            bringUp(stage);
            notices.ifPresent(center -> center.mention(new Notice("second-start", Notice.Kind.INFO, "AiTrader läuft schon",
                    "Zwei zugleich würden sich gegenseitig die Daten überschreiben.", clock.instant())
                    .offering(Notice.Action.of("Neu starten", Restart::again)), false));
        }, Platform::runLater));
    }

    static void bringUp(Stage stage) {
        if (!stage.isShowing()) stage.show();
        stage.setIconified(false);
        // Windows keeps a program from pushing itself in front of the one in use; being on top for a moment it does allow.
        boolean top = stage.isAlwaysOnTop();
        stage.setAlwaysOnTop(true);
        stage.toFront();
        stage.setAlwaysOnTop(top);
        stage.requestFocus();
    }
}
