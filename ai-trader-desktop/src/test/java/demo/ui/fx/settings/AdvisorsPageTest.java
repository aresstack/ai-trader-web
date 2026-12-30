package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.models.OpenRouterKey;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.Generator;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.State;
import com.aresstack.aitrader.application.advisors.VoiceGenerators.Step;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.setup.access.AccessState;
import demo.ui.fx.setup.access.ModelAccess;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchableChoice;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The page "Berater" as it is used: a model is chosen from what the service offers, a voice is heard before it is chosen. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorsPageTest extends PagesOnScreen {
    private static final String TALK = ModelSettings.RECOMMENDED_TALK.getFirst(), WORK = ModelSettings.RECOMMENDED_WORK.getFirst();
    private static final Generator ORPHEUS_LOADING = new Generator("orpheus", "Orpheus (Deutsch)", "etwa 2,4 GB", "etwa 3,5 GB", "Apache 2.0",
            State.LOADING, FakeSpeech.ORPHEUS_MISSING.voices(), List.of(new Step("Orpheus-Tondecoder", 50L << 20, 50L << 20, true, null),
            new Step("Orpheus-Modell", 600L << 20, 2400L << 20, false, null)));

    private final Advisor first = Advisor.staff().getFirst(), second = Advisor.staff().get(1);
    /** What the services were asked for, as "address key". */
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());

    /** An own computer offers its models without a key; every other service wants one. */
    private final ModelAccess.Services services = new ModelAccess.Services() {
        @Override public OpenRouterKey.Reading key(String address, String key) {
            return new OpenRouterKey.Reading(OpenRouterKey.State.WORKS, null, true);
        }

        @Override public List<String> models(String address, String key) {
            asked.add(address + " " + key);
            if (address.contains("localhost")) return List.of("eigenes-modell:8b", "eigenes-modell:70b");
            if (address.contains("stumm")) throw new IllegalStateException("Der Dienst antwortet nicht.");
            return key.isEmpty() ? List.of() : List.of(TALK, WORK);
        }
    };

    private void open(String place) throws Exception {
        AdvisorChoices choices = new AdvisorChoices(stores.models, services, stores.advisors.voice(), stores.habits);
        dialog = onFx(() -> {
            var built = new SettingsWindow(() -> List.of(new AdvisorsPage(stores.background, choices, stores.accesses), new AccessPage(stores.accesses)))
                    .build(null, place, LARGE);
            built.show();
            return built;
        });
        settle();
    }

    private void save() throws Exception {
        act(() -> button("Speichern").fire());
        assertFalse(dialog.isShowing());
    }

    @Test void theModelsAreChosenFromWhatTheServiceOffers() throws Exception {
        open("advisors");
        SearchableChoice talk = control("model-name"), work = control("model-work-name");
        assertEquals(TALK, talk.getText());
        assertEquals(WORK, work.getText());
        assertEquals(List.of(TALK, WORK), talk.getItems(), "asked for by itself");
        assertEquals(List.of(ModelSettings.DEFAULT_ADDRESS + " demo"), asked, "once, with the key of the entry");
        assertFalse(find("model-lacking").isVisible());

        act(() -> {
            work.setText("");
            this.<CheckBox>control("model-outside-research").setSelected(true);
            talk.toggleFavourite(TALK);
        });
        assertFalse(work.favourites().contains(TALK), "a star counts for both lists");
        assertFalse(stores.models.favourites().contains(TALK), "and is kept at once");
        assertEquals(WORK, stores.models.get().workModel(), "everything else waits");
        save();
        assertEquals(new ModelSettings.Choice(ModelSettings.DEFAULT_ADDRESS, ModelSettings.DEFAULT_ENTRY, TALK, "", true), stores.models.get());
    }

    @Test void anotherServiceIsAskedAndSaysWhatItLacks() throws Exception {
        open("advisors");
        TextField address = control("model-address");
        ComboBox<String> entry = control("model-keepass-entry");
        assertEquals(List.of(ModelSettings.DEFAULT_ENTRY), entry.getItems(), "the entries KeePass has");
        asked.clear();
        act(() -> {
            address.setText("http://localhost:11434/v1");
            address.getOnAction().handle(null);
        });
        assertEquals(List.of("http://localhost:11434/v1 demo"), asked);
        assertEquals(List.of("eigenes-modell:8b", "eigenes-modell:70b"), this.<SearchableChoice>control("model-name").getItems());

        act(() -> {
            address.setText("https://stumm.example/v1");
            address.getOnAction().handle(null);
        });
        assertEquals("Der Dienst antwortet nicht.", this.<Label>control("model-problem").getText());
        assertTrue(find("model-problem").isVisible());

        act(() -> {
            address.setText(ModelSettings.DEFAULT_ADDRESS);
            address.getOnAction().handle(null);
            entry.getEditor().setText("Anderer Eintrag");
            entry.setValue("Anderer Eintrag");
        });
        Hyperlink lacking = control("model-lacking");
        assertTrue(lacking.isVisible());
        assertEquals("Der Eintrag „Anderer Eintrag“ hat noch keinen Schlüssel", lacking.getText());
        assertFalse(find("model-problem").isVisible(), "said once");
        act(lacking::fire);
        assertEquals("access", nav().chosen().id(), "where the key is entered");
    }

    /** Without a model nobody answers; as soon as one is chosen, every window that waits for the advisors learns of it. */
    @Test void aFirstModelIsTheRecommendedOneAndWakesTheAdvisors() throws Exception {
        stores.models.save(ModelSettings.DEFAULT_ADDRESS, ModelSettings.DEFAULT_ENTRY, "", "", false, "");
        var access = stores.accesses.find(ModelAccess.ID).orElseThrow();
        access.check();
        assertEquals(AccessState.Kind.MISSING, access.state().kind());
        open("advisors");
        assertEquals(TALK, this.<SearchableChoice>control("model-name").getText(), "whoever has a key can simply go on");
        assertEquals(WORK, this.<SearchableChoice>control("model-work-name").getText());
        assertEquals("", stores.models.get().model());
        save();
        assertEquals(TALK, stores.models.get().model());
        assertTrue(access.state().works());
    }

    @Test void aVoiceIsHeardBeforeItIsChosen() throws Exception {
        open("advisors/call-manner");
        ComboBox<VoiceRows.Option> voices = control("voice-of-" + first.id());
        IconButton hear = control("voice-hear-" + first.id());
        assertEquals("", voices.getValue().voice(), "nothing chosen is the usual voice");
        assertEquals(List.of(false, true, true), List.of("orpheus:Jakob", "qwen:Serena", "qwen:Ono_Anna").stream()
                .map(name -> option(voices, name).usable()).toList(), "what is not on the computer is grey");

        act(hear::fire);
        assertEquals(List.of(first.voice() + ": " + VoiceRows.SAMPLE), stores.speech.heard);
        stores.speech.heard.clear();

        act(() -> voices.setValue(option(voices, "orpheus:Jakob")));
        assertEquals("", voices.getValue().voice(), "the arrow keys go past what is grey");
        act(() -> voices.setValue(option(voices, "qwen:Serena")));
        act(hear::fire);
        assertEquals(List.of("qwen:Serena," + first.voice() + ": " + VoiceRows.SAMPLE), stores.speech.heard);
        assertEquals("", stores.voices.chosen(first.id()), "hearing it is not choosing it");

        stores.speech.broken = "Die Sprache antwortet nicht.";
        act(hear::fire);
        assertEquals("Die Sprache antwortet nicht.", this.<Label>control("voice-notice").getText());
        stores.speech.broken = "";
        act(hear::fire);
        assertFalse(find("voice-notice").isVisible());

        act(() -> {
            this.<CheckBox>control("voice-aloud-" + second.id()).fire();
            ComboBox<String> manner = control("call-manner");
            manner.setValue(manner.getItems().getLast());
        });
        assertTrue(stores.habits.aloud(second.id()), "read aloud until the user says otherwise");
        save();
        assertEquals("qwen:Serena", stores.voices.chosen(first.id()));
        assertEquals("", stores.voices.chosen(second.id()));
        assertFalse(stores.habits.aloud(second.id()));
        assertTrue(stores.voices.takingTurns());
    }

    @Test void aGeneratorIsFetchedWhileOneWatches() throws Exception {
        open("advisors/call-manner");
        Button fetch = control("voice-fetch-orpheus");
        assertEquals("Laden", fetch.getText());
        assertEquals("nicht geladen", this.<Label>control("voice-state-orpheus").getText());
        assertFalse(find("voice-fetch-qwen").isVisible(), "what is there needs no button");
        assertEquals(List.of(), stores.speech.heard, "nothing is fetched by itself");

        act(fetch::fire);
        assertTrue(fetch.isDisabled(), "until something has come of it");
        stores.speech.generators = List.of(ORPHEUS_LOADING, FakeSpeech.QWEN_READY);
        await(() -> "Abbrechen".equals(fetch.getText()));
        assertSame(fetch, find("voice-fetch-orpheus"), "the button stays while the numbers move");
        assertFalse(fetch.isDisabled());
        assertEquals("Orpheus-Modell: 600 MB von 2.400 MB", this.<Label>control("voice-state-orpheus").getText());
        assertEquals(0.25, this.<ProgressBar>control("voice-progress-orpheus").getProgress(), 1e-9);
        act(() -> page("advisors").point("voice-generator-orpheus"));
        picture("advisors-page-voices");
        act(fetch::fire);
        assertEquals(List.of("install orpheus", "cancel orpheus"), stores.speech.heard);

        Generator ready = new Generator("orpheus", "Orpheus (Deutsch)", "etwa 2,4 GB", "etwa 3,5 GB", "Apache 2.0", State.INSTALLED,
                FakeSpeech.ORPHEUS_MISSING.voices(), List.of());
        stores.speech.generators = List.of(ready, FakeSpeech.QWEN_READY);
        await(() -> !fetch.isVisible());
        ComboBox<VoiceRows.Option> voices = control("voice-of-" + first.id());
        assertTrue(option(voices, "orpheus:Jakob").usable(), "its speakers can be chosen at once");
    }

    @Test void whatWasChosenEarlierStaysShownWhenItIsNotOffered() throws Exception {
        stores.voices.choose(first.id(), "orpheus:Jakob");
        stores.voices.choose(second.id(), "verschwunden:Anna");
        open("advisors/call-manner");
        ComboBox<VoiceRows.Option> known = control("voice-of-" + first.id()), gone = control("voice-of-" + second.id());
        assertEquals(new VoiceRows.Option("orpheus:Jakob", "Orpheus (Deutsch) · Jakob", false), known.getValue());
        assertEquals(new VoiceRows.Option("verschwunden:Anna", "Anna", false), gone.getValue());
        save();
        assertEquals("orpheus:Jakob", stores.voices.chosen(first.id()));
        assertEquals("verschwunden:Anna", stores.voices.chosen(second.id()));
    }

    @Test void everyVoiceAndEveryGeneratorIsNamedInPlainWords() {
        List<VoiceRows.Option> options = VoiceRows.options(first, List.of(ORPHEUS_LOADING, FakeSpeech.QWEN_READY));
        assertEquals("", options.getFirst().voice());
        assertEquals("Standard · " + VoiceRows.speaker(first.voice()), options.getFirst().label());
        assertEquals(new VoiceRows.Option("orpheus:Jakob", "Orpheus (Deutsch) · Jakob", false), options.get(1));
        assertEquals(new VoiceRows.Option("qwen:Ono_Anna", "Qwen3-TTS · Ono Anna", true), options.getLast());
        assertEquals("Kerstin", VoiceRows.speaker("de_DE-kerstin-low"));
        assertEquals("", VoiceRows.speaker(""));

        assertEquals("Orpheus-Modell: 600 MB von 2.400 MB", GeneratorRows.state(ORPHEUS_LOADING));
        assertEquals(0.25, GeneratorRows.progress(ORPHEUS_LOADING), 1e-9);
        assertEquals("bereit", GeneratorRows.state(FakeSpeech.QWEN_READY));
        assertEquals("nicht geladen · Qwen-Laufzeit: abgebrochen", GeneratorRows.state(new Generator("qwen", "Qwen3-TTS", "", "", "", State.MISSING,
                List.of(), List.of(new Step("Qwen-Laufzeit", 0, -1, true, "abgebrochen")))));
        assertEquals(ProgressBar.INDETERMINATE_PROGRESS, GeneratorRows.progress(new Generator("qwen", "Qwen3-TTS", "", "", "", State.LOADING,
                List.of(), List.of(new Step("Qwen-Laufzeit", 5, -1, false, null)))));
    }

    private static VoiceRows.Option option(ComboBox<VoiceRows.Option> list, String voice) {
        return list.getItems().stream().filter(option -> option.voice().equals(voice)).findFirst().orElseThrow();
    }

    /** The generators are asked again once a second. */
    private static void await(BooleanSupplier condition) throws Exception {
        long until = System.nanoTime() + 60_000_000_000L;
        while (!onFx(condition::getAsBoolean)) {
            assertTrue(System.nanoTime() < until, "still waiting");
            Thread.sleep(50);
        }
        settle();
    }
}
