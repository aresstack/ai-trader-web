package demo.ui.fx;

import demo.domain.BusinessException;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.stage.Stage;

import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.ExecutionException;

/**
 * Central UI error handling for JavaFX (equivalent to {@code demo.ui.swing.ErrorHandler}).
 */
public final class FxErrorHandler {

    private final Stage owner;

    public FxErrorHandler(Stage owner) {
        this.owner = owner;
    }

    public void handle(Throwable t) {
        Throwable root = unwrap(t);
        if (root instanceof BusinessException) {
            showInfo("Hinweis", root.getMessage());
            return;
        }
        showError("Unerwarteter Fehler", root);
    }

    private void showInfo(String title, String msg) {
        show(AlertType.INFORMATION, title, msg);
    }

    private void showError(String title, Throwable t) {
        reportDiagnostic(t);
        if (t instanceof ClassNotFoundException || t instanceof LinkageError) {
            show(AlertType.ERROR, title, "Ein Anwendungsmodul konnte nicht geladen werden ("
                    + t.getClass().getSimpleName()
                    + "). Bitte AiTrader beenden und mit Gradle neu starten. "
                    + "Technische Diagnose siehe Run-Konsole.");
            return;
        }
        String msg = t.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            msg = t.getClass().getSimpleName();
        }
        show(AlertType.ERROR, title, msg);
    }

    private void reportDiagnostic(Throwable failure) {
        // Report exception types and stack locations without exposing broker response values.
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            System.err.println("AITRADER_UI_ERROR: " + cause.getClass().getName());
            for (StackTraceElement frame : cause.getStackTrace()) {
                System.err.println("    at " + frame);
            }
            if (cause.getCause() == cause) break;
        }
    }

    private void show(AlertType type, String title, String msg) {
        Runnable r = () -> {
            Alert alert = new Alert(type);
            alert.initOwner(owner);
            alert.setTitle(title);
            alert.setHeaderText(null);
            demo.ui.fx.ui.Dialogs.decorate(alert);
            alert.setContentText(msg);
            alert.showAndWait();
        };

        // In the middle of a layout or an animation no dialog can open; it comes right after it, with the real cause.
        if (Platform.isFxApplicationThread() && Platform.canStartNestedEventLoop()) {
            r.run();
        } else {
            Platform.runLater(r);
        }
    }

    private static Throwable unwrap(Throwable t) {
        Throwable cur = t;
        while (cur != null) {
            if (cur instanceof InvocationTargetException) {
                Throwable next = ((InvocationTargetException) cur).getTargetException();
                if (next == null || next == cur) {
                    return cur;
                }
                cur = next;
                continue;
            }
            if (cur instanceof ExecutionException) {
                Throwable next = ((ExecutionException) cur).getCause();
                if (next == null || next == cur) {
                    return cur;
                }
                cur = next;
                continue;
            }
            Throwable next = cur.getCause();
            if (next == null || next == cur) {
                return cur;
            }
            cur = next;
        }
        return t;
    }
}
