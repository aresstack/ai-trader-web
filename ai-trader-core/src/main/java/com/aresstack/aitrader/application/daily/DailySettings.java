package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;

import java.time.LocalTime;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * When reports appear by themselves, and who writes them then.
 *
 * @param automatic whether reports are written without being asked for, and by whom; off until the user turns it on
 * @param slots     for every report whether it takes part and at what time, German time
 * @param windows   whether reading aloud brings the fitting window on screen
 */
public record DailySettings(Automatic automatic, Map<DailyKind, Slot> slots, boolean windows) {
    public enum Automatic {
        /** Nothing happens by itself. */
        OFF("Aus"),
        /** The program writes from its data alone, which costs nothing. */
        DATA("Aus Daten, kostenlos"),
        /** The advisors word the reports, which costs credit. */
        ADVISORS("Von den Beratern geschrieben");

        private final String label;

        Automatic(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Whether a report takes part and when. */
    public record Slot(boolean on, LocalTime time) {
        public Slot {
            Objects.requireNonNull(time, "time");
        }
    }

    public DailySettings {
        automatic = automatic == null ? Automatic.OFF : automatic;
        Map<DailyKind, Slot> all = new EnumMap<>(DailyKind.class);
        for (DailyKind kind : DailyKind.values()) {
            Slot slot = slots == null ? null : slots.get(kind);
            all.put(kind, slot == null ? new Slot(true, kind.usual()) : slot);
        }
        slots = Collections.unmodifiableMap(all);
    }

    /** What applies until the user says otherwise: nothing by itself, every report at its usual time once turned on. */
    public static DailySettings standard() {
        return new DailySettings(Automatic.OFF, Map.of(), false);
    }

    public Slot slot(DailyKind kind) {
        return slots.get(kind);
    }

    public DailySettings withAutomatic(Automatic chosen) {
        return new DailySettings(chosen, slots, windows);
    }

    public DailySettings withSlot(DailyKind kind, Slot slot) {
        Map<DailyKind, Slot> all = new EnumMap<>(slots);
        all.put(kind, slot);
        return new DailySettings(automatic, all, windows);
    }

    public DailySettings withWindows(boolean chosen) {
        return new DailySettings(automatic, slots, chosen);
    }
}
