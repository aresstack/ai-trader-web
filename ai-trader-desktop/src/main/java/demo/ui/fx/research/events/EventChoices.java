package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarSelection;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** What the user chose in the calendar, kept over restarts: how it is shown, what it shows and how wide the details are. */
final class EventChoices {
    /** How the dates are laid out. */
    enum Layout {
        WEEK("Woche"), LIST("Liste"), MONTH("Monat");

        private final String label;

        Layout(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    private final Path file;
    private final Properties values = new Properties();

    /** @param file null keeps nothing */
    EventChoices(Path file) {
        this.file = file;
        if (file != null && Files.isRegularFile(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                values.load(in);
            } catch (IOException | IllegalArgumentException unreadable) {
                values.clear();
            }
        }
    }

    synchronized Layout layout() {
        try {
            return Layout.valueOf(values.getProperty("layout", Layout.WEEK.name()));
        } catch (IllegalArgumentException unknown) {
            return Layout.WEEK;
        }
    }

    void layout(Layout layout) {
        put("layout", layout.name());
    }

    /** Null while the user has not chosen: then it depends on whether there are own values. */
    synchronized CalendarSelection selection() {
        try {
            String name = values.getProperty("selection");
            return name == null ? null : CalendarSelection.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    void selection(CalendarSelection selection) {
        put("selection", selection.name());
    }

    /** Width or height of the details in pixels as the user has dragged it; 0 while nobody did. */
    synchronized double side(boolean beside) {
        try {
            return Math.max(0, Double.parseDouble(values.getProperty(beside ? "side.width" : "side.height", "0")));
        } catch (NumberFormatException unreadable) {
            return 0;
        }
    }

    void side(boolean beside, double size) {
        put(beside ? "side.width" : "side.height", Long.toString(Math.round(size)));
    }

    private void put(String key, String value) {
        synchronized (this) {
            if (value.equals(values.getProperty(key))) return;
            values.setProperty(key, value);
            if (file == null) return;
            try {
                Files.createDirectories(file.getParent());
                try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                    values.store(out, null);
                }
            } catch (IOException unwritable) {
                // The choice holds until the program ends.
            }
        }
    }
}
