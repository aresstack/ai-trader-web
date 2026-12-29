package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.Generator;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.State;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.Step;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The choice of an advisor's voice: kept in a file, asked for before the usual voice, and shown with its cost. */
class VoiceSettingsTest {
    @TempDir Path directory;

    private static final Generator ORPHEUS_LOADING = new Generator("orpheus", "Orpheus (Deutsch)", "etwa 2,4 GB",
            "etwa 3,5 GB", "Apache 2.0", State.LOADING, List.of("orpheus:Thomas", "orpheus:Max", "orpheus:Jana"),
            List.of(new Step("Orpheus-Tondecoder", 50L << 20, 50L << 20, true, null),
                    new Step("Orpheus-Modell", 600L << 20, 2400L << 20, false, null)));
    private static final Generator QWEN_READY = new Generator("qwen", "Qwen3-TTS", "etwa 3 GB Laufzeit und 4,5 GB Modell",
            "etwa 4,5 GB", "Apache 2.0", State.READY, List.of("qwen:Serena", "qwen:Ono_Anna"), List.of());

    @Test
    void aChoiceOutlastsTheProgramAndAnEmptyOneReturnsToTheUsualVoice() {
        Path file = directory.resolve("assistant/voices.json");
        new VoiceSettings(file).choose("politik", " qwen:Serena ");

        VoiceSettings again = new VoiceSettings(file);
        assertEquals("qwen:Serena", again.chosen("politik"));
        assertEquals("", again.chosen("handel"));
        again.choose("politik", "");
        assertEquals("", new VoiceSettings(file).chosen("politik"));
    }

    @Test
    void onThePhoneTheUserSpeaksFreelyUnlessTheyChoseToTakeTurnsAndTheVoicesAreKeptBesideIt() {
        Path file = directory.resolve("assistant/voices.json");
        VoiceSettings settings = new VoiceSettings(file);
        settings.choose("politik", "qwen:Serena");
        assertFalse(settings.takingTurns());

        settings.setTakingTurns(true);

        assertTrue(new VoiceSettings(file).takingTurns());
        assertEquals("qwen:Serena", new VoiceSettings(file).chosen("politik"));
        settings.setTakingTurns(false);
        assertFalse(new VoiceSettings(file).takingTurns());
    }

    @Test
    void theChosenVoiceIsAskedForFirstAndTheUsualOneStandsBehindIt() {
        assertEquals("qwen:Serena,de_DE-kerstin-low", VoiceSettings.spoken("qwen:Serena", "de_DE-kerstin-low"));
        assertEquals("de_DE-kerstin-low", VoiceSettings.spoken("", "de_DE-kerstin-low"));
        assertEquals("orpheus:Thomas", VoiceSettings.spoken("orpheus:Thomas", ""));
    }

    @Test
    void aCallForAnAdvisorsUsualVoiceSpeaksWithTheVoiceChosenForThatAdvisor() {
        List<Advisor> staff = Advisor.staff();
        Advisor first = staff.get(0);
        VoiceSettings settings = new VoiceSettings(directory.resolve("voices.json"));
        settings.choose(first.id(), "qwen:Serena");
        List<String> asked = new ArrayList<>();
        AdvisorVoice service = new AdvisorVoice() {
            @Override public String listen() {
                return "";
            }

            @Override public Speaking speak() {
                return null;
            }

            @Override public Speaking speak(String voice) {
                asked.add(voice);
                return null;
            }
        };
        ChosenVoice voice = new ChosenVoice(service, staff, () -> settings);

        voice.speak(first.voice());
        voice.speak(staff.get(1).voice());
        new ChosenVoice(service, staff, () -> null).speak(first.voice());

        assertEquals(List.of("qwen:Serena," + first.voice(), staff.get(1).voice(), first.voice()), asked);
        assertEquals(null, voice.generators(), "this service has no generators");
    }

    @Test
    void aSpeakerOfAGeneratorThatIsNotOnTheMachineCannotBeChosen() {
        List<VoiceSettingsPane.Option> options = VoiceSettingsPane.options(Advisor.staff().get(0),
                List.of(ORPHEUS_LOADING, QWEN_READY));

        assertEquals("", options.get(0).voice());
        assertTrue(options.get(0).label().startsWith("Standard"));
        assertEquals(new VoiceSettingsPane.Option("orpheus:Thomas", "Orpheus (Deutsch) · Thomas", false), options.get(1));
        assertEquals(new VoiceSettingsPane.Option("qwen:Ono_Anna", "Qwen3-TTS · Ono Anna", true), options.get(5));
        assertEquals("Orpheus-Modell: 600 MB von 2.400 MB", VoiceSettingsPane.state(ORPHEUS_LOADING));
        assertEquals(0.25, VoiceSettingsPane.progress(ORPHEUS_LOADING), 1e-9);
        assertEquals("bereit", VoiceSettingsPane.state(QWEN_READY));
        assertEquals("nicht geladen · Qwen-Laufzeit: abgebrochen", VoiceSettingsPane.state(new Generator("qwen",
                "Qwen3-TTS", "", "", "", State.MISSING, List.of(), List.of(new Step("Qwen-Laufzeit", 0, -1, true, "abgebrochen")))));
    }

    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    @Test
    void thePaneShowsCostAndProgressAndTellsWhatTheUserPickedAndFetches() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // another test of this run started the toolkit
        }
        onFx(() -> {
            List<Advisor> staff = Advisor.staff();
            List<String> heard = new ArrayList<>();
            VoiceSettingsPane pane = new VoiceSettingsPane(staff, Map.of(staff.get(1).id(), "orpheus:Thomas"),
                    (advisor, voice) -> heard.add(advisor + "=" + voice), name -> heard.add("install " + name),
                    name -> heard.add("cancel " + name));
            Stage stage = new Stage();
            Scene scene = new Scene(pane, 560, 360);
            demo.ui.fx.theme.ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            Generator orpheusMissing = new Generator("orpheus", "Orpheus (Deutsch)", "etwa 2,4 GB", "etwa 3,5 GB",
                    "Apache 2.0", State.MISSING, ORPHEUS_LOADING.voices(), List.of());

            pane.call(false, turns -> heard.add("turns=" + turns));
            pane.show(List.of(orpheusMissing, QWEN_READY));
            pane.applyCss();
            pane.layout();
            @SuppressWarnings("unchecked")
            ComboBox<VoiceSettingsPane.Option> first = (ComboBox<VoiceSettingsPane.Option>) pane.lookup("#voice-of-" + staff.get(0).id());
            @SuppressWarnings("unchecked")
            ComboBox<VoiceSettingsPane.Option> second = (ComboBox<VoiceSettingsPane.Option>) pane.lookup("#voice-of-" + staff.get(1).id());
            assertEquals("", first.getValue().voice(), "nothing chosen is the usual voice");
            assertEquals("orpheus:Thomas", second.getValue().voice(), "what was chosen earlier stays shown");
            assertFalse(second.getValue().usable());
            assertEquals(List.of(), heard, "filling the lists is not a choice");

            // Picking a greyed-out speaker does nothing; picking one that is there is told at once.
            first.setValue(first.getItems().get(1));
            first.getOnAction().handle(null);
            assertEquals(List.of(), heard);
            VoiceSettingsPane.Option serena = first.getItems().stream().filter(option -> option.voice().equals("qwen:Serena"))
                    .findFirst().orElseThrow();
            first.setValue(serena);
            assertEquals(List.of(staff.get(0).id() + "=qwen:Serena"), heard);

            Button fetch = (Button) pane.lookup("#voice-fetch-orpheus");
            assertEquals("Laden", fetch.getText());
            assertFalse(pane.lookup("#voice-fetch-qwen").isVisible(), "what is there needs no button");
            fetch.fire();
            assertEquals("install orpheus", heard.get(1));

            pane.show(List.of(ORPHEUS_LOADING, QWEN_READY));
            pane.applyCss();
            pane.layout();
            assertEquals("qwen:Serena", first.getValue().voice(), "a new report keeps the choice");
            assertEquals("Abbrechen", ((Button) pane.lookup("#voice-fetch-orpheus")).getText());
            assertEquals(0.25, ((ProgressBar) pane.lookup("#voice-progress-orpheus")).getProgress(), 1e-9);
            assertEquals("Orpheus-Modell: 600 MB von 2.400 MB", ((Label) pane.lookup("#voice-state-orpheus")).getText());
            UiPreview.write(pane, "advisor-voices.png");
            @SuppressWarnings("unchecked")
            ComboBox<String> manner = (ComboBox<String>) pane.lookup("#call-manner");
            assertEquals(VoiceSettingsPane.OPEN_CALL, manner.getValue(), "speaking freely is the usual way");
            manner.setValue(VoiceSettingsPane.TURNS_CALL);
            assertEquals("turns=true", heard.remove(heard.size() - 1));
            ((Button) pane.lookup("#voice-fetch-orpheus")).fire();
            assertEquals("cancel orpheus", heard.get(2));

            pane.notice("Hermes ist nicht erreichbar (ConnectException). Läuft der Dienst?");
            assertTrue(pane.lookup("#voice-notice").isVisible());
            stage.close();
            return null;
        });
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
