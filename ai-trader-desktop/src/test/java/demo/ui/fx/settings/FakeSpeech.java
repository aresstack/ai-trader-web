package demo.ui.fx.settings;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.VoiceGenerators;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Speaks without a sound and remembers it; one generator is on the computer, the other one would have to be fetched. */
final class FakeSpeech implements AdvisorVoice, VoiceGenerators {
    static final Generator ORPHEUS_MISSING = new Generator("orpheus", "Orpheus (Deutsch)", "etwa 2,4 GB", "etwa 3,5 GB", "Apache 2.0",
            State.MISSING, List.of("orpheus:Jakob", "orpheus:Thomas"), List.of());
    static final Generator QWEN_READY = new Generator("qwen", "Qwen3-TTS", "etwa 4 GB", "etwa 5 GB", "Apache 2.0", State.READY,
            List.of("qwen:Serena", "qwen:Ono_Anna"), List.of());

    /** What was spoken, as "voice: text", and what was asked of the generators. */
    final List<String> heard = Collections.synchronizedList(new ArrayList<>());
    volatile List<Generator> generators = List.of(ORPHEUS_MISSING, QWEN_READY);
    /** Why nothing can be spoken; empty while everything is fine. */
    volatile String broken = "";

    @Override public String listen() {
        return "";
    }

    @Override public Speaking speak() {
        return speak("");
    }

    @Override public Speaking speak(String voice) {
        if (!broken.isEmpty()) throw new com.aresstack.aitrader.application.advisors.AdvisorVoiceException(broken);
        return new Speaking() {
            @Override public void say(String piece) {
                heard.add(voice + ": " + piece);
            }

            @Override public void finish() {
            }

            @Override public void breakOff() {
                heard.add(voice + " hushed");
            }
        };
    }

    @Override public List<Generator> list() {
        return generators;
    }

    @Override public String install(String name) {
        heard.add("install " + name);
        return "";
    }

    @Override public String cancel(String name) {
        heard.add("cancel " + name);
        return "";
    }
}
