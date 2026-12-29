package demo.ui.fx.sound;

/** Where the market music sends its notes: the synthesizer, or a recorder in tests. Channels count from 0. */
public interface MidiOut extends AutoCloseable {
    void program(int channel, int program);

    void noteOn(int channel, int pitch, int velocity);

    void noteOff(int channel, int pitch);

    void control(int channel, int controller, int value);

    @Override
    void close();
}
