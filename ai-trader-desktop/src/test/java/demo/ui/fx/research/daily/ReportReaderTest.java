package demo.ui.fx.research.daily;

import demo.ui.fx.sound.VoiceActivity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Listening to a report: the voices take turns, and the user can stop it, go back and go on at any moment. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ReportReaderTest {
    private final SilentVoice voice = new SilentVoice();
    private final List<Integer> marked = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private ReportReader reader;

    @BeforeAll static void startToolkit() {
        try {
            javafx.application.Platform.startup(() -> javafx.application.Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of this JVM started it.
        }
    }

    @BeforeEach void load() throws Exception {
        reader = onFx(() -> {
            ReportReader made = new ReportReader(() -> voice, new ReportReader.Listener() {
                @Override public void at(int line) {
                    marked.add(line);
                }

                @Override public void state(ReportReader.State state) {
                }

                @Override public void failed(String reason) {
                    failures.add(reason);
                }
            });
            made.load(ReportScript.of(Samples.morning()));
            return made;
        });
    }

    @AfterEach void close() throws Exception {
        act(reader::close);
        voice.said.forEach(SilentVoice.Said::over);
        await("the voice is given back", () -> !VoiceActivity.get().speaking());
    }

    @Test void theVoicesTakeTurnsAndEverySentenceIsMarkedWhileItSounds() throws Exception {
        act(reader::play);
        SilentVoice.Said trade = stretch(1);
        assertEquals(ReportScriptTest.voice("handel"), trade.voice);
        assertEquals(4, trade.pieces.size(), "the opening line and the whole first part, so that nothing has to be fetched in its middle");
        trade.sounds(trade.pieces.get(0));
        trade.sounds(trade.pieces.get(1));
        trade.sounds(trade.pieces.get(2));
        await("the first sentence", () -> onFx(reader::line) == 2);
        assertTrue(VoiceActivity.get().speaking(), "the music of the market steps back");
        assertEquals(1, voice.said.size(), "nobody interrupts");

        trade.over();
        SilentVoice.Said research = stretch(2);
        assertEquals(ReportScriptTest.voice("forschung"), research.voice);
        assertTrue(VoiceActivity.get().speaking(), "also between two voices");
        research.sounds("Meldung dazu:");
        research.sounds("Demo Industrie senkt die Prognose.");
        await("the news", () -> onFx(reader::line) == 6);
        research.over();
        stretch(3).over();
        await("the end", () -> onFx(reader::state) == ReportReader.State.SILENT);
        assertEquals(0, onFx(reader::line), "the next time from the beginning");
        await("the voice is given back", () -> !VoiceActivity.get().speaking());
        assertEquals(List.of(0, 1, 2, 4, 6, 8), onFx(() -> List.copyOf(marked)));
        assertEquals(List.of(), failures);
    }

    @Test void aPauseSilencesAtOnceAndGoesOnWithTheSentenceThatWasCutOff() throws Exception {
        act(reader::play);
        SilentVoice.Said first = stretch(1);
        first.sounds(first.pieces.get(3));
        await("the second sentence", () -> onFx(reader::line) == 3);
        act(reader::pause);
        await("silence", () -> first.brokenOff);
        assertEquals(ReportReader.State.PAUSED, onFx(reader::state));
        await("the voice is given back", () -> !VoiceActivity.get().speaking());

        act(reader::play);
        SilentVoice.Said again = stretch(2);
        assertEquals(List.of("Der DAX hat 0,3 Prozent gewonnen."), again.pieces, "this sentence once more, and the rest of the part");
        // What the silenced voice still reports changes nothing.
        first.sounds(first.pieces.get(1));
        act(() -> { });
        assertEquals(3, onFx(reader::line));
    }

    @Test void thePlaceCanBeSetWhileItSpeaksAndWhileItIsSilent() throws Exception {
        act(() -> reader.to(5));
        assertEquals(ReportReader.State.PAUSED, onFx(reader::state));
        assertEquals(0, voice.said.size(), "setting the place says nothing yet");
        act(reader::play);
        SilentVoice.Said research = stretch(1);
        assertEquals("Demo Industrie hat gestern 4,2 Prozent verloren.", research.pieces.getFirst());

        act(reader::back);
        SilentVoice.Said before = stretch(2);
        assertTrue(research.brokenOff);
        assertEquals("Meine Werte.", before.pieces.getFirst(), "it had only just begun, so one step back");
        before.sounds("Demo Industrie hat gestern 4,2 Prozent verloren.");
        await("the sentence", () -> onFx(reader::line) == 5);
        Thread.sleep(2600);
        act(reader::back);
        assertEquals("Demo Industrie hat gestern 4,2 Prozent verloren.", stretch(3).pieces.getFirst(), "whoever has listened for a while wants to hear the same sentence again");

        act(reader::forward);
        assertEquals("Worauf ich heute achten würde.", stretch(4).pieces.getFirst());
        act(reader::forward);
        assertEquals(ReportReader.State.SILENT, onFx(reader::state), "behind the last part there is nothing");
        await("silence", () -> voice.said.stream().allMatch(said -> said.brokenOff));
    }

    @Test void aVoiceThatCannotSpeakSaysWhyAndKeepsThePlace() throws Exception {
        voice.broken = "Für diese Stimme fehlt noch das Sprachmodell.";
        act(() -> reader.to(5));
        act(reader::play);
        await("the reason", () -> onFx(() -> !failures.isEmpty()));
        assertEquals(List.of("Für diese Stimme fehlt noch das Sprachmodell."), failures);
        assertEquals(ReportReader.State.PAUSED, onFx(reader::state));
        assertEquals(5, onFx(reader::line));
        voice.broken = "";
        act(reader::play);
        assertEquals("Demo Industrie hat gestern 4,2 Prozent verloren.", stretch(1).pieces.getFirst());
    }

    @Test void anotherReportEndsTheReadingOfThisOne() throws Exception {
        act(reader::play);
        SilentVoice.Said first = stretch(1);
        act(() -> reader.load(ReportScript.of(Samples.morning())));
        await("silence", () -> first.brokenOff);
        assertEquals(ReportReader.State.SILENT, onFx(reader::state));
        assertFalse(voice.said.size() > 1);
    }

    /** Waits until so many stretches of speech were begun and the last one knows everything it has to say. */
    private SilentVoice.Said stretch(int number) throws Exception {
        await("stretch " + number, () -> voice.said.size() >= number && voice.said.get(number - 1).complete());
        return voice.said.get(number - 1);
    }

    private static void act(Runnable action) throws Exception {
        onFx(() -> {
            action.run();
            return null;
        });
    }
}
