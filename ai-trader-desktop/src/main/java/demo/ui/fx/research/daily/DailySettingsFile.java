package demo.ui.fx.research.daily;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.daily.DailyPreferences;
import com.aresstack.aitrader.application.daily.DailySettings;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/** The settings of the reports in {@code settings.json}; what is missing or unknown in it takes its usual value. */
public final class DailySettingsFile implements DailyPreferences.Store {
    private static final Logger LOG = Logger.getLogger(DailySettingsFile.class.getName());

    private final VersionedJsonFile file;

    public DailySettingsFile(Path folder) {
        file = new VersionedJsonFile(folder.resolve("settings.json"), 1, "1.0.0", null);
    }

    @Override public Optional<DailySettings> load() {
        try {
            return file.read().map(DailySettingsFile::settings);
        } catch (RuntimeException damaged) {
            LOG.log(Level.WARNING, "Die Einstellungen der Tagesberichte lassen sich nicht lesen.", damaged);
            return Optional.empty();
        }
    }

    private static DailySettings settings(JsonNode data) {
        Map<DailyKind, DailySettings.Slot> slots = new EnumMap<>(DailyKind.class);
        for (DailyKind kind : DailyKind.values()) {
            JsonNode slot = data.path("reports").path(kind.id());
            if (slot.isObject()) slots.put(kind, new DailySettings.Slot(slot.path("on").asBoolean(true), time(slot.path("time").asText(""), kind.usual())));
        }
        // Writing by itself may cost money: only a clear word turns it on.
        DailySettings.Automatic automatic = Arrays.stream(DailySettings.Automatic.values()).filter(each -> each.name().equals(data.path("automatic").asText(""))).findFirst()
                .orElse(DailySettings.Automatic.OFF);
        return new DailySettings(automatic, slots, data.path("windows").asBoolean(false));
    }

    private static LocalTime time(String text, LocalTime usual) {
        try {
            return LocalTime.parse(text);
        } catch (DateTimeParseException none) {
            return usual;
        }
    }

    @Override public void save(DailySettings settings) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.put("automatic", settings.automatic().name());
        data.put("windows", settings.windows());
        ObjectNode reports = data.putObject("reports");
        settings.slots().forEach((kind, slot) -> reports.putObject(kind.id()).put("on", slot.on()).put("time", slot.time().toString()));
        try {
            file.write(data);
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "Die Einstellungen der Tagesberichte lassen sich nicht speichern.", failure);
        }
    }
}
