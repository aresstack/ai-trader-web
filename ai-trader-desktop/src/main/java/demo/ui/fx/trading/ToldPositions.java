package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.position.PositionNotices;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** Keeps what was told about the positions with the other things the trading windows remember. */
final class ToldPositions implements PositionNotices.Memory {
    private static final String TOLD = "positions.told";

    /** @param days day on which each occasion stood last, e.g. "2026-03-02" */
    record Told(Map<String, String> days) {
        Told {
            days = days == null ? Map.of() : days;
        }
    }

    private final WindowMemory memory;

    ToldPositions(WindowMemory memory) {
        this.memory = memory;
    }

    @Override public Map<String, LocalDate> read() {
        Map<String, LocalDate> stood = new HashMap<>();
        memory.read(TOLD, Told.class).ifPresent(told -> told.days().forEach((key, day) -> {
            try {
                stood.put(key, LocalDate.parse(day));
            } catch (DateTimeParseException damaged) {
                // Told once more, that is all.
            }
        }));
        return stood;
    }

    @Override public void keep(Map<String, LocalDate> stood) {
        Map<String, String> days = new TreeMap<>();
        stood.forEach((key, day) -> days.put(key, day.toString()));
        memory.keep(TOLD, new Told(days));
    }
}
