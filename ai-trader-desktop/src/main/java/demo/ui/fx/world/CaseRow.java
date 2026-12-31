package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** One line of the list of events, as plain values. */
sealed interface CaseRow {
    /** Stays the same while the content changes, so a choice survives new reports. */
    String key();

    String title();

    /** The lines below the title, top to bottom. */
    List<String> lines();

    /** What the event does, in one or two words at the end of the last line; empty for nothing. */
    String chip();

    /** What stands behind the chip. */
    String chipTip();

    /**
     * An event.
     *
     * @param step how it reaches the share the list is about; null while the list is for no single share
     * @param moment what the timeline shows; "seit" and "ruhig" are told for it
     */
    record Event(WorldView.Entry entry, CaseImpact.CompanyStep step, Instant moment, ZoneId zone) implements CaseRow {
        @Override public String key() {
            return entry.worldCase().id();
        }

        @Override public String title() {
            return entry.worldCase().title();
        }

        @Override public List<String> lines() {
            WorldCase worldCase = entry.worldCase();
            List<String> lines = new ArrayList<>();
            String direction = CaseText.direction(worldCase);
            if (!direction.isEmpty()) lines.add(direction);
            String state = CaseText.state(worldCase, moment, zone);
            lines.add((state.isEmpty() ? "" : state + " · ") + CaseText.reports(worldCase.episode().size()));
            return lines;
        }

        @Override public String chip() {
            if (step != null) return CaseText.effect(step.effect()) + ", " + step.certainty().label();
            return entry.own().isEmpty() ? "" : CaseText.own(entry.own().size());
        }

        @Override public String chipTip() {
            return CaseText.shares(step == null ? entry.own() : List.of(step));
        }

        boolean fresh() {
            return entry.worldCase().state(moment) == WorldCase.State.NEW;
        }

        @Override public String toString() {
            return text(this);
        }
    }

    /**
     * The reports that belong to no event.
     *
     * @param place the chosen country or region; empty for the whole world
     */
    record Loose(List<CaseReport> reports, String place) implements CaseRow {
        static final String KEY = "loose";

        @Override public String key() {
            return KEY;
        }

        @Override public String title() {
            return "Einzelne Meldungen";
        }

        @Override public List<String> lines() {
            return List.of(reports.size() + (place.isEmpty() ? " ohne größeren Zusammenhang" : " zu: " + place));
        }

        @Override public String chip() {
            return "";
        }

        @Override public String chipTip() {
            return "";
        }

        @Override public String toString() {
            return text(this);
        }
    }

    /**
     * The share the list is about.
     *
     * @param countries how many countries it is known to sell to or to buy from
     * @param events    how many events reach it
     */
    record Share(Company company, int countries, int events) implements CaseRow {
        static final String KEY = "share";

        @Override public String key() {
            return KEY;
        }

        @Override public String title() {
            return company.name();
        }

        @Override public List<String> lines() {
            return List.of("Umsatz- und Lieferländer" + (countries == 0 ? ": nicht bekannt" : " (" + countries + ")"),
                    events == 0 ? "Kein laufender Vorgang trifft sie." : events == 1 ? "1 Vorgang trifft sie." : events + " Vorgänge treffen sie.");
        }

        @Override public String chip() {
            return "";
        }

        @Override public String chipTip() {
            return "";
        }

        @Override public String toString() {
            return text(this);
        }
    }

    private static String text(CaseRow row) {
        return row.title() + " · " + String.join(" · ", row.lines()) + (row.chip().isEmpty() ? "" : " · " + row.chip());
    }
}
