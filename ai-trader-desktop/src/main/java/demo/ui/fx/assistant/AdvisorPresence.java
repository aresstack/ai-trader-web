package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.scene.Node;

/**
 * An advisor as a moving figure in the conversation, e.g. a model drawn in real time. The conversation view asks
 * {@link #of} for one when a call with the advisor begins and shows the advisor's still portrait outside a call,
 * wherever there is none and while
 * {@link #showing()} is false. Whoever can draw figures registers once at start with {@link #install}; the view
 * does not know how they are drawn. All methods are called on the FX thread, except {@link #sounds} and
 * {@link #silent}.
 */
public interface AdvisorPresence {
    /** What the advisor is doing; the figure moves only outside {@link #REST}. */
    enum Mood { REST, LISTENING, THINKING, SPEAKING }

    /**
     * The figure: transparent around it, resizable to any size (the figure is fitted in, standing on the lower
     * edge), without a background of its own.
     */
    Node node();

    /** False while there is nothing to see, e.g. because drawing could not start; the view then shows the portrait. */
    ReadOnlyBooleanProperty showing();

    void mood(Mood mood);

    /**
     * A sentence of the advisor's voice begins to sound as this returns: the mouth moves with its sound from now
     * on. Called on the thread of the voice, not on the FX thread, because every moment in between would
     * separate mouth and sound; it has to be quick.
     *
     * @param sound how the sentence sounds; null when the voice cannot tell, the mouth then stays shut
     */
    void sounds(String sentence, AdvisorVoice.Sound sound);

    /** The sound is over, played to its end or cut off: the mouth closes. On the thread of the voice. */
    void silent();

    /** The view is closed; frees what drawing holds. */
    void dispose();

    /** Makes the figures. */
    interface Source {
        /** @return the advisor's figure, or null when this advisor has none */
        AdvisorPresence of(Advisor advisor);
    }

    /** Registers who draws the figures; null removes it. Views created afterwards use it. */
    static void install(Source source) {
        Installed.source = source;
    }

    /** The advisor's figure, or null when nobody draws figures or this advisor has none. */
    static AdvisorPresence of(Advisor advisor) {
        Source source = Installed.source;
        try {
            return source == null ? null : source.of(advisor);
        } catch (RuntimeException failure) {
            // A figure is decoration; the conversation works without it.
            return null;
        }
    }

    /** Holder of the registered source. */
    final class Installed {
        private static volatile Source source;

        private Installed() {
        }
    }
}
