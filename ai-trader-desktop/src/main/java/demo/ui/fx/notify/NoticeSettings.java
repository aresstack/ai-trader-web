package demo.ui.fx.notify;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.port.Subscription;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.UnaryOperator;

/**
 * How the program makes itself heard when it has something to tell: the sound of an alarm, the spoken
 * announcement, the notice of the operating system, ringing until it is confirmed, and the hours in which it
 * keeps quiet. One setting for the whole program, kept in a file ({@link #install}); every change holds at once.
 */
public final class NoticeSettings {
    /** The sound of an alarm: no sound at all. */
    public static final String SILENT = "";
    /** The sound of an alarm: one stroke of the bell that also strikes the hours. */
    public static final String BELL = "glocke";

    /**
     * @param sound   the sound of an alarm: {@link #SILENT}, {@link #BELL} or the id of an
     *                {@link demo.ui.fx.sound.IndicatorSound}
     * @param speak   an advisor says aloud what happened
     * @param advisor who does
     * @param system  the operating system shows it while the program is not in front
     * @param repeat  an alarm rings again until it is confirmed
     * @param quiet   there are hours without sound, announcement and notices of the operating system
     * @param from    when they begin
     * @param until   when they end
     * @param exits   after a purchase without stop or target the program offers them as alarms
     */
    public record Choice(String sound, boolean speak, String advisor, boolean system, boolean repeat, boolean quiet, LocalTime from,
                         LocalTime until, boolean exits) {
        /** What holds until the user chooses. */
        public static final Choice STANDARD = new Choice("glockenspiel", true, Advisor.TRADE, true, true, true, LocalTime.of(23, 0),
                LocalTime.of(7, 0), true);

        public Choice {
            sound = sound == null ? SILENT : sound;
            advisor = advisor == null || advisor.isBlank() ? Advisor.TRADE : advisor;
            from = from == null ? LocalTime.of(23, 0) : from;
            until = until == null ? LocalTime.of(7, 0) : until;
        }

        /** Whether the program keeps quiet at this time of the day. The hours may go over midnight. */
        public boolean silentAt(LocalTime time) {
            if (!quiet || from.equals(until)) return false;
            return from.isBefore(until) ? !time.isBefore(from) && time.isBefore(until) : !time.isBefore(from) || time.isBefore(until);
        }

        public Choice withSound(String id) {
            return new Choice(id, speak, advisor, system, repeat, quiet, from, until, exits);
        }

        public Choice withSpeak(boolean on) {
            return new Choice(sound, on, advisor, system, repeat, quiet, from, until, exits);
        }

        public Choice withAdvisor(String id) {
            return new Choice(sound, speak, id, system, repeat, quiet, from, until, exits);
        }

        public Choice withSystem(boolean on) {
            return new Choice(sound, speak, advisor, on, repeat, quiet, from, until, exits);
        }

        public Choice withRepeat(boolean on) {
            return new Choice(sound, speak, advisor, system, on, quiet, from, until, exits);
        }

        public Choice withQuiet(boolean on, LocalTime start, LocalTime end) {
            return new Choice(sound, speak, advisor, system, repeat, on, start, end, exits);
        }

        public Choice withExits(boolean on) {
            return new Choice(sound, speak, advisor, system, repeat, quiet, from, until, on);
        }
    }

    private static final NoticeSettings INSTANCE = new NoticeSettings();

    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Choice choice = Choice.STANDARD;
    private volatile VersionedJsonFile file;

    NoticeSettings() {
    }

    /** The program's setting. */
    public static NoticeSettings get() {
        return INSTANCE;
    }

    /** Names the file the choice is kept in and reads it; without a file it holds until the program ends. */
    public void install(Path path) {
        file = path == null ? null : new VersionedJsonFile(path, 1, "1.0.0", null);
        choice = path == null ? Choice.STANDARD : file.read().filter(JsonNode::isObject).map(NoticeSettings::read).orElse(Choice.STANDARD);
        listeners.forEach(Runnable::run);
    }

    public Choice current() {
        return choice;
    }

    /** Changes the choice, keeps it and tells everybody who asked to be told. */
    public synchronized void change(UnaryOperator<Choice> change) {
        Choice next = change.apply(choice);
        if (next.equals(choice)) return;
        choice = next;
        VersionedJsonFile kept = file;
        if (kept != null) {
            try {
                kept.write(write(next));
            } catch (RuntimeException unwritten) {
                System.getLogger(NoticeSettings.class.getName()).log(System.Logger.Level.WARNING, "Einstellung der Meldungen nicht gespeichert", unwritten);
            }
        }
        listeners.forEach(Runnable::run);
    }

    /** Told after every change, on the thread that changed it. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private static ObjectNode write(Choice choice) {
        return VersionedJsonFile.mapper().createObjectNode().put("sound", choice.sound()).put("speak", choice.speak())
                .put("advisor", choice.advisor()).put("system", choice.system()).put("repeat", choice.repeat())
                .put("quiet", choice.quiet()).put("quietFrom", choice.from().toString()).put("quietUntil", choice.until().toString())
                .put("exits", choice.exits());
    }

    private static Choice read(JsonNode data) {
        Choice standard = Choice.STANDARD;
        return new Choice(data.path("sound").asText(standard.sound()), data.path("speak").asBoolean(standard.speak()),
                data.path("advisor").asText(standard.advisor()), data.path("system").asBoolean(standard.system()),
                data.path("repeat").asBoolean(standard.repeat()), data.path("quiet").asBoolean(standard.quiet()),
                time(data.path("quietFrom"), standard.from()), time(data.path("quietUntil"), standard.until()),
                data.path("exits").asBoolean(standard.exits()));
    }

    private static LocalTime time(JsonNode node, LocalTime otherwise) {
        try {
            return node.isTextual() ? LocalTime.parse(node.asText()) : otherwise;
        } catch (DateTimeException damaged) {
            return otherwise;
        }
    }
}
