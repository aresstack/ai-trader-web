package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The choice of an advisor's voice: kept in a file and asked for before the usual voice. */
class VoiceSettingsTest {
    @TempDir Path directory;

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
}
