package demo.ui.fx.notify;

import com.aresstack.aitrader.adapter.windows.SystemNotices;
import com.aresstack.aitrader.adapter.windows.WindowsNotices;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.notify.Notice;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.sound.SoundSwitch;
import demo.ui.fx.sound.VoiceActivity;
import demo.ui.fx.ui.AppIcon;

/** How a notice reaches a user who is not looking at the window: with a sound, a voice, or through the operating system. */
interface NoticeSignals extends AutoCloseable {
    /** @param sound see {@link NoticeSettings.Choice#sound()} */
    void sound(String sound, Notice.Move move);

    void say(String advisor, String words);

    /** @param clicked the user clicked on it; called on any thread */
    void system(String title, String text, Runnable clicked);

    /** Why the operating system shows none; empty when it does. */
    String systemProblem();

    @Override void close();

    /** The real ones of the program. */
    static NoticeSignals ofProgram() {
        NoticeVoice voice = new NoticeVoice(Staff::voice, SoundSwitch.get(), VoiceActivity.get());
        SystemNotices system = WindowsNotices.detect("AiTrader", AppIcon.pictures());
        return new NoticeSignals() {
            @Override public void sound(String sound, Notice.Move move) {
                NoticeSound.play(sound, move);
            }

            @Override public void say(String advisor, String words) {
                voice.say(Staff.desk().advisor(advisor).map(Advisor::voice).orElse(""), words);
            }

            @Override public void system(String title, String text, Runnable clicked) {
                system.show(title, text, clicked);
            }

            @Override public String systemProblem() {
                return system.unavailableReason();
            }

            @Override public void close() {
                voice.close();
                system.close();
            }
        };
    }
}
