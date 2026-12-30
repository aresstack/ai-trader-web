package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoardLineTest {
    private static final Instant WRITTEN = Instant.parse("2026-01-05T18:00:00Z");

    private static IdeaEntry entry(String id, IdeaOutcome.State state, String day, double afterCosts) {
        IdeaSecurity share = new IdeaSecurity("XX000000000" + id, "demo-" + id, "DEM" + id, "Demo " + id + " AG", "EUR", "de", "Chemie");
        TradeIdea idea = new TradeIdea(id, share, Horizon.WEEKS, WRITTEN, LocalDate.of(2026, 1, 5), BigDecimal.valueOf(100), PriceLevels.of(100, 95, 112), "",
                List.of(new IdeaReason("pullback", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend", "Tageskurse", 30)), List.of(), "", List.of(), null,
                List.of("pullback"), TradeIdea.RULES, List.of(), List.of());
        return IdeaEntry.open(idea).with(new IdeaOutcome(state, LocalDate.parse(day), BigDecimal.valueOf(100 + afterCosts), afterCosts + 0.5, afterCosts, null, 9));
    }

    @Test void theBookShowsItsBalanceThenWhatRunsThenWhatEndedMonthByMonth() {
        List<IdeaEntry> entries = List.of(entry("A", IdeaOutcome.State.OPEN, "2026-02-27", 1), entry("B", IdeaOutcome.State.TARGET, "2026-01-20", 11.5),
                entry("C", IdeaOutcome.State.STOP, "2026-02-03", -5.5), entry("D", IdeaOutcome.State.STOP, "2026-01-26", -5.5));
        List<BoardLine> lines = BoardLine.of("Alle Ideen", IdeaResults.of(entries, id -> id, id -> id), entries);

        List<String> shown = new ArrayList<>();
        for (BoardLine line : lines) shown.add(line instanceof BoardLine.Heading heading ? heading.title() : line.key());
        assertEquals(List.of("balance", "Laufen noch", "past:A", "Februar 2026", "past:C", "Januar 2026", "past:D", "past:B"), shown);
        assertTrue(lines.get(5) instanceof BoardLine.Heading january && january.meaning().equals("2 beendete Ideen, 50 % mit Gewinn, im Mittel +3,0 % nach Kosten"), lines.get(5).toString());
        assertTrue(lines.getFirst().selectable() && lines.getFirst().security() == null, "the balance is about no single share");
    }

    @Test void aBookOfRunningIdeasHasNoMonths() {
        List<IdeaEntry> entries = List.of(entry("A", IdeaOutcome.State.OPEN, "2026-02-27", 1));
        assertEquals(3, BoardLine.of("Alle Ideen", IdeaResults.of(entries, id -> id, id -> id), entries).size());
    }
}
