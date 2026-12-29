package demo.ui.fx.present;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.prefs.Preferences;

/**
 * What an advisor may do in the user's windows without asking. Showing something is free: drawing into a
 * chart, highlighting, showing and hiding indicators, and removing what the advisor itself put there. Taking
 * away what the user made is a step above that, and how it is handled is the user's choice.
 */
public final class AdvisorRights {
    /** How a step that removes something of the user's is handled. */
    public enum Level {
        NEVER("Nie"),
        ASK("Nach Rückfrage"),
        ALWAYS("Immer");

        private final String label;

        Level(String label) {
            this.label = label;
        }

        @Override public String toString() {
            return label;
        }
    }

    private static final String ERASE_DRAWINGS = "advisor.eraseUserDrawings";
    /** How long a question waits for the user before it counts as a no. */
    private static final int ANSWER_SECONDS = 90;
    private static volatile Predicate<String> asker = AdvisorRights::askInDialog;

    private AdvisorRights() {
    }

    private static Preferences store() {
        return Preferences.userNodeForPackage(AdvisorRights.class);
    }

    /** Whether an advisor may delete drawings the user made. Its own drawings it may always delete. */
    public static Level eraseUserDrawings() {
        try {
            return Level.valueOf(store().get(ERASE_DRAWINGS, Level.ASK.name()));
        } catch (RuntimeException unreadable) {
            return Level.ASK;
        }
    }

    public static void setEraseUserDrawings(Level level) {
        try {
            store().put(ERASE_DRAWINGS, (level == null ? Level.ASK : level).name());
        } catch (RuntimeException e) {
            // The choice then holds only where it can be stored; the default is the careful one.
        }
    }

    /**
     * Whether a step of that level goes ahead; asks the user where the level says so. Called off the JavaFX
     * thread, because the answer may take a while.
     */
    public static boolean allowed(Level level, String question) {
        return switch (level) {
            case NEVER -> false;
            case ALWAYS -> true;
            case ASK -> asker.test(question);
        };
    }

    /** Replaces the dialog, for tests; {@code null} brings it back. */
    public static void setAsker(Predicate<String> value) {
        asker = value == null ? AdvisorRights::askInDialog : value;
    }

    private static boolean askInDialog(String question) {
        CompletableFuture<Boolean> answer = new CompletableFuture<>();
        Alert[] shown = new Alert[1];
        Platform.runLater(() -> {
            ButtonType yes = new ButtonType("Löschen", ButtonBar.ButtonData.YES);
            ButtonType no = new ButtonType("Behalten", ButtonBar.ButtonData.CANCEL_CLOSE);
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION, question, yes, no);
            alert.setTitle("Rückfrage des Beraters");
            alert.setHeaderText(null);
            Window.getWindows().stream().filter(Window::isFocused).findFirst()
                    .or(() -> Window.getWindows().stream().filter(Window::isShowing).findFirst()).ifPresent(alert::initOwner);
            shown[0] = alert;
            answer.complete(alert.showAndWait().filter(yes::equals).isPresent());
        });
        try {
            return answer.get(ANSWER_SECONDS, TimeUnit.SECONDS);
        } catch (Exception unanswered) {
            // Nobody answered: the question goes away and nothing is deleted.
            Platform.runLater(() -> {
                if (shown[0] != null) shown[0].close();
            });
            return false;
        }
    }
}
