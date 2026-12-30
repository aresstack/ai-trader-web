package demo.ui.fx.world;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.Effect;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The wording of events, their impact and their prices in the window; plain strings, so it is testable without a toolkit. */
final class CaseText {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d.M.", Locale.GERMANY);
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMANY);
    /** As many shares as a tooltip names before it only counts. */
    private static final int NAMED = 12;

    private CaseText() {
    }

    /** "läuft seit 12.12.", "neu seit gestern", "ruhig seit 20.12."; empty for an event without dated reports. */
    static String state(WorldCase worldCase, Instant now, ZoneId zone) {
        Instant begun = worldCase.begun();
        if (begun == null) return "";
        return switch (worldCase.state(now)) {
            case NEW -> "neu seit " + moment(begun, now, zone);
            case RUNNING -> "läuft seit " + DAY.format(begun.atZone(zone));
            case QUIET -> "ruhig seit " + DAY.format(worldCase.latest().atZone(zone));
        };
    }

    /** "heute 08:30", "gestern", "12.12." */
    private static String moment(Instant time, Instant now, ZoneId zone) {
        LocalDate day = time.atZone(zone).toLocalDate();
        LocalDate today = now.atZone(zone).toLocalDate();
        if (day.equals(today)) return "heute " + TIME.format(time.atZone(zone));
        return day.equals(today.minusDays(1)) ? "gestern" : DAY.format(day);
    }

    static String reports(int count) {
        return count == 1 ? "1 Meldung" : count + " Meldungen";
    }

    static String day(Instant time, ZoneId zone) {
        return DAY.format(time.atZone(zone));
    }

    /** "vor 20 Minuten", "vor 2 Stunden", "gestern", "vor 3 Tagen", "am 12.12." */
    static String ago(Instant then, Instant now, ZoneId zone) {
        long minutes = Math.max(0, Duration.between(then, now).toMinutes());
        if (minutes < 2) return "gerade eben";
        if (minutes < 60) return "vor " + minutes + " Minuten";
        LocalDate day = then.atZone(zone).toLocalDate();
        LocalDate today = now.atZone(zone).toLocalDate();
        if (minutes < 12 * 60 || day.equals(today)) return minutes < 120 ? "vor 1 Stunde" : "vor " + minutes / 60 + " Stunden";
        long days = Duration.between(day.atStartOfDay(), today.atStartOfDay()).toDays();
        return days == 1 ? "gestern" : days <= 6 ? "vor " + days + " Tagen" : "am " + DAY.format(day);
    }

    /** Where an event is heading, in its own words; empty when its reports do not say and there is nothing to choose. */
    static String direction(WorldCase worldCase) {
        if (worldCase.direction() != CaseDirection.OPEN) return worldCase.words(worldCase.direction());
        return worldCase.twoWays() ? "Richtung noch offen" : "";
    }

    /** The line below the title of an event: "Läuft seit 12.12. · 14 Meldungen aus 6 Quellen, zuletzt vor 2 Stunden". */
    static String course(WorldCase worldCase, Instant now, ZoneId zone) {
        int count = worldCase.episode().size();
        int sources = worldCase.sources().size();
        String state = state(worldCase, now, zone);
        String text = (state.isEmpty() ? "" : Character.toUpperCase(state.charAt(0)) + state.substring(1) + " · ") + reports(count)
                + (sources > 1 ? " aus " + sources + " Quellen" : "");
        return worldCase.latest() == null || count < 2 ? text : text + ", zuletzt " + ago(worldCase.latest(), now, zone);
    }

    /** "1 deiner Werte", "3 deiner Werte". */
    static String own(int count) {
        return count + " deiner Werte";
    }

    /** One line per share: "Lumoptic Devices: Gegenwind, belegt". */
    static String shares(List<CaseImpact.CompanyStep> steps) {
        List<String> lines = new ArrayList<>();
        for (CaseImpact.CompanyStep step : steps.subList(0, Math.min(NAMED, steps.size()))) {
            lines.add(step.company().name() + ": " + step.effect().label() + ", " + step.certainty().label());
        }
        if (steps.size() > NAMED) lines.add("und " + (steps.size() - NAMED) + " weitere");
        return String.join("\n", lines);
    }

    /** The effect with an arrow, so it is told apart without colours, which belong to prices: "↗ Rückenwind". */
    static String effect(Effect effect) {
        return switch (effect) {
            case HELPS -> "↗ " + effect.label();
            case HURTS -> "↘ " + effect.label();
            case MIXED -> "↔ " + effect.label();
            case OPEN -> "– " + effect.label();
        };
    }

    /** "+1,2 %"; empty for an unknown move. */
    static String percent(Double percent) {
        return percent == null ? "" : BriefingText.signed(percent);
    }

    /** The heading of a day in the list of reports: "Montag, 28. Dezember". */
    static String heading(LocalDate day, LocalDate today) {
        if (day.equals(today)) return "Heute";
        return day.equals(today.minusDays(1)) ? "Gestern" : WEEKDAY.format(day);
    }

    static String time(Instant time, ZoneId zone) {
        return time == null ? "" : TIME.format(time.atZone(zone));
    }
}
