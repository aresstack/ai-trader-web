package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.BranchCourse;
import com.aresstack.aitrader.analysis.research.indexes.BranchMeasure;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.indexes.BranchBoard.Shelf;
import com.aresstack.aitrader.application.today.cards.TodayInstruments.Found;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;

/**
 * A line of business in the list. Its numbers are those of the official index that stands for it at the place; where there is
 * none they are computed from its companies, and the row says so ({@link BranchMeasure}).
 */
final class BranchRow extends Quoted {
    private static final String KEY = "branch:";

    private final ChangeListener<Object> moved = (observable, before, now) -> like(this.index);
    private BranchMeasure measure;
    private String place = "", unknown = "";
    private boolean reading;
    /** The row of the official index; null for a computed line and for one without any. */
    private IndexRow index;

    BranchRow(String name) {
        super(key(name), name, () -> Subject.INDEXES);
    }

    /** Tells the line of business of this name from all indexes. */
    static String key(String name) {
        return KEY + name;
    }

    /**
     * @param next    what the line of business is measured by from now on
     * @param row     the row of the official index; null without one
     * @param place   where it is measured
     * @param unknown which companies there are in no line of business; empty when all are
     * @param reading whether further prices are about to arrive
     */
    void measured(BranchMeasure next, IndexRow row, String place, String unknown, boolean reading) {
        if (row != index) {
            if (index != null) {
                index.stored().removeListener(moved);
                index.price().removeListener(moved);
            }
            index = row;
            if (index != null) {
                index.stored().addListener(moved);
                index.price().addListener(moved);
            }
        }
        measure = next;
        this.place = place;
        this.unknown = unknown;
        this.reading = reading;
        if (index != null) like(index);
        else if (next.facts() != facts()) only(next.facts());
    }

    BranchMeasure measure() {
        return measure;
    }

    /** Its indexes and its companies. */
    Shelf shelf() {
        return measure.shelf();
    }

    /** Null for a computed line and for one without any. */
    IndexRow index() {
        return index;
    }

    /** Whether its numbers are computed from its companies. */
    boolean computed() {
        return measure.course() != null;
    }

    /** Whether there will be no numbers either: no index stands for it, and it has too few companies. */
    boolean without() {
        return measure.gap() == BranchMeasure.Gap.FEW;
    }

    // ── What it says about itself ───────────────────────────────

    /** Where its numbers come from, in a few words. */
    String basis() {
        if (index != null) return "Index " + index.name();
        if (computed()) return "berechnet aus " + measure.course().shares() + " Aktien";
        if (without()) return shelf().companies().isEmpty() ? "hier kein Unternehmen" : "zu wenige Unternehmen";
        return reading ? "Kurse werden gelesen" : "noch keine Kurse";
    }

    /** The same in the title above its companies: whoever looks at the course there should not take it for that of an index. */
    String note() {
        return computed() ? "berechnet, kein offizieller Index" : basis();
    }

    /** "11 Unternehmen, 1 Index". */
    String counts() {
        int companies = shelf().companies().size(), indexes = shelf().indexes().size();
        return String.format(Locale.GERMANY, "%,d", companies) + " Unternehmen, " + indexes + (indexes == 1 ? " Index" : " Indizes");
    }

    /** All of it, with the rule behind the numbers. */
    String about() {
        StringBuilder text = new StringBuilder(name()).append(", ").append(place).append('\n');
        if (index != null) {
            String listed = index.entry().index().name();
            text.append("Gemessen am Index „").append(index.name()).append("“").append(listed.equals(index.name()) ? "" : ", bei comdirect „" + listed + "“").append('.');
            if (shelf().own().size() > 1) text.append(" Von mehreren Indizes zählt der mit den meisten Unternehmen.");
        } else if (computed()) {
            BranchCourse course = measure.course();
            text.append(shelf().own().isEmpty() ? "comdirect hat hier keinen Index dafür." : "Für den Index „" + shelf().own().getFirst().name() + "“ gibt es keine Kurse.")
                    .append(" Deshalb ist die Linie berechnet: Jeden Tag zählt, was ").append(course.shares())
                    .append(" Aktien der Branche im Durchschnitt gewonnen oder verloren haben").append(course.sized() ? ", große Unternehmen mehr als kleine." : ", jede gleich viel.");
        } else if (without()) {
            text.append("comdirect hat hier keinen Index dafür, und für eine berechnete Linie braucht es mindestens ").append(BranchCourse.MINIMUM).append(" Aktien mit Kursen.");
        } else {
            text.append(reading ? "Die Kurse werden gerade gelesen." : "Dafür fehlen noch die Kurse.");
        }
        text.append('\n').append(counts()).append('.');
        return unknown.isEmpty() ? text.toString() : text.append(' ').append(unknown).toString();
    }

    @Override String told(LocalDate today) {
        if (index != null) return "Index " + index.name() + "\n" + index.told(today);
        return computed() ? "Durchschnitt aus " + measure.course().shares() + " Aktien" + made("Schlusskurse", "Kurse", today) : about();
    }

    // ── What can be done with it: as much as with its index ─────

    @Override String type() {
        return "Index";
    }

    @Override Optional<Found> paper() {
        return index == null ? Optional.empty() : index.paper();
    }

    @Override boolean missing() {
        return index != null && index.missing();
    }

    @Override InstrumentTransfer transfer() {
        return index == null ? null : index.transfer();
    }

    @Override Optional<InstrumentActions.Target> target(Node owner) {
        return index == null ? Optional.empty() : index.target(owner);
    }
}
