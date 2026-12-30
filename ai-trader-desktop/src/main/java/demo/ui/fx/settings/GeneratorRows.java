package demo.ui.fx.settings;

import com.aresstack.aitrader.application.advisors.VoiceGenerators;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.Generator;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.State;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.Step;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The speech generators that can be added: what fetching one brings onto the computer, how far it is, and the button
 * that fetches it or stops it. While the page is open they are asked once a second, so a download is seen moving;
 * nothing is fetched before the user says so.
 */
final class GeneratorRows {
    private static final Duration AGAIN = Duration.seconds(1);

    private final VoiceGenerators generators;
    private final Executor worker;
    private final BooleanSupplier inFront;
    private final Consumer<List<Generator>> told;
    private final VBox list = new VBox(10);
    private final Map<String, Row> rows = new LinkedHashMap<>();
    private final Label notice = new Label();
    private final PauseTransition pause = new PauseTransition(AGAIN);
    /** Why the last thing asked for did not happen; it stays until something else is asked for. */
    private String refused = "";
    private boolean watching;
    private boolean closed;

    /**
     * @param inFront whether the page is the one in front; nobody is asked while it is not
     * @param told    hears on the UI thread what there is, each time it was asked for
     */
    GeneratorRows(VoiceGenerators generators, Executor worker, BooleanSupplier inFront, Consumer<List<Generator>> told) {
        this.generators = generators;
        this.worker = worker;
        this.inFront = inFront;
        this.told = told;
        list.managedProperty().bind(Bindings.isNotEmpty(list.getChildren()));
        notice.setId("generator-notice");
        notice.setWrapText(true);
        notice.managedProperty().bind(notice.textProperty().isNotEmpty());
        notice.visibleProperty().bind(notice.managedProperty());
        pause.setOnFinished(event -> ask());
    }

    void addTo(SettingsSection card) {
        card.wide(list).wide(notice);
    }

    void watch() {
        if (watching || closed) return;
        watching = true;
        ask();
    }

    void close() {
        closed = true;
        pause.stop();
    }

    private void ask() {
        if (closed || !inFront.getAsBoolean()) {
            // It goes on when the page comes back.
            watching = false;
            return;
        }
        worker.execute(() -> {
            try {
                List<Generator> offered = generators.list();
                Platform.runLater(() -> {
                    show(offered);
                    pause.playFromStart();
                });
            } catch (RuntimeException unreachable) {
                Platform.runLater(() -> {
                    notice.setText(said(unreachable));
                    pause.playFromStart();
                });
            }
        });
    }

    private void show(List<Generator> offered) {
        if (closed) return;
        notice.setText(refused);
        List<String> names = offered.stream().map(Generator::name).toList();
        if (!rows.keySet().equals(new LinkedHashSet<>(names))) {
            rows.clear();
            offered.forEach(generator -> rows.put(generator.name(), new Row(generator)));
            list.getChildren().setAll(rows.values());
        }
        offered.forEach(generator -> rows.get(generator.name()).show(generator));
        told.accept(offered);
    }

    /** One generator. It stays the same node while its numbers move, so that a click on its button is never lost. */
    private final class Row extends HBox {
        private final Label state = new Label();
        private final ProgressBar bar = new ProgressBar();
        private final Button button = new Button();
        private State last;

        Row(Generator generator) {
            super(10);
            String name = generator.name();
            setId("voice-generator-" + name);
            setAlignment(Pos.CENTER_LEFT);
            Label title = new Label(generator.title());
            title.getStyleClass().add("access-name");
            if (!generator.licence().isBlank()) title.setTooltip(new Tooltip("Lizenz: " + generator.licence()));
            Label cost = new Label("Download " + generator.download() + " · Grafikspeicher " + generator.graphicsMemory());
            cost.getStyleClass().add("access-about");
            state.setId("voice-state-" + name);
            for (Label text : List.of(cost, state)) {
                text.setWrapText(true);
                text.setMinHeight(Region.USE_PREF_SIZE);
            }
            bar.setId("voice-progress-" + name);
            bar.setMaxWidth(Double.MAX_VALUE);
            bar.managedProperty().bind(bar.visibleProperty());
            button.setId("voice-fetch-" + name);
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.managedProperty().bind(button.visibleProperty());
            VBox text = new VBox(2, title, cost, state, bar);
            text.setMinWidth(0);
            HBox.setHgrow(text, Priority.ALWAYS);
            getChildren().addAll(text, button);
        }

        void show(Generator generator) {
            boolean loading = generator.state() == State.LOADING;
            state.setText(state(generator));
            bar.setProgress(progress(generator));
            bar.setVisible(loading);
            button.setVisible(!generator.usable());
            button.setText(loading ? "Abbrechen" : "Laden");
            button.setOnAction(event -> {
                button.setDisable(true);
                tell(loading ? generators::cancel : generators::install, generator.name());
            });
            // Pressed, it waits until something has come of it.
            if (generator.state() != last) button.setDisable(false);
            last = generator.state();
        }
    }

    private void tell(Function<String, String> order, String name) {
        refused = "";
        worker.execute(() -> {
            try {
                order.apply(name);
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    refused = said(failure);
                    notice.setText(refused);
                    rows.get(name).button.setDisable(false);
                });
            }
        });
    }

    private static String said(RuntimeException failure) {
        return failure.getMessage() == null ? "Die Sprache antwortet nicht." : failure.getMessage();
    }

    static String state(Generator generator) {
        return switch (generator.state()) {
            case READY -> "bereit";
            case INSTALLED -> "auf dem Rechner, wird beim ersten Satz geladen";
            case LOADING -> loading(generator.steps());
            case MISSING -> {
                for (Step step : generator.steps()) {
                    if (step.error() != null) yield "nicht geladen · " + step.label() + ": " + step.error();
                }
                yield "nicht geladen";
            }
        };
    }

    private static String loading(List<Step> steps) {
        for (Step step : steps) {
            if (step.finished()) continue;
            return step.label() + ": " + megabytes(step.done()) + (step.total() > 0 ? " von " + megabytes(step.total()) : "");
        }
        return "lädt";
    }

    /** The part that is being fetched right now, or indeterminate while its size is not known. */
    static double progress(Generator generator) {
        for (Step step : generator.steps()) {
            if (step.finished()) continue;
            return step.total() > 0 ? Math.min(1, (double) step.done() / step.total()) : ProgressBar.INDETERMINATE_PROGRESS;
        }
        return ProgressBar.INDETERMINATE_PROGRESS;
    }

    private static String megabytes(long bytes) {
        return String.format(Locale.GERMANY, "%,d MB", bytes / (1024 * 1024));
    }
}
