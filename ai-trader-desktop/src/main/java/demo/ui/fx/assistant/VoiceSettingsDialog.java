package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.VoiceGenerators;
import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.stage.Window;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the user chooses the advisors' voices and fetches the speech generators. A choice is kept at once. The
 * speech service is asked off the UI thread, once a second while the dialog is open, so a download is seen
 * moving; nothing is fetched before the user clicks.
 */
public final class VoiceSettingsDialog {
    private VoiceSettingsDialog() {
    }

    public static void show(ChosenVoice voice, Window owner) {
        VoiceSettings settings = voice.settings();
        VoiceGenerators generators = voice.generators();
        Map<String, String> chosen = new LinkedHashMap<>();
        if (settings != null) voice.staff().forEach(advisor -> chosen.put(advisor.id(), settings.chosen(advisor.id())));
        VoiceSettingsPane[] pane = new VoiceSettingsPane[1];
        pane[0] = new VoiceSettingsPane(voice.staff(), chosen, (advisor, picked) -> background("advisor-voice-save", () -> {
            try {
                if (settings != null) settings.choose(advisor, picked);
            } catch (RuntimeException unwritable) {
                Platform.runLater(() -> pane[0].notice("Die Wahl konnte nicht gespeichert werden."));
            }
        }), name -> ask(pane[0], () -> generators.install(name)), name -> ask(pane[0], () -> generators.cancel(name)));
        if (settings != null) {
            pane[0].call(settings.takingTurns(), turns -> background("advisor-call-save", () -> {
                try {
                    settings.setTakingTurns(turns);
                } catch (RuntimeException unwritable) {
                    Platform.runLater(() -> pane[0].notice("Die Wahl konnte nicht gespeichert werden."));
                }
            }));
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Stimmen der Berater");
        dialog.getDialogPane().setContent(pane[0]);
        dialog.getDialogPane().setPrefWidth(560);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        Dialogs.decorate(dialog);
        if (owner != null) dialog.initOwner(owner);
        if (generators != null) {
            boolean[] closed = {false};
            Thread watching = new Thread(() -> {
                while (!closed[0]) {
                    try {
                        List<VoiceGenerators.Generator> offered = generators.list();
                        Platform.runLater(() -> pane[0].show(offered));
                    } catch (RuntimeException unreachable) {
                        String message = unreachable.getMessage() == null ? "Der Sprachdienst antwortet nicht."
                                : unreachable.getMessage();
                        Platform.runLater(() -> pane[0].notice(message));
                    }
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ended) {
                        return;
                    }
                }
            }, "advisor-voices-watch");
            watching.setDaemon(true);
            dialog.setOnHidden(event -> {
                closed[0] = true;
                watching.interrupt();
            });
            watching.start();
        }
        dialog.show();
    }

    private static void ask(VoiceSettingsPane pane, java.util.function.Supplier<String> call) {
        background("advisor-voice-fetch", () -> {
            try {
                call.get();
            } catch (RuntimeException failed) {
                String message = failed.getMessage() == null ? "Der Sprachdienst antwortet nicht." : failed.getMessage();
                Platform.runLater(() -> pane.notice(message));
            }
        });
    }

    private static void background(String name, Runnable work) {
        Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        thread.start();
    }
}
