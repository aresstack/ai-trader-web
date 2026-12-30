package demo.ui.fx.settings;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.VoiceGenerators;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.Generator;
import demo.ui.fx.assistant.AdvisorHabits;
import demo.ui.fx.assistant.ChosenVoice;
import demo.ui.fx.assistant.VoiceSettings;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Who of the advisors reads its answers aloud, and in which voice; the loudspeaker lets one hear a voice before it is
 * chosen. The speakers of a generator that is not on the computer are grey and cannot be chosen.
 */
final class VoiceRows {
    /** One entry of an advisor's list; {@code voice} is empty for the usual voice. */
    record Option(String voice, String label, boolean usable) {
        @Override public String toString() {
            return label;
        }
    }

    static final String SAMPLE = "Guten Tag! So klinge ich, wenn ich dir etwas vorlese.";
    private static final String HEAR = "Stimme anhören", HUSH = "Anhalten";
    /** A voice of the speech library is named by its language, its speaker and its quality. */
    private static final Pattern USUAL = Pattern.compile("[a-z]{2}_[A-Z]{2}-([^-]+)-.*");
    /** How wide the lists are. */
    static final double WIDTH = 280;
    private static final double NARROW = 80;

    private final ChosenVoice voice;
    private final AdvisorHabits habits;
    private final Executor worker;
    private final boolean brief;
    private final List<Row> rows = new ArrayList<>();
    private final Label notice = new Label();
    private Sample sounding;
    private Runnable changed = () -> { };

    /** @param brief shows only the voices that can be chosen right now, and just the name where that is a single one */
    VoiceRows(AdvisorChoices advisors, Executor worker, boolean brief) {
        voice = advisors.voice();
        habits = advisors.habits();
        this.worker = worker;
        this.brief = brief;
        for (Advisor advisor : voice.staff()) rows.add(new Row(advisor));
        notice.setId("voice-notice");
        notice.setWrapText(true);
        notice.managedProperty().bind(notice.textProperty().isNotEmpty());
        notice.visibleProperty().bind(notice.managedProperty());
        show(List.of());
    }

    void addTo(SettingsSection card) {
        for (Row row : rows) card.choice(row.aloud, row.line);
        card.wide(notice);
    }

    /** Asks once in the background which voices there are. */
    void look() {
        VoiceGenerators generators = voice.generators();
        if (generators == null) return;
        worker.execute(() -> {
            try {
                List<Generator> offered = generators.list();
                Platform.runLater(() -> show(offered));
            } catch (RuntimeException unreachable) {
                // The usual voices are shown without asking anybody.
            }
        });
    }

    /** Offers the speakers of these generators beside the usual voice. */
    void show(List<Generator> offered) {
        for (Row row : rows) row.offer(options(row.advisor, offered));
    }

    /** @param listener called after every choice the user makes here */
    void onChange(Runnable listener) {
        changed = listener;
    }

    /** Whether something is chosen that is not kept yet. */
    boolean unsaved() {
        return rows.stream().anyMatch(row -> row.aloud.isSelected() != row.wasAloud || row.picked().isPresent());
    }

    void save() {
        for (Row row : rows) row.save();
    }

    /** Falls silent when the page goes. */
    void close() {
        hush();
    }

    static List<Option> options(Advisor advisor, List<Generator> offered) {
        List<Option> options = new ArrayList<>();
        options.add(new Option("", advisor.voice().isBlank() ? "Standard" : "Standard · " + speaker(advisor.voice()), true));
        for (Generator generator : offered) {
            for (String name : generator.voices()) options.add(new Option(name, generator.title() + " · " + speaker(name), generator.usable()));
        }
        return options;
    }

    /** The name of the person behind a voice: "Kerstin" for {@code de_DE-kerstin-low}, "Ono Anna" for {@code qwen:Ono_Anna}. */
    static String speaker(String voice) {
        Matcher usual = USUAL.matcher(voice);
        String name = (usual.matches() ? usual.group(1) : voice.substring(voice.indexOf(':') + 1)).replace('_', ' ');
        return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(Locale.GERMAN) + name.substring(1);
    }

    private final class Row {
        final Advisor advisor;
        final CheckBox aloud;
        final ComboBox<Option> voices = new ComboBox<>();
        /** Stands there instead of the list while there is only one voice. */
        final Label only = new Label();
        final StackPane place = new StackPane(voices, only);
        final IconButton hear = new IconButton(Icons.SPEAKER, HEAR);
        /** In a narrow window the list becomes narrower, so that the loudspeaker stays beside it. */
        final HBox line = new HBox(6, place, hear);
        private boolean wasAloud;
        private String wasVoice;

        Row(Advisor advisor) {
            this.advisor = advisor;
            wasAloud = habits.aloud(advisor.id());
            VoiceSettings settings = voice.settings();
            wasVoice = settings == null ? "" : settings.chosen(advisor.id());
            aloud = new CheckBox(advisor.title());
            aloud.setId("voice-aloud-" + advisor.id());
            aloud.setSelected(wasAloud);
            aloud.setTooltip(new Tooltip("Liest neue Antworten von selbst vor"));
            aloud.selectedProperty().addListener((observable, before, now) -> changed.run());
            voices.setId("voice-of-" + advisor.id());
            voices.setAccessibleText("Stimme: " + advisor.title());
            voices.setMinWidth(NARROW);
            voices.setPrefWidth(WIDTH);
            voices.setCellFactory(view -> new OptionCell());
            voices.setButtonCell(new OptionCell());
            voices.valueProperty().addListener((observable, before, now) -> {
                // The arrow keys also reach what is grey.
                if (now != null && !now.usable() && !now.voice().equals(wasVoice) && before != null) Platform.runLater(() -> voices.setValue(before));
                if (sounding != null && sounding.row == this) hush();
                changed.run();
            });
            only.setId("voice-only-" + advisor.id());
            place.setAlignment(Pos.CENTER_LEFT);
            place.setMinWidth(NARROW);
            line.setAlignment(Pos.CENTER_LEFT);
            hear.setId("voice-hear-" + advisor.id());
            hear.setOnAction(event -> hear(this));
            for (Node node : List.of(voices, only)) node.managedProperty().bind(node.visibleProperty());
        }

        void offer(List<Option> offered) {
            String wanted = voices.getValue() == null ? wasVoice : voices.getValue().voice();
            List<Option> options = new ArrayList<>(brief ? offered.stream().filter(Option::usable).toList() : offered);
            Option current = options.stream().filter(option -> option.voice().equals(wanted)).findFirst().orElse(null);
            if (current == null) {
                // Chosen earlier and not offered right now: it stays shown, greyed out.
                current = offered.stream().filter(option -> option.voice().equals(wanted)).findFirst().orElse(new Option(wanted, speaker(wanted), false));
                options.add(current);
            }
            if (!voices.getItems().equals(options)) voices.getItems().setAll(options);
            voices.setValue(current);
            only.setText(current.label());
            voices.setVisible(options.size() > 1);
            only.setVisible(options.size() == 1);
        }

        /** Another voice than the one that is kept, if one was chosen that can be had. */
        Optional<String> picked() {
            Option option = voices.getValue();
            return option == null || !option.usable() || option.voice().equals(wasVoice) ? Optional.empty() : Optional.of(option.voice());
        }

        void save() {
            if (aloud.isSelected() != wasAloud) habits.setAloud(advisor.id(), wasAloud = aloud.isSelected());
            VoiceSettings settings = voice.settings();
            if (settings != null) picked().ifPresent(name -> settings.choose(advisor.id(), wasVoice = name));
        }
    }

    /** A greyed-out entry cannot be picked: its generator is not on the computer. */
    private static final class OptionCell extends ListCell<Option> {
        @Override protected void updateItem(Option option, boolean empty) {
            super.updateItem(option, empty);
            boolean grey = !empty && option != null && !option.usable();
            setText(empty || option == null ? null : option.label());
            setDisable(grey);
            setOpacity(grey ? 0.45 : 1);
        }
    }

    // ── Hearing a voice ───────────────────────────────────────

    /** One sentence in one voice; whatever ends it, the loudspeaker is ready for the next one. */
    private final class Sample {
        final Row row;
        private volatile boolean over;
        private volatile AdvisorVoice.Speaking speaking;

        Sample(Row row) {
            this.row = row;
        }

        void play(String name) {
            String problem = "";
            try {
                AdvisorVoice.Speaking begun = voice.sample(name);
                speaking = begun;
                if (!over) {
                    begun.say(SAMPLE);
                    begun.finish();
                    // Said to its end, there is nothing left to break off.
                    if (!over) speaking = null;
                }
            } catch (RuntimeException failure) {
                problem = failure.getMessage() == null ? "Die Stimme ist gerade nicht zu hören." : failure.getMessage();
            }
            String said = over ? "" : problem;
            Platform.runLater(() -> {
                if (sounding != this) return;
                hush();
                notice.setText(said);
            });
        }

        void stop() {
            over = true;
            worker.execute(() -> {
                AdvisorVoice.Speaking begun = speaking;
                if (begun != null) begun.breakOff();
            });
        }
    }

    private void hear(Row row) {
        boolean again = sounding != null && sounding.row == row;
        hush();
        if (again) return;
        notice.setText("");
        Sample sample = new Sample(row);
        sounding = sample;
        row.hear.setIcon(Icons.STOP);
        row.hear.setTooltipText(HUSH);
        Option option = row.voices.getValue();
        String name = VoiceSettings.spoken(option == null ? "" : option.voice(), row.advisor.voice());
        worker.execute(() -> sample.play(name));
    }

    private void hush() {
        Sample playing = sounding;
        if (playing == null) return;
        sounding = null;
        playing.row.hear.setIcon(Icons.SPEAKER);
        playing.row.hear.setTooltipText(HEAR);
        playing.stop();
    }
}
