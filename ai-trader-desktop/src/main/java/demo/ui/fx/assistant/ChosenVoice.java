package demo.ui.fx.assistant;

import demo.ui.fx.sound.VoiceActivity;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.VoiceGenerators;

import java.util.List;
import java.util.function.Supplier;

/**
 * The advisors' voice with the user's choice applied: where a call or a read-aloud asks for an advisor's usual
 * voice, the voice the user chose for that advisor is asked for first. Everything else goes straight through.
 */
public final class ChosenVoice implements AdvisorVoice {
    private final AdvisorVoice inner;
    private final List<Advisor> staff;
    private final Supplier<VoiceSettings> settings;

    /** @param settings the user's choice; null from it means none was made in this run */
    public ChosenVoice(AdvisorVoice inner, List<Advisor> staff, Supplier<VoiceSettings> settings) {
        this.inner = inner;
        this.staff = List.copyOf(staff);
        this.settings = settings;
    }

    @Override
    public String listen() {
        Runnable closed = VoiceActivity.get().beginListening();
        try {
            return inner.listen();
        } finally {
            closed.run();
        }
    }

    @Override
    public String listen(java.util.function.Consumer<String> soFar) {
        Runnable closed = VoiceActivity.get().beginListening();
        try {
            return inner.listen(soFar);
        } finally {
            closed.run();
        }
    }

    @Override
    public String converse(Hearing hearing) {
        // A call keeps the microphone open all the time: other sound steps back for it, it does not fall silent.
        Runnable closed = VoiceActivity.get().beginConversing();
        try {
            return inner.converse(hearing);
        } finally {
            closed.run();
        }
    }

    @Override
    public boolean interruptible() {
        return inner.interruptible();
    }

    @Override
    public void mute(boolean muted) {
        inner.mute(muted);
    }

    @Override
    public boolean stopListening() {
        return inner.stopListening();
    }

    @Override
    public boolean readyToSpeak() {
        return inner.readyToSpeak();
    }

    @Override
    public Speaking speak() {
        return heard(inner.speak());
    }

    @Override
    public Speaking speak(String voice) {
        return heard(inner.speak(chosenFor(voice)));
    }

    /** Says for the length of the answer that an advisor is speaking, so that the market music steps back. */
    private static Speaking heard(Speaking speaking) {
        Runnable ended = VoiceActivity.get().beginSpeaking();
        return new Speaking() {
            @Override
            public void say(String piece) {
                speaking.say(piece);
            }

            @Override
            public void finish() {
                try {
                    speaking.finish();
                } finally {
                    ended.run();
                }
            }

            @Override
            public void breakOff() {
                try {
                    speaking.breakOff();
                } finally {
                    ended.run();
                }
            }
        };
    }

    @Override
    public Speaking speak(String voice, java.util.function.Consumer<String> saying) {
        return inner.speak(chosenFor(voice), saying);
    }

    @Override
    public Speaking speak(String voice, Sounding sounding) {
        return inner.speak(chosenFor(voice), sounding);
    }

    /** Speaks with exactly this voice, whatever was chosen for anybody: to be heard before it is chosen. */
    public Speaking sample(String voice) {
        return heard(inner.speak(voice));
    }

    /** An advisor is known here by its usual voice; two advisors with the same usual voice share the choice. */
    String chosenFor(String usual) {
        VoiceSettings chosen = settings.get();
        if (chosen == null || usual == null || usual.isBlank()) return usual;
        for (Advisor advisor : staff) {
            if (usual.strip().equals(advisor.voice())) return VoiceSettings.spoken(chosen.chosen(advisor.id()), usual);
        }
        return usual;
    }

    /** The user's choice, or null when none can be kept in this run. */
    public VoiceSettings settings() {
        return settings.get();
    }

    public List<Advisor> staff() {
        return staff;
    }

    /** The generators of the speech service, or null when it has none to offer. */
    public VoiceGenerators generators() {
        return inner instanceof VoiceGenerators generators ? generators : null;
    }
}
