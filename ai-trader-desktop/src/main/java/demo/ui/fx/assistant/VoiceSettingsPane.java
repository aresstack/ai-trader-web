package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.Generator;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.State;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.Step;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The voices of the advisors: per advisor a list to choose from (the usual voice and the speakers of the speech
 * generators), and per generator what fetching it costs, how far that is, and the button that fetches or stops
 * it. A speaker of a generator that is not on the machine is greyed out and cannot be chosen.
 */
final class VoiceSettingsPane extends VBox {
    /** One entry of an advisor's list; {@code voice} is empty for the usual voice. */
    record Option(String voice, String label, boolean usable) {
        @Override public String toString() {
            return label;
        }
    }

    private final List<Advisor> staff;
    private final Map<String, ComboBox<Option>> lists = new LinkedHashMap<>();
    private final Map<String, String> chosen = new LinkedHashMap<>();
    private final VBox generators = new VBox(10);
    private final Label notice = new Label();
    private final BiConsumer<String, String> onChosen;
    private final Consumer<String> onInstall;
    private final Consumer<String> onCancel;
    private boolean filling;

    /**
     * @param chosen    advisor id to the voice chosen for it; missing or empty for the usual voice
     * @param onChosen  told the advisor id and the voice the user picked (empty for the usual one)
     * @param onInstall told the name of the generator the user wants fetched
     */
    VoiceSettingsPane(List<Advisor> staff, Map<String, String> chosen, BiConsumer<String, String> onChosen,
                      Consumer<String> onInstall, Consumer<String> onCancel) {
        super(14);
        this.staff = List.copyOf(staff);
        this.chosen.putAll(chosen);
        this.onChosen = onChosen;
        this.onInstall = onInstall;
        this.onCancel = onCancel;
        setPadding(new Insets(8));
        setFillWidth(true);
        getStyleClass().add("voice-settings");
        GridPane advisors = new GridPane();
        advisors.setHgap(10);
        advisors.setVgap(6);
        int row = 0;
        for (Advisor advisor : this.staff) {
            ComboBox<Option> list = new ComboBox<>();
            list.setId("voice-of-" + advisor.id());
            list.setMaxWidth(Double.MAX_VALUE);
            list.setCellFactory(view -> new OptionCell());
            list.setButtonCell(new OptionCell());
            list.setOnAction(event -> {
                Option picked = list.getValue();
                if (filling || picked == null || !picked.usable()) return;
                this.chosen.put(advisor.id(), picked.voice());
                onChosen.accept(advisor.id(), picked.voice());
            });
            lists.put(advisor.id(), list);
            GridPane.setHgrow(list, Priority.ALWAYS);
            advisors.addRow(row++, new Label(advisor.title()), list);
        }
        notice.setId("voice-notice");
        notice.setWrapText(true);
        notice.setMaxWidth(520);
        notice.setManaged(false);
        notice.setVisible(false);
        getChildren().addAll(advisors, generators, notice);
        show(List.of());
    }

    static final String OPEN_CALL = "Frei sprechen, der Berater lässt sich unterbrechen";
    static final String TURNS_CALL = "Abwechselnd, nach dem Signalton sprechen";

    /**
     * Adds the choice of how a phone call is held: freely, with the microphone open, or taking turns after a
     * tone.
     *
     * @param takingTurns what is chosen now
     * @param onChosen    told the user's choice: true for taking turns
     */
    void call(boolean takingTurns, Consumer<Boolean> onChosen) {
        ComboBox<String> manner = new ComboBox<>();
        manner.setId("call-manner");
        manner.getItems().setAll(OPEN_CALL, TURNS_CALL);
        manner.setValue(takingTurns ? TURNS_CALL : OPEN_CALL);
        manner.setMaxWidth(Double.MAX_VALUE);
        manner.setOnAction(event -> onChosen.accept(TURNS_CALL.equals(manner.getValue())));
        Tooltip.install(manner, new Tooltip("Frei sprechen: kein Signalton, das Mikrofon bleibt offen, und der "
                + "Berater hört auf zu reden, sobald du etwas sagst. Geräusche und ein „mhm“ unterbrechen ihn nicht."));
        Label label = new Label("Am Telefon");
        HBox row = new HBox(10, label, manner);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(manner, Priority.ALWAYS);
        getChildren().add(1, row);
    }

    /** A greyed-out entry cannot be picked: its generator is not on the machine. */
    private static final class OptionCell extends ListCell<Option> {
        @Override protected void updateItem(Option option, boolean empty) {
            super.updateItem(option, empty);
            setText(empty || option == null ? null : option.label());
            setDisable(!empty && option != null && !option.usable());
            setOpacity(!empty && option != null && !option.usable() ? 0.45 : 1);
        }
    }

    /** Shows the generators as the speech service reports them now. */
    void show(List<Generator> offered) {
        notice(null);
        filling = true;
        try {
            for (Advisor advisor : staff) {
                ComboBox<Option> list = lists.get(advisor.id());
                List<Option> options = options(advisor, offered);
                String wanted = chosen.getOrDefault(advisor.id(), "");
                Option current = options.get(0);
                for (Option option : options) if (option.voice().equals(wanted)) current = option;
                if (!wanted.isEmpty() && current == options.get(0)) {
                    // Chosen earlier, and the service does not offer it right now: keep showing it, greyed out.
                    current = new Option(wanted, wanted, false);
                    options.add(current);
                }
                list.getItems().setAll(options);
                list.setValue(current);
            }
        } finally {
            filling = false;
        }
        List<HBox> rows = new ArrayList<>();
        for (Generator generator : offered) rows.add(row(generator));
        generators.getChildren().setAll(rows);
    }

    /** A short notice when something is wrong, e.g. the speech service does not answer; null clears it. */
    void notice(String text) {
        boolean shown = text != null && !text.isBlank();
        notice.setText(shown ? text : "");
        notice.setManaged(shown);
        notice.setVisible(shown);
    }

    static List<Option> options(Advisor advisor, List<Generator> offered) {
        List<Option> options = new ArrayList<>();
        options.add(new Option("", "Standard" + (advisor.voice().isBlank() ? "" : " · " + advisor.voice()), true));
        for (Generator generator : offered) {
            for (String voice : generator.voices()) {
                String speaker = voice.contains(":") ? voice.substring(voice.indexOf(':') + 1) : voice;
                options.add(new Option(voice, generator.title() + " · " + speaker.replace('_', ' '), generator.usable()));
            }
        }
        return options;
    }

    private HBox row(Generator generator) {
        Label title = new Label(generator.title());
        title.getStyleClass().add("voice-generator-title");
        Label cost = new Label("Download " + generator.download() + " · Grafikspeicher " + generator.graphicsMemory());
        cost.getStyleClass().add("voice-generator-cost");
        Label state = new Label(state(generator));
        state.setId("voice-state-" + generator.name());
        state.setWrapText(true);
        ProgressBar bar = new ProgressBar(progress(generator));
        bar.setId("voice-progress-" + generator.name());
        bar.setMaxWidth(Double.MAX_VALUE);
        boolean loading = generator.state() == State.LOADING;
        bar.setManaged(loading);
        bar.setVisible(loading);
        VBox text = new VBox(2, title, cost, state, bar);
        HBox.setHgrow(text, Priority.ALWAYS);
        Button button = new Button(loading ? "Abbrechen" : "Laden");
        button.setId("voice-fetch-" + generator.name());
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setManaged(!generator.usable());
        button.setVisible(!generator.usable());
        button.setOnAction(event -> {
            button.setDisable(true);
            (loading ? onCancel : onInstall).accept(generator.name());
        });
        if (!generator.licence().isBlank()) {
            Tooltip about = new Tooltip("Lizenz: " + generator.licence() + ". Wird nur auf diesem Rechner ausgeführt; "
                    + "geladen wird erst nach dem Klick auf „Laden“.");
            about.setWrapText(true);
            about.setMaxWidth(360);
            title.setTooltip(about);
        }
        HBox row = new HBox(10, text, button);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setId("voice-generator-" + generator.name());
        return row;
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
            return step.label() + ": " + megabytes(step.done())
                    + (step.total() > 0 ? " von " + megabytes(step.total()) : "");
        }
        return "lädt";
    }

    /** The part that is being fetched right now, or indeterminate while its size is not known. */
    static double progress(Generator generator) {
        for (Step step : generator.steps()) {
            if (step.finished()) continue;
            return step.total() > 0 ? Math.min(1, (double) step.done() / step.total())
                    : ProgressBar.INDETERMINATE_PROGRESS;
        }
        return ProgressBar.INDETERMINATE_PROGRESS;
    }

    private static String megabytes(long bytes) {
        return String.format(Locale.GERMANY, "%,d MB", bytes / (1024 * 1024));
    }
}
