package demo.ui.fx;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import demo.domain.BusinessException;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.stage.Stage;

import java.lang.reflect.InvocationTargetException;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * What becomes of an error nobody has caught. It goes to the log with the place it came from, and the user learns of it
 * in a quiet notice that leads to a report, once for each kind: an error in something that is painted all the time comes
 * back many times a second.
 */
public final class FxErrorHandler {
    private static final Logger LOG = Logger.getLogger(FxErrorHandler.class.getName());
    /** Their messages speak of the program alone. Those of others may repeat what a broker has answered and stay out of the log. */
    private static final List<Class<? extends Throwable>> SPEAKING = List.of(NullPointerException.class, IndexOutOfBoundsException.class,
            ClassCastException.class, ArithmeticException.class, ConcurrentModificationException.class, ClassNotFoundException.class,
            LinkageError.class, VirtualMachineError.class);

    private final Stage owner;
    private final Notifications notices;
    private final Map<String, Integer> seen = new ConcurrentHashMap<>();
    private volatile Runnable report;

    /** @param notices where the program tells the user something; null as long as there is no such place */
    public FxErrorHandler(Stage owner, Notifications notices) {
        this.owner = owner;
        this.notices = notices;
    }

    /** What the notice offers, called on the JavaFX thread. */
    public void reportWith(Runnable open) {
        report = open;
    }

    /** On any thread. */
    public void handle(Throwable t) {
        Throwable root = unwrap(t);
        if (root instanceof BusinessException) {
            show(AlertType.INFORMATION, "Hinweis", root.getMessage());
            return;
        }
        String kind = root.getClass().getName() + place(root);
        int times = seen.merge(kind, 1, Integer::sum);
        if (times == 1) {
            LOG.severe("Unerwarteter Fehler" + trace(t));
            tell(root);
        } else if (Integer.bitCount(times) == 1) {
            LOG.severe("Derselbe Fehler zum " + times + ". Mal: " + kind);
        }
    }

    /** @param log the file the reason is written in; null when it could not be written */
    void couldNotStart(java.nio.file.Path log) {
        show(AlertType.ERROR, "AiTrader konnte nicht starten", "Bitte öffne das Programm noch einmal."
                + (log == null ? "" : " Kommt diese Meldung wieder, steht der Grund in der Datei\n" + log));
    }

    private void tell(Throwable failure) {
        String title = "Etwas hat nicht geklappt";
        String help = failure instanceof LinkageError || failure instanceof ClassNotFoundException ? "Ein Teil des Programms fehlt. Beende AiTrader und starte es neu."
                : failure instanceof OutOfMemoryError ? "Der Speicher ist voll. Beende AiTrader und starte es neu."
                : "Wenn etwas fehlt oder stehen bleibt, starte AiTrader neu.";
        if (notices == null) {
            show(AlertType.ERROR, title, help);
            return;
        }
        Runnable open = report;
        Notice notice = new Notice("unexpected-error", Notice.Kind.PROBLEM, title,
                open == null ? help : help + " Mit einem Bericht lässt sich die Ursache suchen.", Instant.now());
        notices.tell(open == null ? notice : notice.offering(Notice.Action.of("Bericht", open)));
    }

    /** The first step in the program itself, or the first one there is. */
    private static String place(Throwable failure) {
        StackTraceElement[] steps = failure.getStackTrace();
        return Stream.of(steps).filter(step -> step.getClassName().startsWith("demo.") || step.getClassName().startsWith("com.aresstack.")).findFirst()
                .or(() -> Stream.of(steps).findFirst()).map(step -> " at " + step).orElse("");
    }

    /** Types and places of the whole chain, as Java writes them. */
    private static String trace(Throwable failure) {
        StringBuilder text = new StringBuilder();
        int depth = 0;
        for (Throwable cause = failure; cause != null && depth++ < 20; cause = cause.getCause()) {
            text.append(System.lineSeparator()).append(depth == 1 ? "" : "Caused by: ").append(cause.getClass().getName());
            Throwable named = cause;
            boolean speaking = SPEAKING.stream().anyMatch(kind -> kind.isInstance(named))
                    || cause.getMessage() != null && cause.getMessage().startsWith("Not on FX application thread");
            if (speaking && cause.getMessage() != null) text.append(": ").append(cause.getMessage());
            for (StackTraceElement step : cause.getStackTrace()) text.append(System.lineSeparator()).append("\tat ").append(step);
        }
        return text.toString();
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
