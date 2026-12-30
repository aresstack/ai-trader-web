package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;

import java.util.ArrayList;
import java.util.List;

/**
 * One part of a report while it is put together: every statement the data support, and the lines the program
 * itself would read out. The lines come from the statements, so a line can never say more than they do.
 */
final class PartDraft {
    /**
     * One sentence or two that belong together, with the statements they rest on.
     *
     * @param own the statement the report may never leave out, however short it is and whoever words it; null
     *            for a line that may go
     */
    record Line(String text, List<DailyFact> facts, DailyFact own) {
        Line {
            facts = List.copyOf(facts);
        }

        boolean must() {
            return own != null;
        }
    }

    private final DailySection section;
    private final List<DailyFact> facts = new ArrayList<>();
    private final List<Line> lines = new ArrayList<>();

    PartDraft(DailySection section) {
        this.section = section;
    }

    DailySection section() {
        return section;
    }

    List<DailyFact> facts() {
        return facts;
    }

    List<Line> lines() {
        return lines;
    }

    /** Adds a statement for the evidence, without reading it out. */
    DailyFact fact(DailyFact fact) {
        facts.add(fact);
        return fact;
    }

    /** Adds a statement and reads it out as it stands. */
    DailyFact say(DailyFact fact) {
        facts.add(fact);
        lines.add(new Line(fact.statement(), List.of(fact), null));
        return fact;
    }

    /** Reads out a line of its own words that rests on statements already added. */
    void line(String text, List<DailyFact> behind) {
        lines.add(new Line(text, behind, null));
    }

    /** The same for a line that must never be missing; {@code own} is the statement it is there for. */
    void must(String text, List<DailyFact> behind, DailyFact own) {
        lines.add(new Line(text, behind, own));
    }
}
